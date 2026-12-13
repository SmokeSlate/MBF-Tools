export const actions = {
  diagnostic: 'Request diagnostic',
  screenshot: 'Request screenshot',
  video: 'Request a screen recording',
  launch: 'Open Beat Saber',
  'mod-add': 'Add mod', 'mod-enable': 'Enable mod', 'mod-disable': 'Disable mod', 'mod-remove': 'Remove mod'
}
const site = 'https://staff.mbf.tools'
const chat = 'https://bsm-api.sm0ke.org/api/'
const lifetime = 30 * 60 * 1000
const token = () => crypto.randomUUID().replaceAll('-', '')
const json = (value, status = 200, headers = {}) => Response.json(value, {status, headers})
const error = (message, status = 400) => json({error:message}, status)
const cookie = (value, age) => ({'Set-Cookie':'__Host-staff=' + value + '; Secure; HttpOnly; SameSite=Strict; Path=/; Max-Age=' + age})
const validId = id => typeof id === 'string' && /^[\w.-]{1,96}$/.test(id)
const modId = /^[a-zA-Z0-9_-][a-zA-Z0-9_+.-]{0,63}$/
const blocked = new Set(['chroma','noodleextensions','replay','mbf_tools_recmod_1.40.8_7379'])
const effectVersions = new Map([['chroma','2.10.3'],['NoodleExtensions','1.6.3']])
const core = new Set(['bsml','custom-types','FakeId','lapiz','metacore','paper2_scotland2','datakeeper',
  'playlistcore','songcore','songdownloader','unicode','beatsaber-hook','tinyxml2','web-utils','beatsaverplusplus','song-details'])

// Staff can propose IDs only. The headset resolves the release and verifies its archive independently.
export function modOptions(feed) {
  const items=[]
  for(const [id,versions] of Object.entries(feed)){
    if(!modId.test(id)||core.has(id)||(blocked.has(id.toLowerCase())&&!effectVersions.has(id))||!versions)continue
    const keys=Object.keys(versions).filter(v=>/^\d{1,8}\.\d{1,8}\.\d{1,8}$/.test(v))
      .sort((a,b)=>b.localeCompare(a,'en',{numeric:true}))
    for(const version of keys){
      if(effectVersions.has(id)&&effectVersions.get(id)!==version)continue
      const m=versions[version]
      if(m?.id!==id||m.version!==version||m.modloader!=='Scotland2'||m.isLibrary||
        !/^[a-f0-9]{40}$/i.test(m.hash)||!/^https:\/\/github\.com\/[^/]+\/[^/]+\/releases\/download\/[^/]+\/[^/?]+\.qmod(?:\?.*)?$/i.test(m.download))continue
      const deps=m.dependencies??[]
      if(!Array.isArray(deps)||deps.some(d=>typeof d?.id!=='string'||(d.required!==false&&blocked.has(d.id.toLowerCase()))))continue
      items.push({id,version,name:typeof m.name==='string'&&m.name.trim()||id})
      break
    }
  }
  return items.sort((a,b)=>a.name.localeCompare(b.name))
}

const remediation = action => action==='mod-disable' || action==='mod-remove'
const needsCatalog = action => action==='mod-add' || action==='mod-enable'

export function validSteps(steps, catalog) {
  if (!Array.isArray(steps) || steps.length < 1 || steps.length > 8) return false
  const seen = new Set()
  for (const step of steps) {
    if (!step || typeof step.action !== 'string' || !Object.hasOwn(actions,step.action)) return false
    const mod = step.action.startsWith('mod-')
    if (Object.keys(step).length !== (mod ? 2 : 1)) return false
    if (mod) {
      if (typeof step.id!=='string' || !modId.test(step.id)) return false
      // The device checks installation and core status again before applying the change.
      if (remediation(step.action)) {
        if (core.has(step.id) || step.id.toLowerCase()==='mbf_tools_recmod_1.40.8_7379') return false
      } else if (!catalog.has(step.id)) return false
    }
    const key = step.action + ':' + (mod ? step.id : '')
    if (seen.has(key)) return false
    seen.add(key)
  }
  return true
}

export function createService({store, upstream=fetch, now=Date.now, discordKey=''}) {
  let options=[],expires=0,pending
  async function catalog(){
    if(now()<expires)return options
    if(!pending)pending=(async()=>{
      try {
        const response=await upstream('https://mods.bsquest.xyz/1.40.8_7379.json',{signal:AbortSignal.timeout(10000)})
        if(!response.ok)throw Error()
        const fresh=modOptions(await response.json())
        if(!fresh.length)throw Error()
        options=fresh
        expires=now()+900000
      } catch {
        expires=now()+30000
      }
    })().finally(()=>{pending=null})
    await pending
    return options
  }
  const sessions = new Map(), attempts = new Map(), listeners = new Set()
  const encoder=new TextEncoder()
  async function credential(purpose) {
    const key=await crypto.subtle.importKey('raw',encoder.encode(discordKey),{name:'HMAC',hash:'SHA-256'},false,['sign'])
    const bytes=await crypto.subtle.sign('HMAC',key,encoder.encode(purpose))
    return 'Bearer '+Array.from(new Uint8Array(bytes),n=>n.toString(16).padStart(2,'0')).join('')
  }
  function announce(id) {
    for (const send of listeners) send(id)
  }
  function changed(id,revision) {
    announce(id)
    if(discordKey) return credential('refresh-player').then(authorization=>upstream('https://chat.mbf.tools/api/update',{
      method:'POST',headers:{authorization,'X-Conversation':id,'Content-Type':'application/json'},
      body:JSON.stringify({revision}),redirect:'error',signal:AbortSignal.timeout(12000)
    })).then(r=>r.ok).catch(()=>false)
  }
  function stream(sid,user) {
    let stop
    const body=new ReadableStream({
      start(controller) {
        const send=id=>{
          if(sessions.get(sid)!==user || user.until<=now()) return stop()
          if(controller.desiredSize>0)controller.enqueue(encoder.encode(id?'data: '+id+'\n\n':': connected\n\n'))
        }
        const timer=setInterval(()=>send(),20000)
        stop=()=>{clearInterval(timer);listeners.delete(send);try{controller.close()}catch{}}
        listeners.add(send)
        send()
      },
      cancel(){stop()}
    })
    return new Response(body,{headers:{'Content-Type':'text/event-stream','Cache-Control':'no-store'}})
  }
  async function createPlan(steps) {
    const code=token()
    const item={steps,expiresAt:now()+lifetime}
    await store.set(['plan',code],item,{expireIn:lifetime})
    return code
  }
  const remote = async (key, path, body, method=body?'POST':'GET') => {
    const r = await upstream(chat+path, {
      method, redirect:'error', signal:AbortSignal.timeout(15000),
      headers:{'X-Admin-Key':key,'Content-Type':'application/json'},
      body:body ? JSON.stringify(body) : undefined
    })
    if (r.status===401 || r.status===403) throw error('Sign in with a valid chat admin key.',401)
    if (r.status===409) throw error('This message changed. Refresh the conversation and try again.',409)
    if (!r.ok) throw error('Chat returned HTTP '+r.status+'. Check the conversation before retrying.',502)
    return r.json()
  }
  const cleanup = () => {
    for (const map of [sessions, attempts]) for (const [id, entry] of map) if (entry.until <= now()) map.delete(id)
  }
  async function handle(request, ip) {
    const {pathname:path,searchParams:q} = new URL(request.url)
    const method = request.method
    if (method==='GET' && path==='/health') return json({ok:true})
    const plan = /^\/plan\/([a-f0-9]{32})$/.exec(path)
    if (method==='GET' && plan) {
      const item = (await store.get(['plan',plan[1]])).value
      if (!item || item.expiresAt<=now()) return error('This request expired. Ask support for another one.',404)
      if (request.headers.get('accept')?.includes('application/json')) return json(item)
      return new Response('<!doctype html><meta name="viewport" content="width=device-width, initial-scale=1"><link rel="stylesheet" href="/style.css"><title>Review support request</title><main class="login"><img src="/brand.png" alt="MBF Tools"><h1>Review on your Quest</h1><ol>'+
        item.steps.map(s=>'<li>'+actions[s.action]+(s.id?' · '+s.id:'')+'</li>').join('')+
        '</ol><p>Choose which steps to approve in MBF Tools. No information has been shared.</p><a class="primary" href="mbftools://staff-plan/'+plan[1]+'">Review in MBF Tools</a></main>',
        {headers:{'Content-Type':'text/html; charset=utf-8'}})
    }
    cleanup()
    if (!['GET','POST'].includes(method)) return error('Method not allowed.',405)
    if (method==='POST' && path==='/api/update') {
      if (!discordKey || request.headers.get('authorization')!==await credential('refresh-staff')) return error('Unauthorized.',401)
      const id=request.headers.get('x-conversation')
      if (!validId(id)) return error('Invalid conversation.')
      announce(id)
      return new Response(null,{status:204})
    }
    // Discord can create one review link. It cannot sign in, read chats or change mods.
    if (method==='POST' && path==='/api/discord/plan') {
      if (!discordKey || request.headers.has('origin') ||
          request.headers.get('authorization')!=='Bearer '+discordKey) return error('Unauthorized.',401)
      const action=request.headers.get('x-support-action')
      if (!['diagnostic','screenshot','video'].includes(action)) return error('Unknown request.')
      return json({code:await createPlan([{action}])},201)
    }
    let body = {}
    if (method==='POST') {
      if (request.headers.get('origin')!==site || request.headers.get('content-type')?.split(';')[0]!=='application/json') return error('Invalid origin or format.',403)
      if (+request.headers.get('content-length')>24000) return error('Too large.',413)
      const text = await request.text()
      if (text.length>24000) return error('Too large.',413)
      try {body=JSON.parse(text)} catch {return error('Invalid request.')}
      if (!body || typeof body!=='object') return error('Invalid request.')
    }
    const sid = request.headers.get('cookie')?.match(/(?:^|; *)__Host-staff=([a-f0-9]{32})(?:;|$)/)?.[1]
    if (method==='POST' && path==='/api/login') {
      const limit=attempts.get(ip) || {count:0,until:now()+300000}
      attempts.set(ip,limit)
      if (++limit.count>8) return error('Too many attempts. Try again in five minutes.',429)
      const {key,name}=body
      if (typeof key!=='string'|| !/^[!-~]{1,512}$/.test(key) || typeof name!=='string'|| !/^[\p{L}\p{N} ._-]{1,36}$/u.test(name.trim())) return error('Enter your display name and chat admin key.')
      await remote(key,'conversations')
      attempts.delete(ip)
      sessions.delete(sid)
      const id=token()
      sessions.set(id,{key,name:name.trim(),until:now()+14400000})
      return json({name:name.trim()},200,cookie(id,14400))
    }
    if (method==='POST'&&path==='/api/logout') {
      sessions.delete(sid)
      return json({ok:true},200,cookie('',0))
    }
    const user=sessions.get(sid)
    if (!user) return error('Please sign in.',401)
    if(method==='GET' && path==='/api/catalog'){
      const list=await catalog()
      return list.length?json(list):error('Mod list unavailable. Try again shortly.',503)
    }
    if(method==='GET' && path==='/api/events') return stream(sid,user)
    if (method==='GET' && path==='/api/inbox') {
      const {conversations}=await remote(user.key,'conversations')
      user.inbox=new Set(conversations.map(c=>c.id))
      const cases=await Promise.all(conversations.map(async c=>{
        const state=(await store.get(['case',c.id])).value
        return {id:c.id,name:c.name,preview:c.lastMessagePreview,time:c.lastMessageAt,role:c.lastMessageRole,
          resolved:Boolean(state?.resolved && state.resolved>=c.lastMessageAt)}
      }))
      return json({cases,name:user.name})
    }
    const id=method==='GET'?q.get('id'):body.id
    if (!validId(id)) return error('Select a conversation.')
    if (method==='GET'&&path==='/api/thread') {
      const {messages}=await remote(user.key,'messages?conversationId='+encodeURIComponent(id))
      const state=(await store.get(['case',id])).value
      return json({messages:messages.map(({id,text,role,senderName,createdAt,editedAt,deletedAt,senderId})=>
        ({id,text,role,senderName,createdAt,editedAt,deletedAt,discord:senderId?.startsWith('discord:')})),note:state?.note||''})
    }
    if(method==='POST' && (path==='/api/edit'||path==='/api/delete')) {
      const edit=path==='/api/edit'
      if(!validId(body.messageId))return error('Select a message.')
      if(edit&&(typeof body.text!=='string'||!body.text.trim()||body.text.length>8000))return error('Enter up to 8,000 characters.')
      const {messages}=await remote(user.key,'messages?conversationId='+encodeURIComponent(id))
      const m=messages.find(item=>item.id===body.messageId)
      if(!m||m.deletedAt||body.revision!==(m.editedAt||m.createdAt))return error('This message changed. Reopen it and try again.',409)
      if(edit && m.role!=='support')return error('Only staff replies can be edited.',403)
      const fields={conversationId:id,messageId:m.id,expectedRevision:body.revision}
      if(edit)fields.text=body.text.trim()
      const result=await remote(user.key,'messages',fields,edit?'PATCH':'DELETE')
      const updated=result.message || {...m,...(edit?{text:fields.text,editedAt:now()}:{deletedAt:now()})}
      const revision=result.discordSync?undefined:{
        ...updated,id:m.id,role:m.role,conversationId:id,originalText:m.originalText||m.text,
        discordCorrection:m.senderId?.startsWith('discord:')||false
      }
      const delivery=changed(id,revision)
      return json({ok:true,discordSync:!!result.discordSync||!!(await delivery)})
    }
    if (method==='POST'&&path==='/api/case') {
      const state=(await store.get(['case',id])).value||{}
      if (typeof body.note==='string') state.note=body.note.slice(0,2000)
      if (typeof body.resolved==='boolean') state.resolved=body.resolved?now():0
      await store.set(['case',id],state,{expireIn:2592000000})
      return json({ok:true})
    }
    if (method==='POST' && path==='/api/reply') {
      if (typeof body.message!=='string'||body.message.length>3500) return error('Use up to 3,500 characters.')
      let text=body.message.trim()
      if (body.steps!==undefined) {
        const needsMods=Array.isArray(body.steps)&&body.steps.some(step=>needsCatalog(step?.action))
        const ids=new Set(needsMods?(await catalog()).map(m=>m.id):[])
        if (!validSteps(body.steps,ids)) return error('Check the requested actions.')
      }
      if (!text && !body.steps) return error('Write a message or choose an action.')
      if (!user.inbox?.has(id)) {
        const {conversations}=await remote(user.key,'conversations')
        user.inbox=new Set(conversations.map(c=>c.id))
        if (!user.inbox.has(id)) return error('Conversation not found.',404)
      }
      if (body.steps) {
        const code=await createPlan(body.steps)
        const summary=body.steps.map(s=>actions[s.action]+(s.id?' · '+s.id:'')).join(', ')
        text=[text,summary,'[Review in MBF Tools]('+site+'/plan/'+code+') · Expires in 30 minutes. You can skip any step.'].filter(Boolean).join('\n\n')
      }
      const result=await remote(user.key,'messages',{conversationId:id,role:'support',senderName:user.name,senderId:'staff-'+user.name.replace(/\W/g,'_'),text})
      changed(id)
      return json({ok:true,message:result.message})
    }
    return error('Unknown action.',404)
  }
  return async (req,ip='local')=>{
    try {return await handle(req,ip)}
    catch(e){return e instanceof Response?e:error('Support is temporarily unavailable. Check the thread before retrying.',502)}
  }
}
