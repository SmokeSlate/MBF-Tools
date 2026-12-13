const $ = id => document.getElementById(id)
const labels = {diagnostic:'Request diagnostic',screenshot:'Request screenshot',video:'Request recording',launch:'Open Beat Saber','mod-add':'Add','mod-enable':'Enable','mod-disable':'Disable','mod-remove':'Remove'}
const hints = {diagnostic:'One log with installed mods, songs, recently played songs and playlists.',screenshot:'The next Quest screenshot is attached to the player’s draft.',video:'The next Quest recording is attached to the player’s draft when it stops.',launch:'Ask the player to test the game.'}
const element = (tag,text,cls='') => { const node=document.createElement(tag);node.textContent=text;node.className=cls;return node }
let cases=[],selected='',resolved=false,steps=[],draft=[],note='',last='',timer,loading=false,sending=false,epoch=0
let updates,revision,historyVersion=0,queued=false
const title = step => labels[step.action]+(step.id?' '+step.id:'')
function warn(text='') { $('status').textContent=text; $('status').hidden=!text }
function signout() {
  epoch++;clearInterval(timer)
  updates?.close();updates=null;revision=null
  $('revision-text').value=''
  for(const dialog of document.querySelectorAll('dialog'))dialog.close()
  for(const id of ['history','details','cases','steps','who','summary','title'])$(id).replaceChildren()
  for(const id of ['message','memo','filter','key'])$(id).value=''
  cases=[];steps=[];draft=[];selected='';note='';last='';resolved=false
  $('thread').hidden=$('desk').hidden=$('out').hidden=true;$('login').hidden=false
  $('desk').classList.remove('selected');$('empty').hidden=false
}
async function api(path,body) {
  const r=await fetch('/api/'+path,body===undefined?{}:{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)})
  const data=await r.json()
  if(r.status===401) signout()
  if(!r.ok)throw Error(data.error||'Could not load this request.')
  return data
}
const handle=fn=>async event=>{event?.preventDefault();warn();try{await fn(event)}catch(e){warn(e.message)}}
function button(text,fn){const el=element('button',text);el.type='button';el.onclick=handle(fn);return el}
function renderCases(){
  $('cases').replaceChildren()
  $('open').classList.toggle('active',!resolved);$('resolved').classList.toggle('active',resolved)
  const query=$('filter').value.trim().toLowerCase()
  for(const c of cases.filter(c=>c.resolved===resolved && (c.name+' '+c.id+' '+c.preview).toLowerCase().includes(query))){
    const item=button('',()=>select(c))
    item.classList.toggle('active',c.id===selected)
    item.append(element('b',c.name||c.id),element('span',c.preview),element('small',(c.role==='user'?'Player':'Support')+' · '+new Date(c.time).toLocaleString()))
    $('cases').append(item)
  }
  if(!$('cases').childElementCount)$('cases').append(element('p',query?'No matching conversations.':'No '+(resolved?'resolved':'open')+' cases.'))
}
async function diagnostic(code){
  const dest=$('details');dest.replaceChildren(element('p','Loading diagnostic…'));$('report').showModal()
  try{
    const r=await fetch('https://logs.mbf.tools/data/'+code,{credentials:'omit'})
    if(!r.ok)throw Error()
    const record=await r.json(),p=record.payload,library=p.library||{}
    dest.replaceChildren(element('p',p.device?.model+' · Beat Saber '+(p.beatSaber?.versionName||'unavailable')),element('p',record.summary||''))
    for(const [label,group] of [['Installed mods',p.mods],['Installed songs',library.songs],['Recently played',library.recent],['Playlists',library.playlists]]){
      const section=element('details',''),items=group?.items
      section.append(element('summary',label+' · '+(group?.available===false||!items?'Unavailable':group.count??items.length)))
      if(group?.reason)section.append(element('p',group.reason))
      if(items?.length){const list=element('ul','');for(const text of items)list.append(element('li',String(text)));section.append(list)}
      dest.append(section)
    }
    dest.append(link('Open full log','https://logs.mbf.tools/'+code))
  }catch{dest.replaceChildren(element('p','This log is unavailable or has expired.'),link('Open log viewer','https://logs.mbf.tools/'+code))}
}
function link(name,url){const a=element('a',name);a.href=url;a.target='_blank';a.rel='noopener noreferrer';return a}
function message(m){
  const el=element('article','','msg '+(m.role==='support'?'support':'player'))
  const stamp=new Date(m.createdAt).toLocaleString()+(m.discord?' · Discord':'')+(m.deletedAt?' · Deleted':m.editedAt?' · Edited':'')
  el.append(element('b',m.role==='user'?'Player':m.senderName),element('small','  ·  '+stamp))
  if(m.deletedAt)el.classList.add('deleted')
  else{
    const tools=element('span','','message-tools')
    if(m.role==='support')tools.append(button('Edit',()=>revise(m,false)))
    tools.append(button('Delete',()=>revise(m,true)))
    el.append(tools)
  }
  el.append(element('p',m.text))
  if(m.deletedAt)return el
  const codes=new Set(Array.from(m.text.matchAll(/(?:MBF log code:\s*|!s\s+|https:\/\/logs\.mbf\.tools\/)([a-z0-9]{5})\b/ig),match=>match[1].toLowerCase()))
  for(const code of codes)el.append(button('View diagnostic · '+code,()=>diagnostic(code)))
  for(const [url] of m.text.matchAll(/https:\/\/(?:chat\.mbf\.tools\/media\/|cdn\.discordapp\.com\/|media\.discordapp\.net\/|staff\.mbf\.tools\/plan\/)[^\s<>()]+/g))el.append(link(url.includes('/plan/')?'Review steps':'Open attachment',url))
  return el
}
function revise(m,deleting){
  revision={id:selected,messageId:m.id,revision:m.editedAt||m.createdAt,deleting}
  $('revision-title').textContent=deleting?'Delete this message?':'Edit reply'
  $('revision-text').value=m.text
  $('revision-text').readOnly=deleting
  $('revision-text').required=!deleting
  $('revision-help').textContent=(deleting?'This hides the message from the player. Staff keep a copy. ':'The player will see the updated reply. ')+
    (m.discord?'Discord keeps the original author’s post. The bot adds a correction in the thread.':deleting?'Discord will mark the post [DELETE].':'Discord will update the bot’s post.')
  $('revision-error').textContent=''
  $('revision-submit').textContent=deleting?'Delete message':'Save changes'
  $('revision-submit').classList.toggle('danger',deleting)
  $('revision').showModal()
  if(!deleting)$('revision-text').focus()
}
$('revise').onsubmit=async event=>{
  event.preventDefault()
  if(!revision||$('revision-submit').disabled)return
  const current=revision
  const {deleting,...fields}=current
  if(!deleting)fields.text=$('revision-text').value
  $('revision-submit').disabled=true
  try{
    const result=await api(deleting?'delete':'edit',fields)
    if(!result.discordSync)warn('Chat saved the change, but Discord has not confirmed it. Check the thread.')
    if(revision===current)$('revision').close()
    load(false).catch(e=>warn(e.message))
    await refresh()
  }catch(e){if(revision===current)$('revision-error').textContent=e.message}
  finally{$('revision-submit').disabled=false}
}
async function refresh(){
  if(!selected)return
  const version=++historyVersion,target=selected,stamp=epoch,data=await api('thread?id='+encodeURIComponent(target))
  if(stamp!==epoch||target!==selected||version!==historyVersion)return
  note=data.note
  const key=JSON.stringify(data.messages)
  if(key===last)return
  const list=$('history'),scroll=!last||list.scrollHeight-list.scrollTop-list.clientHeight<100
  last=key;list.replaceChildren(...data.messages.map(message))
  if(scroll)list.scrollTop=list.scrollHeight
}
async function select(c){
  if(sending)return
  if(selected!==c.id){
    if(($('message').value||steps.length)&&!confirm('Discard this unsent reply?'))return
    $('message').value='';last='';note='';setSteps([]);$('history').replaceChildren()
  }
  selected=c.id;$('desk').classList.add('selected')
  $('title').textContent=c.name||c.id;$('resolve').textContent=c.resolved?'Reopen':'Resolve'
  $('thread').hidden=false;$('empty').hidden=true;renderCases();await refresh()
}
function watch(){
  if(updates || !window.EventSource)return
  updates=new EventSource('/api/events')
  updates.onmessage=e=>{
    if(selected===e.data)refresh().catch(e=>warn(e.message))
    load(false).catch(e=>warn(e.message))
  }
  updates.onopen=()=>load().catch(e=>warn(e.message))
}
async function load(includeThread=true){
  if(loading){queued=true;return}
  loading=true
  const stamp=epoch
  try{
    const [data]=await Promise.all([api('inbox'),includeThread&&selected?refresh():null])
    if(stamp!==epoch)return
    cases=data.cases;$('who').textContent=data.name
    $('login').hidden=true;$('desk').hidden=$('out').hidden=false
    renderCases()
    if(selected)$('resolve').textContent=cases.find(c=>c.id===selected)?.resolved?'Reopen':'Resolve'
    watch()
    clearInterval(timer);timer=setInterval(()=>{if(!document.hidden)load().catch(e=>warn(e.message))},updates?.readyState===1?12000:3000)
  }finally{
    loading=false
    if(queued&&stamp===epoch){queued=false;load().catch(e=>warn(e.message))}
  }
}
function setSteps(value){
  steps=[...value];$('clear').hidden=!steps.length
  $('summary').textContent=steps.map(title).join(' → ')
  $('flow').textContent=steps.length?'Edit flow':'Build a flow'
}
function preview(){
  $('steps').replaceChildren()
  $('count').textContent=draft.length+' of 8';$('add').disabled=!draft.length;$('emptyflow').hidden=!!draft.length
  for(const [i,s] of draft.entries()){
    const row=element('li',''),line=element('div','','row')
    line.append(element('span',title(s),'spacer'),button('Remove',()=>{draft.splice(i,1);preview()}))
    row.append(line,element('small',hints[s.action]||'Requires a separate confirmation on the headset.'));$('steps').append(row)
  }
  for(const b of $('actions').children)b.disabled=draft.length>=8||draft.some(s=>s.action===b.dataset.action)
  $('modStep').disabled=draft.length>=8
}
function builder(){draft=[...steps];preview();$('builder').showModal()}
async function mods(){
  $('installedId').value=''
  $('operation').onchange()
  $('modDialog').showModal()
  const list=await api('catalog')
  $('catalog').replaceChildren(...list.map(item=>new Option(item.name+' · '+item.version,item.id)))
  $('knownIds').replaceChildren(...Array.from(new Set(['chroma','NoodleExtensions','replay',...list.map(m=>m.id)])).map(id=>new Option(id,id)))
}
$('operation').onchange=()=>{
  const installed=['mod-disable','mod-remove'].includes($('operation').value)
  $('installedLabel').hidden=!installed
  $('catalogLabel').hidden=installed
  $('impact').textContent=({'mod-add':'Install from the Quest mod list after the headset verifies the download.','mod-enable':'Enable the mod and its required dependencies.','mod-disable':'The mod stays installed. Dependent mods may also be disabled.','mod-remove':'Remove the mod from the headset. The player must confirm this change.'})[$('operation').value]}
$('chooseMod').onclick=()=>{
  const id=$('installedLabel').hidden?$('catalog').value:$('installedId').value.trim()
  if(!/^[a-zA-Z0-9_-][a-zA-Z0-9_+.-]{0,63}$/.test(id))return warn('Choose a mod or enter its exact installed ID.')
  const entry={action:$('operation').value,id}
  if(draft.length<8&&!draft.some(s=>title(s)===title(entry)))draft.push(entry)
  $('modDialog').close();preview()
}
for(const key of Object.keys(hints)){
  const b=button(labels[key]+'  ＋',()=>{draft.push({action:key});preview()})
  b.dataset.action=key;b.append(element('small',hints[key]));$('actions').append(b)
}
for(const id of ['diagnostic','screenshot'])$(id).onclick=()=>{if(steps.length>=8||steps.some(s=>s.action===id))return builder();setSteps([...steps,{action:id}]);$('message').focus()}
$('flow').onclick=builder;$('mods').onclick=handle(async()=>{builder();if(draft.length<8)await mods()})
$('modStep').onclick=handle(mods);$('clear').onclick=()=>setSteps([])
$('add').onclick=()=>{setSteps(draft);$('builder').close();$('message').focus()}
for(const b of document.querySelectorAll('[data-close]'))b.onclick=()=>b.closest('dialog').close()
$('login').onsubmit=handle(async()=>{const key=$('key').value;$('key').value='';await api('login',{key,name:$('name').value});await load()})
$('out').onclick=handle(async()=>{await api('logout',{});signout()})
$('filter').oninput=renderCases;$('open').onclick=()=>{resolved=false;renderCases()};$('resolved').onclick=()=>{resolved=true;renderCases()}
$('back').onclick=()=>$('desk').classList.remove('selected')
$('notes').onclick=()=>{$('memo').value=note;$('note').showModal()}
$('save').onclick=handle(async()=>{await api('case',{id:selected,note:$('memo').value});note=$('memo').value;$('note').close()})
$('resolve').onclick=handle(async()=>{const c=cases.find(c=>c.id===selected);await api('case',{id:c.id,resolved:!c.resolved});c.resolved=!c.resolved;$('resolve').textContent=c.resolved?'Reopen':'Resolve';renderCases()})
$('message').onkeydown=event=>{
  if(event.key!=='Enter'||event.shiftKey||event.isComposing||event.keyCode===229)return
  event.preventDefault()
  if(!event.repeat&&!sending&&($('message').value.trim()||steps.length))$('reply').requestSubmit()
}
$('reply').onsubmit=handle(async()=>{
  if(sending||!selected||(!$('message').value.trim()&&!steps.length))return
  sending=true;const b=$('reply').querySelector('.primary');b.disabled=true
  const pending=element('article','','msg support')
  pending.append(element('small','Sending…'),element('p',$('message').value||$('summary').textContent))
  $('history').append(pending)
  $('history').scrollTop=$('history').scrollHeight
  try{
    const text=$('message').value,submitted=steps,id=selected,stamp=epoch
    const result=await api('reply',{id,message:text,steps:submitted.length?submitted:undefined})
    if(id!==selected||stamp!==epoch)return
    if(result.message && pending.isConnected){
      pending.replaceWith(message(result.message))
      $('history').scrollTop=$('history').scrollHeight
    }
    if($('message').value===text)$('message').value=''
    if(steps===submitted)setSteps([])
    load(false).catch(e=>warn(e.message))
    refresh().catch(e=>warn(e.message))
  }finally{pending.remove();b.disabled=false;sending=false}
})
load().catch(e=>{if($('login').hidden){signout();warn(e.message)}})
