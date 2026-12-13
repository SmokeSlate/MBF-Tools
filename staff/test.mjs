import test from 'node:test'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {runInNewContext} from 'node:vm'
import {createService,validSteps,modOptions} from './service.mjs'

test('the selector only offers the two versions supported by Literal Fix',()=>{
  const feed={}
  for(const [id,v] of [['chroma','2.10.3'],['NoodleExtensions','1.6.3']]){
    feed[id]={}
    for(const version of [v,'9.9.9']){
      feed[id][version]={id,version,modloader:'Scotland2',hash:'a'.repeat(40),
        download:'https://github.com/user/demo/releases/download/v1/demo.qmod'}
    }
  }
  assert.deepEqual(modOptions(feed).map(m=>m.version),['2.10.3','1.6.3'])
})
const catalog=new Set(['CustomModels'])
test('staff changes wake a live inbox and preserve deleted text without allowing player impersonation',async()=>{
  const rows=[{role:'support',id:'reply1',createdAt:20,text:'old'},{role:'user',id:'user1',createdAt:21,text:'hello'}]
  const calls=[]
  const service=createService({store:{get:()=>({})},upstream:async(url,init)=>{
    if(init.method!=='GET')calls.push([init.method,JSON.parse(init.body)])
    return Response.json({messages:rows,conversations:[],discordSync:true})
  }})
  let cookie=''
  const origin='https://staff.mbf.tools'
  const api=(path,body)=>service(new Request(origin+'/api/'+path,{method:body?'POST':'GET',
    headers:{origin,cookie,'content-type':'application/json'},body:body&&JSON.stringify(body)}))
  assert.equal((await api('events')).status,401)
  cookie=(await api('login',{key:'key',name:'Test'})).headers.get('set-cookie').split(';')[0]
  const reader=(await api('events')).body.getReader()
  await reader.read()
  try{
    const edit={id:'demo',messageId:'reply1',text:'new',revision:20}
    assert.equal((await api('edit',{...edit,revision:12})).status,409)
    assert.equal((await api('edit',{...edit,messageId:'user1',revision:21})).status,403)
    assert.equal((await api('edit',edit)).status,200)
    assert.equal(new TextDecoder().decode((await reader.read()).value),'data: demo\n\n')
    assert.equal((await api('delete',{id:'demo',messageId:'user1',revision:21})).status,200)
    assert.deepEqual(calls.map(([method])=>method),['PATCH','DELETE'])
    rows[1].deletedAt=999
    const thread=await (await api('thread?id=demo')).json()
    assert.equal(thread.messages[1].text,'hello')
    assert.equal(thread.messages[1].deletedAt,999)
  }finally{await reader.cancel()}
})
test('the Discord key only creates short-lived review links for supported requests',async()=>{
  const state=new Map()
  let time=100
  const service=createService({discordKey:'bot-test',now:()=>time,store:{
    get:k=>({value:state.get(String(k))}),set:(k,v)=>state.set(String(k),v)
  },upstream:()=>assert.fail('No chat admin call')})
  const call=(action,key='bot-test',more={})=>service(new Request('https://staff.mbf.tools/api/discord/plan',
    {method:'POST',headers:{authorization:'Bearer '+key,'X-Support-Action':action,...more}}))
  assert.equal((await call('diagnostic','bad')).status,401)
  assert.equal((await call('diagnostic','bot-test',{origin:'https://example.org'})).status,401)
  for (const name of ['mod-remove','launch','unknown']) assert.equal((await call(name)).status,400)
  assert.equal(state.size,0)
  for (const action of ['diagnostic','screenshot','video']) {
    const response=await call(action)
    assert.equal(response.status,201)
    const {code}=await response.json()
    assert.match(code,/^[0-9a-f]{32}$/)
    const read=()=>service(new Request('https://staff.mbf.tools/plan/'+code,{headers:{accept:'application/json'}}))
    assert.deepEqual(await (await read()).json(),{steps:[{action}],expiresAt:time+1800000})
    time+=1800001
    assert.equal((await read()).status,404)
  }
})
test('reply keyboard shortcuts preserve composition, drafts and action-only replies',()=>{
  const controls=new Map()
  const node=()=>({value:'',dataset:{},append(){},classList:{remove(){}}})
  const document={createElement:node,querySelectorAll:()=>[],getElementById(id){
    if(!controls.has(id))controls.set(id,node())
    return controls.get(id)
  }}
  const context={document,fetch:()=>new Promise(()=>{})}
  runInNewContext(readFileSync(new URL('./public/app.js',import.meta.url),'utf8'),context)
  let submits=0
  controls.get('reply').requestSubmit=()=>submits++
  const input=controls.get('message')
  function enter(flags={}){
    let prevented=false
    input.onkeydown({key:'Enter',preventDefault(){prevented=true},...flags})
    return prevented
  }
  input.value='hello'
  for(const flags of [{shiftKey:true},{isComposing:true},{keyCode:229},{key:'x'}])assert(!enter(flags))
  assert(enter({repeat:true}))
  assert.equal(submits,0)
  assert(enter())
  assert.equal(submits,1)
  input.value=' '
  enter()
  assert.equal(submits,1)
  runInNewContext("setSteps([{action:'diagnostic'}])",context)
  enter()
  runInNewContext('sending=true',context)
  enter()
  assert.equal(submits,2)
})
test('allows one diagnostic plus separately approved captures and mod changes',()=>{
  assert(validSteps([{action:'diagnostic'},{action:'screenshot'},{action:'mod-disable',id:'CustomModels'}],catalog))
  for(const invalid of [[],[{action:'recent'}],[{action:'songs'}],[{action:'shell'}],[{action:'diagnostic',cmd:'x'}],[{action:'diagnostic'},{action:'diagnostic'}],[{action:'mod-enable',id:'fake'}]])assert(!validSteps(invalid,catalog))
})
test('gated inbox, draft, approval link, expiry and sign out',async()=>{
  let time=100,auth='',sent,requests=0
  const state=new Map()
  const service=createService({now:()=>time,store:{get:key=>({value:state.get(String(key))}),set:(k,v)=>state.set(String(k),v)},upstream:async(url,init)=>{
    if(url==='https://mods.bsquest.xyz/1.40.8_7379.json'){
      assert.equal(init.headers,undefined)
      if(++requests>1)return new Response('',{status:503})
      const release=(version,id='demo')=>({id,version,name:'Demo',hash:'a'.repeat(40),modloader:'Scotland2',
        download:'https://github.com/user/demo/releases/download/v1/demo.qmod'})
      return Response.json({demo:{'1.0.9':release('1.0.9'),'1.0.10':release('1.0.10')},
        chroma:{'1.0.0':release('1.0.0','chroma')},bad:{'1.0.0':release('1.0.0')}})
    }
    if(init.headers['X-Admin-Key']!=='fake')return new Response('',{status:403})
    if(init.body)sent=JSON.parse(init.body)
    return Response.json({conversations:[{id:'abc',lastMessageAt:50}],clientToken:'hidden',messages:[]})
  }})
  const origin='https://staff.mbf.tools'
  const api=(path,body,from=origin)=>service(new Request(origin+path,{method:body?'POST':'GET',headers:{cookie:auth,accept:'application/json',origin:from,'content-type':'application/json'},body:body&&JSON.stringify(body)}))
  assert.equal((await api('/api/inbox')).status,401)
  assert.equal((await api('/api/login',{name:'S',key:'invalid'})).status,401)
  const login=await api('/api/login',{name:'S',key:'fake'})
  assert.equal(login.status,200);auth=login.headers.get('set-cookie').split(';')[0]
  assert.equal((await api('/api/reply',{id:'abc',message:'hello'},'https://other.invalid')).status,403)
  assert.equal((await api('/api/reply',{id:'abc',message:'',steps:[{action:'recent'}]})).status,400)
  assert.equal((await api('/api/reply',{id:'missing',message:'x'})).status,404)
  assert(!sent)
  assert.equal(requests,0)
  const list=[{id:'demo',version:'1.0.10',name:'Demo'}]
  assert.deepEqual(await (await api('/api/catalog')).json(),list)
  assert.equal((await api('/api/reply',{id:'abc',steps:[{action:'mod-add',id:'bad'}],message:''})).status,400)
  assert.equal(requests,1)
  time+=900001
  assert.deepEqual(await (await api('/api/catalog')).json(),list)
  assert.equal(requests,2)
  const steps=[{action:'diagnostic'},{action:'screenshot'},{action:'mod-add',id:'demo'}]
  const response=await api('/api/reply',{id:'abc',steps,message:'Review'})
  assert.deepEqual(await response.json(),{ok:true});assert.equal(sent.role,'support')
  const path=sent.text.match(/\/plan\/[a-f0-9]{32}/)[0]
  assert.equal((await api('/api/case',{id:'abc',note:'Test',resolved:true})).status,200)
  assert.equal((await (await api('/api/inbox')).json()).cases[0].resolved,true)
  assert.equal((await (await api('/api/thread?id=abc')).json()).note,'Test')
  await api('/api/logout',{})
  assert.equal((await api('/api/inbox')).status,401)
  assert.deepEqual((await (await api(path)).json()).steps,steps)
  time+=1800001
  assert.equal((await api(path)).status,404)
})

test('remediation can name local mods but cannot install them or target core packages',()=>{
  for(const id of ['Chroma','NoodleExtensions','Replay','Local.Mod']) {
    for(const action of ['mod-disable','mod-remove']) assert(validSteps([{action,id}],catalog))
    for(const action of ['mod-add','mod-enable']) assert(!validSteps([{action,id}],catalog))
  }
  for(const id of ['songcore','custom-types','MBF_Tools_RecMod_1.40.8_7379','bad/id','']) {
    assert(!validSteps([{action:'mod-disable',id}],catalog))
  }
})
