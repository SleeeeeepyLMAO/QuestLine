// Quick check of the live server. Makes accounts, uses them, deletes them.  node live.mjs <url> <key>
import { createClient } from '@supabase/supabase-js'; import ws from 'ws'; import { randomUUID as id } from 'crypto'
const [,,U,K]=process.argv; let ok=0,bad=0; const is=(n,c,x)=>{c?ok++:(bad++,console.log('FAIL',n,JSON.stringify(x)?.slice(0,300)))}
const acc=(b,t)=>fetch(U+'/functions/v1/account',{method:'POST',headers:{'content-type':'application/json',apikey:K,authorization:'Bearer '+(t||K)},body:JSON.stringify(b)}).then(async r=>({status:r.status,...await r.json()}))
const tag=Date.now().toString(36).slice(-6), wait=ms=>new Promise(r=>setTimeout(r,ms)), saw=(p,e)=>p.got.find(m=>m.event===e)
async function person(n){const name='test_'+n+tag; const s=await acc({action:'signup',username:name,password:'correct horse 9',name:n}); if(!s.access_token) throw Error(JSON.stringify(s)); const c=createClient(U,K,{accessToken:async()=>s.access_token,realtime:{transport:ws}})
 const p={c,s,name,got:[],rpc:async(f,a)=>{const r=await c.rpc(f,a);return r.error?{err:r.error.message}:{ok:r.data}}}; p.id=(await p.rpc('home')).ok.me.id
 await new Promise((y,n)=>c.channel('user:'+p.id,{config:{private:true}}).on('broadcast',{event:'*'},m=>p.got.push(m)).subscribe((st,e)=>st==='SUBSCRIBED'?y():st==='CHANNEL_ERROR'&&n(e))); return p}
const a=await person('ann'),b=await person('bob'); is('recovery code',/^(\w{4}-){3}\w{4}$/.test(a.s.recovery))
is('sign in',!!(await acc({action:'signin',username:a.name.toUpperCase(),password:'correct horse 9'})).access_token); is('wrong pw',(await acc({action:'signin',username:a.name,password:'nope nope'})).error==='wrong')
const back=await acc({action:'recover',username:b.name,password:'new password 1',code:b.s.recovery}); is('recover',!!back.access_token)
await a.rpc('add_friend',{username:b.name}); await wait(900); is('request arrives',!!saw(b,'friend_request'),b.got); await b.rpc('answer_friend',{person:a.id,yes:true})
// games and pictures
b.got.length=0; is('playing',!(await a.rpc('playing',{pkg:'com.AnotherAxiom.GorillaTag',name:'Gorilla Tag'})).err); await wait(700); is('friend hears it',saw(b,'playing')?.payload.game?.name==='Gorilla Tag',b.got); is('friend sees it',(await b.rpc('home')).ok.friends[0].game?.pkg==='com.AnotherAxiom.GorillaTag')
is('bad game refused',!!(await a.rpc('playing',{pkg:'x y',name:'z'})).err); await a.rpc('playing',{pkg:null,name:null}); is('stops',(await b.rpc('home')).ok.friends[0].game===null)
const jpg=new Blob([Uint8Array.from([255,216,255,224,0,16,74,70,73,70,0,1,255,217])],{type:'image/jpeg'}), put=(who,path,body=jpg,type='image/jpeg')=>fetch(U+'/storage/v1/object/faces/'+path,{method:'POST',headers:{apikey:K,authorization:'Bearer '+who.s.access_token,'content-type':type},body}).then(r=>r.ok)
const pic=a.id+'/'+id()+'.jpg'; is('upload',await put(a,pic)); is('set',!(await a.rpc('set_photo',{path:pic})).err); is('friend sees picture',(await b.rpc('home')).ok.friends[0].photo===pic); is('picture opens',(await fetch(U+'/storage/v1/object/public/faces/'+pic)).ok)
is('not into your folder',!(await put(b,a.id+'/'+id()+'.jpg'))); is('not your picture',(await b.rpc('set_photo',{path:pic})).err==='not_yours'); is('only jpg',!(await put(a,a.id+'/'+id()+'.png',jpg,'image/png'))); for(let i=0;i<4;i++) await put(a,a.id+'/'+id()+'.jpg'); is('five at most',!(await put(a,a.id+'/'+id()+'.jpg')))
const dm=(await a.rpc('open_dm',{person:b.id})).ok; const t=Date.now(); await a.rpc('send_message',{id:id(),chat:dm,body:'hi bob'}); while(!saw(b,'message')&&Date.now()-t<6000) await wait(5); console.log('message took',Date.now()-t,'ms'); is('message',saw(b,'message')?.payload.body==='hi bob')
const g=(await a.rpc('make_group',{name:'Squad',people:[b.id]})).ok; is('group',!!g)
const call=(await a.rpc('start_call',{chat:dm})).ok; await wait(900); is('rings',saw(b,'call')?.payload.id===call.id); is('answers',(await b.rpc('join_call',{call:call.id})).ok?.people.length===2)
const line=p=>new Promise((y,n)=>{const c=p.c.channel('call:'+call.id,{config:{private:true}}).on('broadcast',{event:'signal'},m=>p.sig=m.payload); c.subscribe((s,e)=>s==='SUBSCRIBED'?y(c):s==='CHANNEL_ERROR'&&n(e))}); await line(b); const la=await line(a); await la.send({type:'broadcast',event:'signal',payload:{x:1}}); await wait(900); is('call line',b.sig?.x===1)
await b.rpc('leave_call',{call:call.id}); await wait(700); is('ends',!!saw(a,'call_ended'))
const anon=createClient(U,K); is('strangers read nothing',!(await anon.from('messages').select()).data?.length); is('strangers can not call',!!(await anon.rpc('home')).error); is('no peeking at accounts',!!(await a.c.rpc('account_find',{name:b.name})).error&&!!(await a.c.from('profiles').select()).error)
is('old sessions end after a reset',(await acc({action:'delete'},b.s.access_token)).error==='signed_out'); for(const t of [a.s.access_token,back.access_token]) is('delete',(await acc({action:'delete'},t)).ok===true)
is('picture gone with the account',!(await fetch(U+'/storage/v1/object/public/faces/'+pic+'?x='+Date.now())).ok)
console.log('passed',ok,'failed',bad); process.exit()
