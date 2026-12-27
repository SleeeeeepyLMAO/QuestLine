-- QuestLine: people, friends, chats, messages and calls.
-- The app never writes to these tables directly. Every change goes through a function below,
-- which checks who is asking. Reading is limited to your own things by row level security.

create extension if not exists citext with schema extensions;
create extension if not exists pgcrypto with schema extensions;

create table public.profiles (
  id uuid primary key references auth.users on delete cascade,
  username extensions.citext not null unique check (username::text ~ '^[a-z0-9_.]{3,20}$'),
  display_name text not null check (char_length(btrim(display_name)) between 1 and 32),
  color smallint not null default 0 check (color between 0 and 7),
  username_changed_at timestamptz, name_changed_at timestamptz,
  last_seen timestamptz not null default now(), created_at timestamptz not null default now()
);
create table public.friends (
  a uuid not null references public.profiles on delete cascade, b uuid not null references public.profiles on delete cascade,
  asked_by uuid not null, accepted boolean not null default false, created_at timestamptz not null default now(),
  primary key (a, b), check (a < b), check (asked_by in (a, b))
);
create index on public.friends (b);
create table public.blocks (
  who uuid not null references public.profiles on delete cascade, whom uuid not null references public.profiles on delete cascade,
  created_at timestamptz not null default now(), primary key (who, whom)
);
create index on public.blocks (whom);
create table public.chats (
  id uuid primary key default gen_random_uuid(), is_group boolean not null, name text check (char_length(btrim(name)) between 1 and 40),
  owner uuid references public.profiles on delete set null, pair text unique, last_at timestamptz not null default now(), created_at timestamptz not null default now()
);
create table public.members (
  chat uuid not null references public.chats on delete cascade, person uuid not null references public.profiles on delete cascade,
  read_at timestamptz not null default now(), joined_at timestamptz not null default now(), primary key (chat, person)
);
create index on public.members (person);
create table public.messages (
  id uuid primary key, chat uuid not null references public.chats on delete cascade, sender uuid references public.profiles on delete set null,
  body text not null check (char_length(body) between 1 and 2000), sent_at timestamptz not null default clock_timestamp()
);
create index on public.messages (chat, sent_at desc);
create index on public.messages (sender, sent_at desc);
create table public.calls (
  id uuid primary key default gen_random_uuid(), chat uuid not null references public.chats on delete cascade,
  caller uuid references public.profiles on delete set null, started_at timestamptz not null default now(), answered_at timestamptz, ended_at timestamptz
);
create unique index one_call_per_chat on public.calls (chat) where ended_at is null;
create table public.call_people (
  call uuid not null references public.calls on delete cascade, person uuid not null references public.profiles on delete cascade,
  state text not null default 'ringing' check (state in ('ringing', 'in', 'declined', 'left', 'missed')),
  beat_at timestamptz not null default now(), primary key (call, person)
);
create index on public.call_people (person, state);
create table public.reports (
  id bigint generated always as identity primary key, reporter uuid references public.profiles on delete set null, about uuid references public.profiles on delete set null,
  reason text not null check (char_length(reason) between 1 and 1000), created_at timestamptz not null default now()
);
-- Only the account function can see these.
create schema private;
create table private.recovery (person uuid primary key references auth.users on delete cascade, code_hash text not null);
create table private.tries (key text not null, at timestamptz not null default now());
create index on private.tries (key, at);

-- ---------- small checks ----------
create function private.me() returns uuid language plpgsql stable security definer set search_path = '' as $$
declare u uuid := auth.uid(); begin
  if u is null then raise exception 'signed_out'; end if;
  if not exists (select 1 from public.profiles where id = u) then raise exception 'no_profile'; end if;
  return u; end $$;
create function private.in_chat(c uuid, u uuid) returns boolean language sql stable security definer set search_path = '' as $$ select exists (select 1 from public.members where chat = c and person = u) $$;
create function private.are_friends(x uuid, y uuid) returns boolean language sql stable security definer set search_path = '' as $$ select exists (select 1 from public.friends where a = least(x, y) and b = greatest(x, y) and accepted) $$;
create function private.blocked(x uuid, y uuid) returns boolean language sql stable security definer set search_path = '' as $$ select exists (select 1 from public.blocks where (who = x and whom = y) or (who = y and whom = x)) $$;
create function private.in_call(c text, u uuid) returns boolean language sql stable security definer set search_path = '' as $$ select exists (select 1 from public.call_people p join public.calls k on k.id = p.call where p.call::text = c and p.person = u and p.state in ('ringing', 'in') and k.ended_at is null) $$;
-- Too many of one thing too fast.
create function private.slow_down(k text, most int, span interval) returns void language plpgsql security definer set search_path = '' as $$ begin
  delete from private.tries where key = k and at < now() - span;
  if (select count(*) from private.tries where key = k) >= most then raise exception 'too_fast'; end if;
  insert into private.tries (key) values (k); end $$;
-- Tells one person's headset that something happened.
create function private.tell(u uuid, what text, data jsonb) returns void language plpgsql security definer set search_path = '' as $$ begin
  perform realtime.send(data, what, 'user:' || u::text, true); end $$;
create function private.card(u uuid) returns jsonb language sql stable security definer set search_path = '' as $$
  select jsonb_build_object('id', id, 'username', username, 'name', display_name, 'color', color, 'seen', last_seen) from public.profiles where id = u $$;

-- ---------- reading ----------
alter table public.profiles enable row level security; alter table public.friends enable row level security; alter table public.blocks enable row level security;
alter table public.chats enable row level security; alter table public.members enable row level security; alter table public.messages enable row level security;
alter table public.calls enable row level security; alter table public.call_people enable row level security; alter table public.reports enable row level security;
revoke all on all tables in schema public from anon, authenticated;
grant select on public.messages to authenticated;
create policy "your chats" on public.messages for select to authenticated using (private.in_chat(chat, (select auth.uid())));
grant usage on schema private to authenticated;
revoke all on all functions in schema private from public, anon, authenticated;
grant execute on function private.in_chat(uuid, uuid), private.in_call(text, uuid) to authenticated;

-- Your own mailbox is read only. A call's line is for the people in that call.
create policy "listen" on realtime.messages for select to authenticated using (realtime.topic() = 'user:' || (select auth.uid())::text or (realtime.topic() like 'call:%' and private.in_call(substr(realtime.topic(), 6), (select auth.uid()))));
create policy "speak" on realtime.messages for insert to authenticated with check (realtime.topic() like 'call:%' and private.in_call(substr(realtime.topic(), 6), (select auth.uid())));

-- ---------- profile ----------
create function public.make_profile(username text, name text, color int default 0) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := auth.uid(); n text := lower(btrim(username)); begin
  if u is null then raise exception 'signed_out'; end if;
  if n !~ '^[a-z0-9_.]{3,20}$' then raise exception 'bad_username'; end if;
  if char_length(btrim(name)) not between 1 and 32 then raise exception 'bad_name'; end if;
  insert into public.profiles (id, username, display_name, color) values (u, n, btrim(name), greatest(0, least(7, color)));
  return private.card(u);
exception when unique_violation then
  if exists (select 1 from public.profiles where id = u) then return private.card(u); end if; raise exception 'username_taken'; end $$;

create function public.rename_me(name text) returns void language plpgsql security definer set search_path = '' as $$
declare u uuid := private.me(); p public.profiles; begin
  select * into p from public.profiles where id = u for update;
  if btrim(name) = p.display_name then return; end if;
  if char_length(btrim(name)) not between 1 and 32 then raise exception 'bad_name'; end if;
  if p.name_changed_at > now() - interval '7 days' then raise exception 'name_wait'; end if;
  update public.profiles set display_name = btrim(name), name_changed_at = now() where id = u;
  perform private.tell(x.p, 'changed', '{}') from (select distinct person p from public.members where chat in (select chat from public.members where person = u)) x; end $$;

create function public.change_username(username text) returns void language plpgsql security definer set search_path = '' as $$
declare u uuid := private.me(); p public.profiles; n text := lower(btrim(username)); begin
  select * into p from public.profiles where id = u for update;
  if n = p.username::text then return; end if;
  if n !~ '^[a-z0-9_.]{3,20}$' then raise exception 'bad_username'; end if;
  if p.username_changed_at > now() - interval '30 days' then raise exception 'username_wait'; end if;
  begin update public.profiles q set username = n, username_changed_at = now() where q.id = u; exception when unique_violation then raise exception 'username_taken'; end;
  perform private.tell(x.p, 'changed', '{}') from (select case when a = u then b else a end p from public.friends where u in (a, b)) x; end $$;

create function public.set_color(color int) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  update public.profiles p set color = greatest(0, least(7, set_color.color)) where p.id = u; end $$;

-- ---------- friends ----------
create function public.add_friend(username text) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := private.me(); f uuid; r public.friends; begin
  perform private.slow_down('friend:' || u, 30, interval '1 hour');
  select id into f from public.profiles p where p.username = lower(btrim(add_friend.username))::extensions.citext;
  -- Someone who blocked you looks the same as someone who doesn't exist.
  if f is null or private.blocked(u, f) then raise exception 'not_found'; end if;
  if f = u then raise exception 'thats_you'; end if;
  select * into r from public.friends where a = least(u, f) and b = greatest(u, f) for update;
  if r.accepted then raise exception 'already_friends'; end if;
  if r.a is null then insert into public.friends (a, b, asked_by) values (least(u, f), greatest(u, f), u) on conflict do nothing; perform private.tell(f, 'friend_request', private.card(u)); return jsonb_build_object('state', 'asked', 'who', private.card(f)); end if;
  if r.asked_by = u then return jsonb_build_object('state', 'asked', 'who', private.card(f)); end if;
  update public.friends set accepted = true where a = r.a and b = r.b; perform private.tell(f, 'friend_accepted', private.card(u));
  return jsonb_build_object('state', 'friends', 'who', private.card(f)); end $$;

create function public.answer_friend(person uuid, yes boolean) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  if yes then update public.friends set accepted = true where a = least(u, person) and b = greatest(u, person) and asked_by = person and not accepted;
    if found then perform private.tell(person, 'friend_accepted', private.card(u)); end if;
  else delete from public.friends where a = least(u, person) and b = greatest(u, person) and not accepted; perform private.tell(person, 'changed', '{}'); end if; end $$;

create function public.remove_friend(person uuid) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  delete from public.friends where a = least(u, person) and b = greatest(u, person); perform private.tell(person, 'changed', '{}'); end $$;

create function public.block(person uuid, yes boolean) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  if person = u then return; end if;
  if yes then insert into public.blocks values (u, person) on conflict do nothing; delete from public.friends where a = least(u, person) and b = greatest(u, person); perform private.tell(person, 'changed', '{}');
  else delete from public.blocks where who = u and whom = person; end if; end $$;

create function public.report(person uuid, reason text) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  perform private.slow_down('report:' || u, 10, interval '1 day'); insert into public.reports (reporter, about, reason) values (u, person, left(btrim(reason), 1000)); end $$;

-- ---------- chats ----------
create function public.open_dm(person uuid) returns uuid language plpgsql security definer set search_path = '' as $$
declare u uuid := private.me(); c uuid; k text := least(u, person) || ':' || greatest(u, person); begin
  if not private.are_friends(u, person) then raise exception 'not_friends'; end if;
  insert into public.chats (is_group, pair) values (false, k) on conflict (pair) do nothing;
  select id into c from public.chats where pair = k;
  insert into public.members (chat, person) values (c, u), (c, open_dm.person) on conflict do nothing; return c; end $$;

create function public.make_group(name text, people uuid[]) returns uuid language plpgsql security definer set search_path = '' as $$
declare u uuid := private.me(); c uuid; all_of uuid[] := array(select distinct x from unnest(people) x where x <> u); begin
  if char_length(btrim(name)) not between 1 and 40 then raise exception 'bad_name'; end if;
  if cardinality(all_of) = 0 then raise exception 'nobody'; end if;
  if cardinality(all_of) > 49 then raise exception 'group_full'; end if;
  if exists (select 1 from unnest(all_of) x where not private.are_friends(u, x)) then raise exception 'not_friends'; end if;
  perform private.slow_down('group:' || u, 20, interval '1 day');
  insert into public.chats (is_group, name, owner) values (true, btrim(name), u) returning id into c;
  insert into public.members (chat, person) select c, x from unnest(all_of || u) x;
  perform private.tell(x, 'added', jsonb_build_object('chat', c, 'name', btrim(make_group.name), 'by', private.card(u))) from unnest(all_of) x; return c; end $$;

create function public.add_people(chat uuid, people uuid[]) returns void language plpgsql security definer set search_path = '' as $$
declare u uuid := private.me(); c public.chats; fresh uuid[]; begin
  select * into c from public.chats k where k.id = add_people.chat for update;   -- the lock keeps two adds from passing 50 together
  if not coalesce(c.is_group, false) or not private.in_chat(c.id, u) then raise exception 'not_yours'; end if;
  fresh := array(select distinct x from unnest(people) x where not private.in_chat(c.id, x));
  if exists (select 1 from unnest(fresh) x where not private.are_friends(u, x)) then raise exception 'not_friends'; end if;
  if (select count(*) from public.members m where m.chat = c.id) + cardinality(fresh) > 50 then raise exception 'group_full'; end if;
  insert into public.members (chat, person) select c.id, x from unnest(fresh) x;
  perform private.tell(x, 'added', jsonb_build_object('chat', c.id, 'name', c.name, 'by', private.card(u))) from unnest(fresh) x;
  perform private.tell(m.person, 'changed', '{}') from public.members m where m.chat = c.id and m.person <> all (fresh); end $$;

create function public.rename_group(chat uuid, name text) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  if char_length(btrim(name)) not between 1 and 40 then raise exception 'bad_name'; end if;
  update public.chats c set name = btrim(rename_group.name) where c.id = rename_group.chat and c.is_group and private.in_chat(c.id, u); if not found then raise exception 'not_yours'; end if;
  perform private.tell(m.person, 'changed', '{}') from public.members m where m.chat = rename_group.chat; end $$;

-- Leaving is always allowed. Only the owner can take someone else out.
create function public.remove_person(chat uuid, person uuid) returns void language plpgsql security definer set search_path = '' as $$
declare u uuid := private.me(); c public.chats; begin
  select * into c from public.chats k where k.id = remove_person.chat for update;
  if not coalesce(c.is_group, false) or not private.in_chat(c.id, u) or (person <> u and c.owner is distinct from u) then raise exception 'not_yours'; end if;
  update public.call_people p set state = 'left' from public.calls k where k.id = p.call and k.chat = c.id and k.ended_at is null and p.person = remove_person.person and p.state in ('ringing', 'in');
  delete from public.members m where m.chat = c.id and m.person = remove_person.person;
  if c.owner = remove_person.person then update public.chats k set owner = (select m.person from public.members m where m.chat = c.id order by joined_at limit 1) where k.id = c.id; end if;
  if not exists (select 1 from public.members m where m.chat = c.id) then delete from public.chats k where k.id = c.id; end if;
  perform private.tell(remove_person.person, 'removed', jsonb_build_object('chat', c.id));
  perform private.tell(m.person, 'changed', '{}') from public.members m where m.chat = c.id; end $$;

create function public.send_message(id uuid, chat uuid, body text) returns timestamptz language plpgsql security definer set search_path = '' as $$
declare u uuid := private.me(); c public.chats; t timestamptz; other uuid; begin
  select * into c from public.chats k where k.id = send_message.chat;
  if c.id is null or not private.in_chat(c.id, u) then raise exception 'not_yours'; end if;
  select m.sent_at into t from public.messages m where m.id = send_message.id and m.sender = u; if found then return t; end if;   -- a retry
  if (select count(*) from public.messages m where m.sender = u and m.sent_at > now() - interval '10 seconds') >= 12 then raise exception 'too_fast'; end if;
  if not c.is_group then select m.person into other from public.members m where m.chat = c.id and m.person <> u; if other is null or not private.are_friends(u, other) then raise exception 'not_friends'; end if; end if;
  insert into public.messages (id, chat, sender, body) values (send_message.id, c.id, u, btrim(send_message.body)) returning sent_at into t;
  update public.chats k set last_at = t where k.id = c.id; update public.members m set read_at = t where m.chat = c.id and m.person = u;
  -- In a group, people who blocked each other don't get each other's messages pushed.
  perform private.tell(m.person, 'message', jsonb_build_object('id', send_message.id, 'chat', c.id, 'body', btrim(send_message.body), 'at', t, 'from', private.card(u)))
    from public.members m where m.chat = c.id and m.person <> u and not private.blocked(m.person, u);
  return t; end $$;

create function public.mark_read(chat uuid) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  update public.members m set read_at = now() where m.chat = mark_read.chat and m.person = u; end $$;

-- ---------- calls ----------
create function private.tidy_call(c uuid) returns void language plpgsql security definer set search_path = '' as $$
declare k public.calls; here int; ringing int; begin
  select * into k from public.calls where id = c for update; if k.id is null or k.ended_at is not null then return; end if;
  update public.call_people set state = 'missed' where call = c and state = 'ringing' and beat_at < now() - interval '45 seconds';
  update public.call_people set state = 'left' where call = c and state = 'in' and beat_at < now() - interval '60 seconds';
  select count(*) filter (where state = 'in'), count(*) filter (where state = 'ringing') into here, ringing from public.call_people where call = c;
  if here = 0 or (here = 1 and ringing = 0) then
    update public.call_people set state = 'missed' where call = c and state = 'ringing';
    update public.call_people set state = 'left' where call = c and state = 'in';
    update public.calls set ended_at = now() where id = c;
    perform private.tell(m.person, 'call_ended', jsonb_build_object('call', c, 'chat', k.chat)) from public.members m where m.chat = k.chat;
  end if; end $$;

create function private.call_card(c uuid) returns jsonb language sql stable security definer set search_path = '' as $$
  select jsonb_build_object('id', k.id, 'chat', k.chat, 'caller', private.card(k.caller), 'started', k.started_at, 'group', h.name, 'is_group', h.is_group,
    'people', (select coalesce(jsonb_agg(jsonb_build_object('state', p.state, 'who', private.card(p.person))), '[]') from public.call_people p where p.call = k.id and p.state in ('in', 'ringing')))
  from public.calls k join public.chats h on h.id = k.chat where k.id = c $$;

-- Starts a call, or joins the one that is already going in this chat.
create function public.start_call(chat uuid) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := private.me(); c public.chats; k uuid; other uuid; begin
  select * into c from public.chats h where h.id = start_call.chat for update;
  if c.id is null or not private.in_chat(c.id, u) then raise exception 'not_yours'; end if;
  if not c.is_group then select m.person into other from public.members m where m.chat = c.id and m.person <> u; if other is null or not private.are_friends(u, other) then raise exception 'not_friends'; end if; end if;
  select id into k from public.calls x where x.chat = c.id and x.ended_at is null;
  if k is not null then perform private.tidy_call(k); if exists (select 1 from public.calls where id = k and ended_at is null) then return public.join_call(k); end if; end if;
  perform private.slow_down('call:' || u, 20, interval '10 minutes');
  insert into public.calls (chat, caller) values (c.id, u) returning id into k;
  insert into public.call_people (call, person, state) select k, m.person, case when m.person = u then 'in' else 'ringing' end from public.members m where m.chat = c.id and (m.person = u or not private.blocked(m.person, u));
  perform private.tell(p.person, 'call', private.call_card(k)) from public.call_people p where p.call = k and p.person <> u;
  return private.call_card(k); end $$;

create function public.join_call(call uuid) returns jsonb language plpgsql security definer set search_path = '' as $$
#variable_conflict use_column
declare u uuid := private.me(); k public.calls; begin
  select * into k from public.calls x where x.id = join_call.call for update;
  if k.id is null or k.ended_at is not null then raise exception 'call_over'; end if;
  if not private.in_chat(k.chat, u) then raise exception 'not_yours'; end if;
  if (select count(*) from public.call_people p where p.call = k.id and p.state = 'in' and p.person <> u) >= 8 then raise exception 'call_full'; end if;
  insert into public.call_people (call, person, state) values (k.id, u, 'in') on conflict (call, person) do update set state = 'in', beat_at = now();
  update public.calls set answered_at = coalesce(answered_at, now()) where id = k.id and u is distinct from k.caller;
  perform private.tell(p.person, 'call_people', private.call_card(k.id)) from public.call_people p where p.call = k.id and p.person <> u and p.state in ('in', 'ringing');
  -- Your other signed-in headset stops ringing.
  perform private.tell(u, 'call_answered', jsonb_build_object('call', k.id));
  return private.call_card(k.id); end $$;

create function public.leave_call(call uuid) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  update public.call_people p set state = case when p.state = 'in' then 'left' else 'declined' end where p.call = leave_call.call and p.person = u and p.state in ('in', 'ringing');
  perform private.tidy_call(leave_call.call);
  perform private.tell(p.person, 'call_people', private.call_card(leave_call.call)) from public.call_people p join public.calls k on k.id = p.call where p.call = leave_call.call and p.state = 'in' and k.ended_at is null; end $$;

create function public.beat_call(call uuid) returns jsonb language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  update public.call_people p set beat_at = now() where p.call = beat_call.call and p.person = u and p.state = 'in';
  perform private.tidy_call(beat_call.call);
  return case when exists (select 1 from public.calls k where k.id = beat_call.call and k.ended_at is null) then private.call_card(beat_call.call) end; end $$;

-- ---------- everything the app needs when it opens ----------
create function public.home() returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := auth.uid(); p public.profiles; begin
  if u is null then raise exception 'signed_out'; end if;
  update public.profiles set last_seen = now() where id = u returning * into p;
  if p.id is null then return jsonb_build_object('me', null); end if;
  return jsonb_build_object(
    'me', private.card(u) || jsonb_build_object('name_free_at', p.name_changed_at + interval '7 days', 'username_free_at', p.username_changed_at + interval '30 days'),
    'friends', (select coalesce(jsonb_agg(private.card(case when a = u then b else a end)), '[]') from public.friends where u in (a, b) and accepted),
    'asks', (select coalesce(jsonb_agg(private.card(asked_by)), '[]') from public.friends where u in (a, b) and not accepted and asked_by <> u),
    'asked', (select coalesce(jsonb_agg(private.card(case when a = u then b else a end)), '[]') from public.friends where asked_by = u and not accepted),
    'blocked', (select coalesce(jsonb_agg(private.card(whom)), '[]') from public.blocks where who = u),
    'chats', (select coalesce(jsonb_agg(x order by x->>'at' desc), '[]') from (select jsonb_build_object('id', c.id, 'group', c.is_group, 'name', c.name, 'owner', c.owner, 'at', c.last_at,
        'people', (select jsonb_agg(private.card(n.person) order by n.joined_at, n.person) from public.members n where n.chat = c.id),
        'last', (select jsonb_build_object('id', g.id, 'body', left(g.body, 200), 'at', g.sent_at, 'from', g.sender) from public.messages g where g.chat = c.id and (g.sender is null or not exists (select 1 from public.blocks b where b.who = u and b.whom = g.sender)) order by g.sent_at desc limit 1),
        'unread', (select count(*) from (select 1 from public.messages g where g.chat = c.id and g.sent_at > m.read_at and g.sender is distinct from u and not exists (select 1 from public.blocks b where b.who = u and b.whom = g.sender) limit 100) z)) x
      from public.members m join public.chats c on c.id = m.chat where m.person = u) y),
    'calls', (select coalesce(jsonb_agg(private.call_card(k.id)), '[]') from public.calls k join public.members m on m.chat = k.chat and m.person = u where k.ended_at is null and k.started_at > now() - interval '12 hours' and exists (select 1 from public.call_people q where q.call = k.id and q.state = 'in' and q.beat_at > now() - interval '60 seconds')),
    'past', (select coalesce(jsonb_agg(z), '[]') from (select jsonb_build_object('id', k.id, 'chat', k.chat, 'at', k.started_at, 'mine', k.caller = u, 'state', q.state, 'answered', k.answered_at is not null, 'seconds', extract(epoch from k.ended_at - k.answered_at)::int) z from public.call_people q join public.calls k on k.id = q.call where q.person = u and k.ended_at is not null order by k.started_at desc limit 60) w)); end $$;

create function public.i_am_here() returns void language sql security definer set search_path = '' as $$ update public.profiles set last_seen = now() where id = auth.uid() $$;

-- ---------- used only by the account function ----------
create function public.account_find(name text) returns table (id uuid, email text) language sql stable security definer set search_path = '' as $$ select p.id, a.email::text from public.profiles p join auth.users a on a.id = p.id where p.username = lower(btrim(name))::extensions.citext $$;
create function public.account_tries(key text, most int, minutes int) returns boolean language plpgsql security definer set search_path = '' as $$ begin perform private.slow_down(key, most, make_interval(mins => minutes)); return true; exception when others then return false; end $$;
create function public.account_set_code(person uuid, code text) returns void language sql security definer set search_path = '' as $$ insert into private.recovery values (person, extensions.crypt(code, extensions.gen_salt('bf'))) on conflict (person) do update set code_hash = excluded.code_hash $$;
create function public.account_check_code(person uuid, code text) returns boolean language sql stable security definer set search_path = '' as $$ select exists (select 1 from private.recovery r where r.person = account_check_code.person and r.code_hash = extensions.crypt(code, r.code_hash)) $$;

revoke all on all functions in schema public from public, anon, authenticated;
grant execute on function public.make_profile(text, text, int), public.rename_me(text), public.change_username(text), public.set_color(int), public.add_friend(text), public.answer_friend(uuid, boolean), public.remove_friend(uuid),
  public.block(uuid, boolean), public.report(uuid, text), public.open_dm(uuid), public.make_group(text, uuid[]), public.add_people(uuid, uuid[]), public.rename_group(uuid, text), public.remove_person(uuid, uuid), public.send_message(uuid, uuid, text),
  public.mark_read(uuid), public.start_call(uuid), public.join_call(uuid), public.leave_call(uuid), public.beat_call(uuid), public.home(), public.i_am_here() to authenticated;
grant execute on function public.account_find(text), public.account_tries(text, int, int), public.account_set_code(uuid, text), public.account_check_code(uuid, text) to service_role;
alter default privileges in schema public revoke execute on functions from public, anon, authenticated;

-- Picking a display name right after signing up doesn't use up the weekly change.
create function public.first_name(name text) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  if char_length(btrim(name)) not between 1 and 32 then raise exception 'bad_name'; end if;
  update public.profiles p set display_name = btrim(first_name.name) where p.id = u and p.name_changed_at is null and p.created_at > now() - interval '1 day'; if not found then raise exception 'name_wait'; end if; end $$;
revoke all on function public.first_name(text) from public, anon; grant execute on function public.first_name(text) to authenticated;
-- The tables created in the private schema and every function there stay out of reach of the app's own key.
revoke all on all tables in schema private from public, anon, authenticated;
revoke all on function private.tidy_call(uuid), private.call_card(uuid) from public, anon, authenticated;
