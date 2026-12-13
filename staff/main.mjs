import {createService} from './service.mjs'
const store=await Deno.openKv('/data/staff.sqlite')
const types={'/':'text/html; charset=utf-8','/style.css':'text/css','/app.js':'application/javascript','/catalog.json':'application/json','/brand.png':'image/png'}
const files=new Map()
for (const path of Object.keys(types)) files.set(path,await Deno.readFile('public'+(path==='/'?'/index.html':path)))
const catalog=new Set(JSON.parse(new TextDecoder().decode(files.get('/catalog.json'))).map(mod=>mod.id))
const discordKey=(await Deno.readTextFile('/run/secrets/discord-plan')).trim()
if (!/^[a-f0-9]{64}$/.test(discordKey)) throw new Error('Invalid Discord plan credential')
const service=createService({store,catalog,discordKey})
Deno.serve({port:8080}, async request=>{
  const {pathname:path}=new URL(request.url)
  const response=request.method==='GET'&&files.has(path)?
    new Response(files.get(path),{headers:{'Content-Type':types[path]}}):
    await service(request,request.headers.get('cf-connecting-ip')||'local')
  for (const [k,v] of Object.entries({'Cache-Control':'private,no-store','Referrer-Policy':'no-referrer','X-Content-Type-Options':'nosniff','X-Robots-Tag':'noindex, nofollow','Content-Security-Policy':"default-src 'self'; frame-ancestors 'none'; object-src 'none'; base-uri 'none'; form-action 'self'; connect-src 'self' https://logs.mbf.tools; img-src 'self'; script-src 'self'"})) response.headers.set(k,v)
  return response
})
