import { createClient } from '@supabase/supabase-js'; import ws from 'ws'; import { randomUUID as id } from 'crypto'; import { execSync } from 'child_process'
const U='http://127.0.0.1:54321', K='eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZS1kZW1vIiwicm9sZSI6ImFub24iLCJleHAiOjE5ODM4MTI5OTZ9.CRXP1A7WOeoJeXxjNni43kdQwgnWNReilDMblYTn_I0'
let ok=0,bad=0; const is=(n,c,x)=>{c?ok++:(bad++,console.log('FAIL',n,JSON.stringify(x)?.slice(0,300)))}
const acc=(b,t)=>fetch(U+'/functions/v1/account',{method:'POST',headers:{'content-type':'application/json',apikey:K,authorization:'Bearer '+(t||K),'x-forwarded-for':'10.0.0.'+Math.floor(Math.random()*250)},body:JSON.stringify(b)}).then(async r=>({status:r.status,...await r.json()}))
const sql=q=>execSync(`psql postgresql://postgres:postgres@127.0.0.1:54322/postgres -Atc "${q}"`).toString().trim()
const tag=Date.now().toString(36).slice(-5)
async function person(n){const name=n+tag; const s=await acc({action:'signup',username:name,password:'correct horse 9',name:n}); if(!s.access_token) throw Error(JSON.stringify(s)); const c=createClient(U,K,{accessToken:async()=>s.access_token,realtime:{transport:ws}})
 const p={c,s,name,got:[],rpc:async(f,a)=>{const r=await c.rpc(f,a);return r.error?{err:r.error.message}:{ok:r.data}}}; p.id=(await p.rpc('home')).ok.me.id
 await new Promise((y,n)=>c.channel('user:'+p.id,{config:{private:true}}).on('broadcast',{event:'*'},m=>p.got.push(m)).subscribe((st,e)=>st==='SUBSCRIBED'?y():st==='CHANNEL_ERROR'&&n(e))); return p}
const wait=ms=>new Promise(r=>setTimeout(r,ms)), saw=(p,e)=>p.got.find(m=>m.event===e)
const a=await person('ann'),b=await person('bob'),x=await person('eve')
is('recovery code',/^(\w{4}-){3}\w{4}$/.test(a.s.recovery),a.s.recovery)
is('taken',(await acc({action:'signup',username:a.name,password:'whatever99'})).error==='username_taken')
is('short pw',(await acc({action:'signup',username:'zz'+tag,password:'short'})).error==='bad_password')
is('sign in',!!(await acc({action:'signin',username:a.name.toUpperCase(),password:'correct horse 9'})).access_token)
is('wrong pw',(await acc({action:'signin',username:a.name,password:'nope nope'})).error==='wrong')
let rec=await acc({action:'recover',username:b.name,password:'new password 1',code:b.s.recovery.toLowerCase()}); is('recover',!!rec.access_token,rec); is('old code dead',(await acc({action:'recover',username:b.name,password:'new password 2',code:b.s.recovery})).error==='wrong_code')
is('dm needs friends',(await a.rpc('open_dm',{person:b.id})).err==='not_friends')
is('ask',(await a.rpc('add_friend',{username:b.name})).ok?.state==='asked'); await wait(500); is('ask pushed',!!saw(b,'friend_request'),b.got)
is('cannot accept own',(await a.rpc('answer_friend',{person:b.id,yes:true}),(await a.rpc('home')).ok.friends.length===0))
await b.rpc('answer_friend',{person:a.id,yes:true}); is('friends',(await a.rpc('home')).ok.friends[0]?.id===b.id)
const dm=(await a.rpc('open_dm',{person:b.id})).ok; is('dm',!!dm); is('same dm',(await b.rpc('open_dm',{person:a.id})).ok===dm)
const m=id(); const t0=Date.now(); is('send',!!(await a.rpc('send_message',{id:m,chat:dm,body:'hi bob'})).ok); is('retry safe',!!(await a.rpc('send_message',{id:m,chat:dm,body:'hi bob'})).ok)
while(!saw(b,'message')&&Date.now()-t0<4000) await wait(10); console.log('message arrived in',Date.now()-t0,'ms'); is('pushed',saw(b,'message')?.payload.body==='hi bob',b.got)
is('bob unread',(await b.rpc('home')).ok.chats[0].unread===1); await b.rpc('mark_read',{chat:dm}); is('read',(await b.rpc('home')).ok.chats[0].unread===0)
is('bob reads',(await b.rpc('messages_of',{chat:dm})).ok?.length===1); is('eve reads nothing',(await x.rpc('messages_of',{chat:dm})).err==='not_yours'&&!(await x.c.from('messages').select()).data?.length)
is('eve cannot send',(await x.rpc('send_message',{id:id(),chat:dm,body:'x'})).err==='not_yours'); is('no direct insert',!!(await x.c.from('messages').insert({id:id(),chat:dm,sender:x.id,body:'x'})).error)
for(const t of ['profiles','friends','members','chats','calls','reports']) is('hidden '+t,!!(await x.c.from(t).select()).error)
is('eve cannot use account tools',!!(await x.rpc('account_find',{name:a.name})).err)
is('eve cannot listen to ann',await new Promise(y=>x.c.channel('user:'+a.id,{config:{private:true}}).subscribe(s=>s==='SUBSCRIBED'?y(false):s==='CHANNEL_ERROR'&&y(true))))
// calls
b.got.length=0; let call=(await a.rpc('start_call',{chat:dm})).ok; is('call',!!call?.id,call); await wait(400); is('rings',saw(b,'call')?.payload.id===call.id); is('eve cannot join',(await x.rpc('join_call',{call:call.id})).err==='not_yours')
is('eve cannot hear call line',await new Promise(y=>x.c.channel('call:'+call.id,{config:{private:true}}).subscribe(s=>s==='SUBSCRIBED'?y(false):s==='CHANNEL_ERROR'&&y(true))))
const line=p=>new Promise((y,n)=>{const ch=p.c.channel('call:'+call.id,{config:{private:true}}); p.heard=[]; ch.on('broadcast',{event:'signal'},m=>p.heard.push(m.payload)).subscribe((s,e)=>s==='SUBSCRIBED'?y(ch):s==='CHANNEL_ERROR'&&n(e))})
const la=await line(a); is('join',(await b.rpc('join_call',{call:call.id})).ok?.people.length===2); const lb=await line(b); await lb.send({type:'broadcast',event:'signal',payload:{to:a.id,x:1}}); await wait(400); is('signal',a.heard[0]?.x===1)
await b.rpc('leave_call',{call:call.id}); await wait(400); is('ends for both',!!saw(a,'call_ended')); is('beat says over',(await a.rpc('beat_call',{call:call.id})).ok===null); is('history',(await a.rpc('home')).ok.past[0]?.answered===true)
call=(await a.rpc('start_call',{chat:dm})).ok; await b.rpc('leave_call',{call:call.id}); is('decline ends',(await a.rpc('beat_call',{call:call.id})).ok===null); is('declined',(await b.rpc('home')).ok.past[0].state==='declined')
call=(await a.rpc('start_call',{chat:dm})).ok; sql(`update public.call_people set beat_at=now()-interval '50 seconds' where call='${call.id}' and state='ringing'`); await a.rpc('beat_call',{call:call.id}); is('no answer = missed',(await b.rpc('home')).ok.past[0].state==='missed')
// groups of 50
sql(`do \\$\\$ declare i int; u uuid; begin for i in 1..49 loop u:=gen_random_uuid(); insert into auth.users(id,instance_id,aud,role,email) values(u,'00000000-0000-0000-0000-000000000000','authenticated','authenticated',u||'@x.y'); insert into public.profiles(id,username,display_name) values(u,'g${tag}'||i,'G'||i); insert into public.friends values(least(u,'${a.id}'::uuid),greatest(u,'${a.id}'::uuid),u,true); end loop; end \\$\\$`)
const pals=(await a.rpc('home')).ok.friends.map(f=>f.id); is('50 friends',pals.length===50,pals.length)
is('51 refused',(await a.rpc('make_group',{name:'big',people:pals})).err==='group_full'); const g=(await a.rpc('make_group',{name:'Squad',people:pals.filter(i=>i!==b.id).slice(0,48).concat(b.id)})).ok; is('50 allowed',!!g); const last=pals.filter(i=>i!==b.id)[48]
is('51st refused',(await a.rpc('add_people',{chat:g,people:[last]})).err==='group_full'); is('stranger refused',(await b.rpc('add_people',{chat:g,people:[x.id]})).err==='not_friends'); is('bob cannot kick',(await b.rpc('remove_person',{chat:g,person:a.id})).err==='not_yours')
b.got.length=0; await a.rpc('send_message',{id:id(),chat:g,body:'hello squad'}); await wait(700); is('group push',saw(b,'message')?.payload.chat===g); await b.rpc('remove_person',{chat:g,person:b.id}); is('left',(await b.rpc('home')).ok.chats.length===1); is('left cannot read',(await b.rpc('messages_of',{chat:g})).err==='not_yours')
// names
is('first name is free',!(await x.rpc('first_name',{name:'Xander'})).err); is('still can rename',!(await x.rpc('rename_me',{name:'Xan'})).err); is('then waits',(await x.rpc('first_name',{name:'Again'})).err==='name_wait')
await a.rpc('rename_me',{name:'Annie'}); is('name once a week',(await a.rpc('rename_me',{name:'Ann again'})).err==='name_wait'); sql(`update public.profiles set name_changed_at=now()-interval '8 days' where id='${a.id}'`); is('after 7 days',!(await a.rpc('rename_me',{name:'Ann 2'})).err)
is('username',!(await a.rpc('change_username',{username:'new_'+tag})).err); is('30 days',(await a.rpc('change_username',{username:'newer_'+tag})).err==='username_wait'); is('sign in with new name',!!(await acc({action:'signin',username:'new_'+tag,password:'correct horse 9'})).access_token); is('old name dead',(await acc({action:'signin',username:a.name,password:'correct horse 9'})).error==='wrong')
// block
await b.rpc('block',{person:a.id,yes:true}); is('blocked dm',(await a.rpc('send_message',{id:id(),chat:dm,body:'x'})).err==='not_friends'); is('blocked call',(await a.rpc('start_call',{chat:dm})).err==='not_friends'); is('looks missing',(await a.rpc('add_friend',{username:b.name})).err==='not_found')
let e; for(let i=0;i<14;i++) e=(await a.rpc('send_message',{id:id(),chat:g,body:'spam'+i})).err||e; is('spam stopped',e==='too_fast',e)
let w; for(let i=0;i<12;i++) w=(await acc({action:'signin',username:x.name,password:'guess'+i})).error; is('guessing stopped',w==='too_fast',w)
is('delete',(await acc({action:'delete'},x.s.access_token)).ok===true); is('gone',(await acc({action:'signup',username:x.name,password:'whatever99'})).access_token!==undefined)
console.log('passed',ok,'failed',bad); process.exit()
