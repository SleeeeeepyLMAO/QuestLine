-- Photos, GIFs, videos and voice messages, plus reactions, replies, editing, unsending, read marks, typing, pinning, muting and search.
alter table public.messages drop constraint messages_body_check;
alter table public.messages add media jsonb, add reply uuid references public.messages on delete set null, add edited_at timestamptz, add gone boolean not null default false,
  add constraint messages_body_check check (char_length(body) <= 2000 and (gone or media is not null or char_length(body) >= 1));
create index on public.messages (reply) where reply is not null;
create index on public.messages ((media->>'path')) where media is not null; create index on public.messages ((media->>'thumb')) where media is not null;
alter table public.members add muted boolean not null default false, add pinned boolean not null default false;

create table public.reactions (
  message uuid not null references public.messages on delete cascade, person uuid not null references public.profiles on delete cascade,
  emoji text not null check (char_length(emoji) between 1 and 12), at timestamptz not null default now(), primary key (message, person)
);
create index on public.reactions (person);
alter table public.reactions enable row level security;
revoke all on public.reactions from anon, authenticated;
-- The app reads messages through a function now. Direct reading stays for 2.4 and older, and still only covers your own chats.

-- Same as before, but asking many times at once can't slip past the limit.
create or replace function private.slow_down(k text, most int, span interval) returns void language plpgsql security definer set search_path = '' as $$ begin
  perform pg_advisory_xact_lock(hashtextextended(k, 0));
  delete from private.tries where key = k and at < now() - span;
  if (select count(*) from private.tries where key = k) >= most then raise exception 'too_fast'; end if;
  insert into private.tries (key) values (k); end $$;

-- What a file in a chat may look like. The path says which chat it's in and who sent it.
create function private.good_media(m jsonb, c uuid, u uuid) returns boolean language sql immutable set search_path = '' as $$
  select case when jsonb_typeof(m) = 'object' then coalesce(m->>'kind', '') in ('photo', 'gif', 'video', 'voice')
    and coalesce(m->>'path', '') ~ ('^' || c || '/' || u || '/[0-9a-f-]{36}\.(jpg|png|gif|webp|mp4|m4a)$')
    and coalesce(m->>'thumb', c || '/' || u || '/00000000-0000-0000-0000-000000000000.jpg') ~ ('^' || c || '/' || u || '/[0-9a-f-]{36}\.jpg$')
    and coalesce(jsonb_typeof(m->'w'), 'number') = 'number' and coalesce(jsonb_typeof(m->'h'), 'number') = 'number' and coalesce(jsonb_typeof(m->'seconds'), 'number') = 'number'
    and not jsonb_path_exists(m, '$ ? (@.w < 0 || @.w > 20000 || @.h < 0 || @.h > 20000 || @.seconds < 0 || @.seconds > 86400)')
    and pg_column_size(m) < 1000 and not exists (select 1 from jsonb_object_keys(m) k where k not in ('kind', 'path', 'thumb', 'w', 'h', 'seconds')) else false end $$;

-- One message, the way the app wants it.
create function private.note(g public.messages) returns jsonb language sql stable security definer set search_path = '' as $$
  select jsonb_strip_nulls(jsonb_build_object('id', g.id, 'chat', g.chat, 'from', g.sender, 'body', case when g.gone then '' else g.body end, 'at', g.sent_at, 'media', case when not g.gone then g.media end,
    'edited', case when g.edited_at is not null and not g.gone then true end, 'gone', case when g.gone then true end,
    'reply', (select jsonb_build_object('id', r.id, 'from', r.sender, 'body', case when r.gone then '' else left(r.body, 140) end, 'kind', case when not r.gone then r.media->>'kind' end, 'gone', r.gone) from public.messages r where r.id = g.reply),
    'reactions', (select jsonb_agg(jsonb_build_object('emoji', x.emoji, 'who', x.person) order by x.at) from public.reactions x where x.message = g.id))) $$;
create function private.tell_chat(c uuid, u uuid, what text, data jsonb) returns void language plpgsql security definer set search_path = '' as $$ begin
  perform private.tell(m.person, what, data) from public.members m where m.chat = c and m.person <> u and not private.blocked(m.person, u); end $$;
revoke all on function private.good_media(jsonb, uuid, uuid), private.note(public.messages), private.tell_chat(uuid, uuid, text, jsonb) from public, anon, authenticated;

create function public.messages_of(chat uuid, before timestamptz default null) returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := private.me(); begin
  if not private.in_chat(messages_of.chat, u) then raise exception 'not_yours'; end if;
  return (select coalesce(jsonb_agg(private.note(g) order by g.sent_at desc), '[]') from (select * from public.messages m where m.chat = messages_of.chat and (before is null or m.sent_at < before)
    and (m.sender is null or not exists (select 1 from public.blocks b where b.who = u and b.whom = m.sender)) order by m.sent_at desc limit 50) g); end $$;

create function public.send_note(id uuid, chat uuid, body text, media jsonb default null, reply uuid default null) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := private.me(); c public.chats; g public.messages; other uuid; t text := btrim(coalesce(send_note.body, ''), E' \n\r\t'); begin
  select * into c from public.chats k where k.id = send_note.chat;
  if c.id is null or not private.in_chat(c.id, u) then raise exception 'not_yours'; end if;
  perform pg_advisory_xact_lock(hashtextextended('send:' || u, 0));   -- one at a time, so a double tap or a burst can't get past the next two checks
  select * into g from public.messages m where m.id = send_note.id; if found then if g.sender is distinct from u then raise exception 'not_yours'; end if; return private.note(g); end if;   -- a retry
  if (select count(*) from public.messages m where m.sender = u and m.sent_at > now() - interval '10 seconds') >= 12 then raise exception 'too_fast'; end if;
  if not c.is_group then select m.person into other from public.members m where m.chat = c.id and m.person <> u; if other is null or not private.are_friends(u, other) then raise exception 'not_friends'; end if; end if;
  if send_note.media is not null then
    if not private.good_media(send_note.media, c.id, u) then raise exception 'bad_file'; end if;
    if not exists (select 1 from storage.objects o where o.bucket_id = 'media' and o.name = send_note.media->>'path') then raise exception 'bad_file'; end if;
  elsif t = '' then raise exception 'empty'; end if;
  if send_note.reply is not null and not exists (select 1 from public.messages r where r.id = send_note.reply and r.chat = c.id) then raise exception 'not_yours'; end if;
  insert into public.messages (id, chat, sender, body, media, reply) values (send_note.id, c.id, u, t, send_note.media, send_note.reply) returning * into g;
  update public.chats k set last_at = g.sent_at where k.id = c.id; update public.members m set read_at = g.sent_at where m.chat = c.id and m.person = u;
  -- 'from' stays the sender's card here, as before.
  perform private.tell_chat(c.id, u, 'message', private.note(g) || jsonb_build_object('from', private.card(u)));
  return private.note(g); end $$;

create function public.edit_note(id uuid, body text) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := private.me(); g public.messages; t text := btrim(coalesce(edit_note.body, ''), E' \n\r\t'); begin
  perform private.slow_down('edit:' || u, 60, interval '10 minutes');
  if t = '' or char_length(t) > 2000 then raise exception 'empty'; end if;
  update public.messages m set body = t, edited_at = now() where m.id = edit_note.id and m.sender = u and not m.gone and m.sent_at > now() - interval '15 minutes' and private.in_chat(m.chat, u) returning * into g;
  if g.id is null then raise exception 'too_late'; end if;
  perform private.tell_chat(g.chat, u, 'note', private.note(g)); return private.note(g); end $$;

-- Unsending empties the message for everyone. The file, if there was one, can't be opened from then on.
create function public.unsend(id uuid) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := private.me(); g public.messages; begin
  update public.messages m set body = '', media = null, gone = true where m.id = unsend.id and m.sender = u and not m.gone and private.in_chat(m.chat, u) returning * into g;
  if g.id is null then raise exception 'not_yours'; end if;
  delete from public.reactions r where r.message = g.id;
  perform private.tell_chat(g.chat, u, 'note', private.note(g)); return private.note(g); end $$;

-- One reaction per person. The same one again takes it back.
create function public.react(id uuid, emoji text) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := private.me(); g public.messages; old text; begin
  select * into g from public.messages m where m.id = react.id and private.in_chat(m.chat, u) for no key update;   -- waits for an unsend or another reaction
  if g.id is null or g.gone then raise exception 'not_yours'; end if;
  if coalesce(react.emoji, '') not in ('❤️', '😂', '👍', '👎', '😮', '😢', '🔥', '🎮') then raise exception 'bad_emoji'; end if;
  perform private.slow_down('react:' || u, 60, interval '1 minute');
  select r.emoji into old from public.reactions r where r.message = g.id and r.person = u;
  if old = react.emoji then delete from public.reactions r where r.message = g.id and r.person = u;
  else insert into public.reactions as r (message, person, emoji) values (g.id, u, react.emoji) on conflict (message, person) do update set emoji = excluded.emoji, at = now(); end if;
  perform private.tell_chat(g.chat, u, 'note', private.note(g) || case when old is null and g.sender is distinct from u then jsonb_build_object('reacted', jsonb_build_object('emoji', react.emoji, 'who', private.card(u))) else '{}' end);
  return private.note(g); end $$;

create or replace function public.mark_read(chat uuid) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); was timestamptz; news boolean; begin
  select m.read_at into was from public.members m where m.chat = mark_read.chat and m.person = u; if not found then return; end if;
  news := exists (select 1 from public.messages g where g.chat = mark_read.chat and g.sent_at > was and g.sender is distinct from u);
  update public.members m set read_at = now() where m.chat = mark_read.chat and m.person = u;
  if news then perform private.tell_chat(mark_read.chat, u, 'read', jsonb_build_object('chat', mark_read.chat, 'who', u, 'at', now())); end if; end $$;

create function public.typing(chat uuid) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  if not private.in_chat(typing.chat, u) then raise exception 'not_yours'; end if;
  perform private.slow_down('typing:' || u, 30, interval '1 minute');
  perform private.tell_chat(typing.chat, u, 'typing', jsonb_build_object('chat', typing.chat, 'who', u)); end $$;

create function public.chat_options(chat uuid, muted boolean, pinned boolean) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  update public.members m set muted = chat_options.muted, pinned = chat_options.pinned where m.chat = chat_options.chat and m.person = u; if not found then raise exception 'not_yours'; end if; end $$;

create function public.find_notes(words text) returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := private.me(); q text := '%' || replace(replace(replace(left(btrim(words), 60), '\', '\\'), '%', '\%'), '_', '\_') || '%'; begin
  if char_length(btrim(words)) < 2 then return '[]'; end if;
  return (select coalesce(jsonb_agg(private.note(g) order by g.sent_at desc), '[]') from (select m.* from public.messages m join public.members p on p.chat = m.chat and p.person = u where not m.gone and m.body ilike q
    and (m.sender is null or not exists (select 1 from public.blocks b where b.who = u and b.whom = m.sender)) order by m.sent_at desc limit 40) g); end $$;

-- ---------- files in chats ----------
-- Private: only people in the chat can open them. The free plan has 1 GB for everyone, so each person gets a share and the oldest files make room.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types) values ('media', 'media', false, 26214400, array['image/jpeg', 'image/png', 'image/gif', 'image/webp', 'video/mp4', 'audio/mp4']) on conflict (id) do nothing;
create function private.media_chat(name text) returns uuid language sql immutable set search_path = '' as $$ select case when name ~ '^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}/[0-9a-f-]{36}/[0-9a-f-]{36}\.[a-z0-9]{3,4}$' then split_part(name, '/', 1)::uuid end $$;
create function private.may_open(name text, u uuid) returns boolean language sql stable security definer set search_path = '' as $$
  select private.in_chat(private.media_chat(name), u) and (split_part(name, '/', 2) = u::text or exists (select 1 from public.messages m where m.chat = private.media_chat(may_open.name) and m.sender::text = split_part(may_open.name, '/', 2) and not m.gone and m.media is not null
    and (m.media->>'path' = may_open.name or m.media->>'thumb' = may_open.name))) $$;
create function private.may_add(name text, u uuid) returns boolean language sql stable security definer set search_path = '' as $$
  select split_part(name, '/', 2) = u::text and private.in_chat(private.media_chat(name), u)
    and (select count(*) < 400 and coalesce(sum((o.metadata->>'size')::bigint), 0) < 125829120 from storage.objects o where o.bucket_id = 'media' and o.owner_id = u::text) $$;
revoke all on function private.media_chat(text), private.may_open(text, uuid), private.may_add(text, uuid) from public, anon;
grant execute on function private.media_chat(text), private.may_open(text, uuid), private.may_add(text, uuid) to authenticated;
create policy "add a file to your chat" on storage.objects for insert to authenticated with check (bucket_id = 'media' and private.may_add(name, (select auth.uid())));
create policy "open files in your chats" on storage.objects for select to authenticated using (bucket_id = 'media' and (owner_id = (select auth.uid())::text or private.may_open(name, (select auth.uid()))));
create policy "remove your files" on storage.objects for delete to authenticated using (bucket_id = 'media' and owner_id = (select auth.uid())::text);
-- Your oldest files, once you're over 90 MB or 300 files. The app removes them before it sends the next one.
create function public.old_files() returns setof text language sql stable security definer set search_path = '' as $$
  select name from (select o.name, sum(coalesce((o.metadata->>'size')::bigint, 0)) over (order by o.created_at desc, o.name) s, row_number() over (order by o.created_at desc, o.name) n from storage.objects o where o.bucket_id = 'media' and o.owner_id = auth.uid()::text) x where s > 94371840 or n > 300 $$;
-- Used only by the account function, when somebody deletes their account.
create function public.account_files(person uuid) returns setof text language sql stable security definer set search_path = '' as $$ select o.name from storage.objects o where o.bucket_id = 'media' and o.owner_id = person::text limit 500 $$;
revoke all on function public.account_files(uuid) from public, anon, authenticated; grant execute on function public.account_files(uuid) to service_role;

revoke all on function public.messages_of(uuid, timestamptz), public.send_note(uuid, uuid, text, jsonb, uuid), public.edit_note(uuid, text), public.unsend(uuid), public.react(uuid, text), public.typing(uuid), public.chat_options(uuid, boolean, boolean), public.find_notes(text), public.old_files() from public, anon;
grant execute on function public.messages_of(uuid, timestamptz), public.send_note(uuid, uuid, text, jsonb, uuid), public.edit_note(uuid, text), public.unsend(uuid), public.react(uuid, text), public.typing(uuid), public.chat_options(uuid, boolean, boolean), public.find_notes(text), public.old_files() to authenticated;

-- The chat list learns about files, unsent messages, who read what, pins and mutes.
do $$ declare f text := pg_get_functiondef('public.home()'::regprocedure); g text; begin
  g := replace(f, '''body'', left(g.body, 200), ''at'', g.sent_at, ''from'', g.sender)', '''body'', left(g.body, 200), ''at'', g.sent_at, ''from'', g.sender, ''kind'', g.media->>''kind'', ''gone'', g.gone)');
  if g = f then raise exception 'home() changed'; end if; f := g;
  g := replace(f, '''owner'', c.owner, ''at'', c.last_at,', '''owner'', c.owner, ''at'', c.last_at, ''muted'', m.muted, ''pinned'', m.pinned, ''reads'', (select jsonb_object_agg(n.person, n.read_at) from public.members n where n.chat = c.id and n.person <> u),');
  if g = f then raise exception 'home() changed'; end if; execute g;
  -- The older way to send shares the same line as send_note.
  f := pg_get_functiondef('public.send_message(uuid, uuid, text)'::regprocedure); g := replace(f, 'select m.sent_at into t', 'perform pg_advisory_xact_lock(hashtextextended(''send:'' || u, 0)); select m.sent_at into t');
  if g = f then raise exception 'send_message() changed'; end if; execute g; end $$;
