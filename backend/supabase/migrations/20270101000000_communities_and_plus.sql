-- Communities with text and voice channels, and QuestLine Plus.
-- A channel is a chat that belongs to a community. Everyone in the community has a row in members for each channel,
-- so messages, files, reactions, search, reading and calls all follow the same rules as before.

-- ---------- Plus ----------
create table private.plus (person uuid primary key references public.profiles on delete cascade, until timestamptz not null, source text not null check (source in ('gift', 'stripe', 'meta')),
  ref text, customer text, renews boolean not null default false, updated_at timestamptz not null default now());
create index on private.plus (customer) where customer is not null;
create function private.has_plus(u uuid) returns boolean language sql stable security definer set search_path = '' as $$ select exists (select 1 from private.plus where person = u and until > now()) $$;
alter table public.profiles add about text not null default '' check (char_length(about) <= 190), add style jsonb not null default '{}' check (pg_column_size(style) < 400);

-- What Plus adds to a card only shows while it's paid for. The choices themselves are kept for later.
create or replace function private.card(u uuid) returns jsonb language sql stable security definer set search_path = '' as $$
  select jsonb_build_object('id', id, 'username', username, 'name', display_name, 'color', color, 'seen', last_seen, 'photo', photo, 'about', about)
    || case when private.has_plus(id) then jsonb_build_object('plus', true, 'style', style) else '{}' end from public.profiles where id = u $$;

create function public.set_about(about text) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  perform private.slow_down('about:' || u, 20, interval '1 hour');
  update public.profiles p set about = left(btrim(regexp_replace(coalesce(set_about.about, ''), E'\n{3,}', E'\n\n', 'g')), 190) where p.id = u; end $$;

create function public.set_style(ring text, name text, banner text) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  if not private.has_plus(u) then raise exception 'needs_plus'; end if;
  if coalesce(ring, '') !~ '^[a-z]{0,16}$' or coalesce(name, '') !~ '^[a-z]{0,16}$' or coalesce(banner, '') !~ '^[a-z]{0,16}$' then raise exception 'bad_name'; end if;
  perform private.slow_down('style:' || u, 60, interval '1 hour');
  update public.profiles p set style = jsonb_strip_nulls(jsonb_build_object('ring', nullif(set_style.ring, ''), 'name', nullif(set_style.name, ''), 'banner', nullif(set_style.banner, ''))) where p.id = u;
  perform private.tell(case when a = u then b else a end, 'changed', '{}') from public.friends where u in (a, b) and accepted; end $$;

-- Used only by the billing function, after the shop itself said that somebody paid.
create function public.plus_set(who uuid, until timestamptz, source text, ref text, customer text, renews boolean) returns void language plpgsql security definer set search_path = '' as $$ begin
  -- A gift is never shortened by a subscription that ends.
  insert into private.plus as p (person, until, source, ref, customer, renews) values (who, plus_set.until, plus_set.source, plus_set.ref, plus_set.customer, plus_set.renews)
    on conflict (person) do update set until = case when p.source = 'gift' then greatest(p.until, excluded.until) else excluded.until end, source = case when p.source = 'gift' and p.until > excluded.until then 'gift' else excluded.source end,
      ref = excluded.ref, customer = coalesce(excluded.customer, p.customer), renews = excluded.renews, updated_at = now();
  perform private.tell(who, 'changed', '{}'); end $$;
create function public.plus_who(customer text) returns uuid language sql stable security definer set search_path = '' as $$ select p.person from private.plus p where p.customer = plus_who.customer limit 1 $$;
create function public.plus_customer(who uuid) returns text language sql stable security definer set search_path = '' as $$ select p.customer from private.plus p where p.person = who $$;
revoke all on function public.plus_set(uuid, timestamptz, text, text, text, boolean), public.plus_who(text), public.plus_customer(uuid) from public, anon, authenticated;
grant execute on function public.plus_set(uuid, timestamptz, text, text, text, boolean), public.plus_who(text), public.plus_customer(uuid) to service_role;

-- ---------- communities ----------
create table public.communities (
  id uuid primary key default gen_random_uuid(), name text not null check (char_length(btrim(name)) between 1 and 40), about text not null default '' check (char_length(about) <= 200),
  color smallint not null default 0 check (color between 0 and 7), photo text check (photo ~ '^[0-9a-f-]{36}/[0-9a-f-]{36}\.jpg$'), owner uuid references public.profiles on delete set null,
  invite text not null unique, created_at timestamptz not null default now()
);
create index on public.communities (owner);
create table public.community_members (
  community uuid not null references public.communities on delete cascade, person uuid not null references public.profiles on delete cascade,
  role text not null default 'member' check (role in ('owner', 'mod', 'member')), joined_at timestamptz not null default now(), primary key (community, person)
);
create index on public.community_members (person);
create table public.community_bans (community uuid not null references public.communities on delete cascade, person uuid not null references public.profiles on delete cascade, at timestamptz not null default now(), primary key (community, person));
create index on public.community_bans (person);
alter table public.communities enable row level security; alter table public.community_members enable row level security; alter table public.community_bans enable row level security;
revoke all on public.communities, public.community_members, public.community_bans from anon, authenticated;

alter table public.chats add community uuid references public.communities on delete cascade, add kind text not null default 'text' check (kind in ('text', 'voice')),
  add place int not null default 0, add topic text not null default '' check (char_length(topic) <= 120), add mods_only boolean not null default false;
create index on public.chats (community, place) where community is not null;

-- 2 made it, 1 helps run it, 0 is in it, null isn't.
create function private.rank(c uuid, u uuid) returns int language sql stable security definer set search_path = '' as $$ select case role when 'owner' then 2 when 'mod' then 1 else 0 end from public.community_members where community = c and person = u $$;
create function private.need(c uuid, u uuid, low int) returns void language plpgsql stable security definer set search_path = '' as $$ begin if coalesce(private.rank(c, u), -1) < low then raise exception 'not_yours'; end if; end $$;
create function private.tell_community(c uuid, what text, data jsonb) returns void language sql security definer set search_path = '' as $$ select private.tell(person, what, data) from public.community_members where community = c $$;
create function private.new_code() returns text language sql volatile security definer set search_path = '' as $$ select string_agg(substr('abcdefghjkmnpqrstuvwxyz23456789', 1 + get_byte(b, i) % 31, 1), '') from (select extensions.gen_random_bytes(8) b) x, generate_series(0, 7) i $$;
create function private.room_for_one(u uuid) returns void language plpgsql stable security definer set search_path = '' as $$ begin
  if (select count(*) from public.community_members where person = u) >= (case when private.has_plus(u) then 100 else 20 end) then raise exception 'too_many_communities'; end if; end $$;

-- Whoever leaves, is removed or deletes their account: out of every channel and call. A community always has an owner, or it's gone.
create function private.left_community() returns trigger language plpgsql security definer set search_path = '' as $$ declare next uuid; begin
  if not exists (select 1 from public.communities where id = old.community) then return null; end if;
  update public.call_people p set state = 'left' from public.calls k join public.chats h on h.id = k.chat where k.id = p.call and h.community = old.community and k.ended_at is null and p.person = old.person and p.state in ('ringing', 'in');
  delete from public.members m using public.chats h where h.id = m.chat and h.community = old.community and m.person = old.person;
  if not exists (select 1 from public.community_members where community = old.community) then delete from public.communities where id = old.community; return null; end if;
  if old.role = 'owner' then
    select person into next from public.community_members where community = old.community order by role = 'mod' desc, joined_at limit 1;
    update public.community_members set role = 'owner' where community = old.community and person = next; update public.communities set owner = next where id = old.community;
  end if;
  perform private.tell_community(old.community, 'community', jsonb_build_object('community', old.community)); return null; end $$;
create trigger left_community after delete on public.community_members for each row execute function private.left_community();

create function public.make_community(name text, about text default '', color int default 0) returns uuid language plpgsql security definer set search_path = '' as $$
declare u uuid := private.me(); c uuid; begin
  if char_length(btrim(coalesce(name, ''))) not between 1 and 40 then raise exception 'bad_name'; end if;
  perform pg_advisory_xact_lock(hashtextextended('community:' || u, 0)); perform private.room_for_one(u);
  if (select count(*) from public.communities k where k.owner = u) >= (case when private.has_plus(u) then 20 else 5 end) then raise exception 'too_many_communities'; end if;
  perform private.slow_down('community:' || u, 10, interval '1 day');
  insert into public.communities (name, about, color, owner, invite) values (btrim(make_community.name), left(btrim(coalesce(make_community.about, '')), 200), greatest(0, least(7, make_community.color)), u, private.new_code()) returning id into c;
  insert into public.chats (is_group, name, community, kind, place, topic, mods_only) values
    (true, 'news', c, 'text', 0, 'Only the people who run this can post here', true), (true, 'general', c, 'text', 1, '', false), (true, 'clips', c, 'text', 2, 'Your best moments', false), (true, 'Lounge', c, 'voice', 3, '', false), (true, 'In game', c, 'voice', 4, '', false);
  insert into public.community_members values (c, u, 'owner');
  insert into public.members (chat, person) select h.id, u from public.chats h where h.community = c; return c; end $$;

create function private.community_size(c uuid) returns int language sql stable security definer set search_path = '' as $$ select case when private.has_plus(owner) then 500 else 100 end from public.communities where id = c $$;

-- What you see before you decide to join.
create function public.peek_community(code text) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := private.me(); c public.communities; begin
  perform private.slow_down('invite:' || u, 30, interval '10 minutes');
  select * into c from public.communities k where k.invite = lower(btrim(code)); if c.id is null or exists (select 1 from public.community_bans b where b.community = c.id and b.person = u) then raise exception 'no_invite'; end if;
  return jsonb_build_object('id', c.id, 'name', c.name, 'about', c.about, 'color', c.color, 'photo', c.photo, 'count', (select count(*) from public.community_members m where m.community = c.id), 'joined', private.rank(c.id, u) is not null); end $$;

create function public.join_community(code text) returns uuid language plpgsql security definer set search_path = '' as $$
declare u uuid := private.me(); c public.communities; begin
  perform private.slow_down('invite:' || u, 30, interval '10 minutes');
  select * into c from public.communities k where k.invite = lower(btrim(code)) for update; if c.id is null or exists (select 1 from public.community_bans b where b.community = c.id and b.person = u) then raise exception 'no_invite'; end if;
  if private.rank(c.id, u) is not null then return c.id; end if;
  perform private.room_for_one(u);
  if (select count(*) from public.community_members m where m.community = c.id) >= private.community_size(c.id) then raise exception 'community_full'; end if;
  insert into public.community_members (community, person) values (c.id, u);
  insert into public.members (chat, person) select h.id, u from public.chats h where h.community = c.id on conflict do nothing;
  perform private.tell_community(c.id, 'community', jsonb_build_object('community', c.id)); return c.id; end $$;

create function public.leave_community(community uuid) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  delete from public.community_members m where m.community = leave_community.community and m.person = u; end $$;
create function public.delete_community(community uuid) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); who uuid[]; begin
  perform private.need(community, u, 2); who := array(select person from public.community_members m where m.community = delete_community.community);
  delete from public.communities c where c.id = delete_community.community; perform private.tell(x, 'community', '{}') from unnest(who) x; end $$;

-- Takes someone out. With ban they can't come back with an invite.
create function public.kick(community uuid, person uuid, ban boolean default false) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); r int := private.rank(community, person); begin
  perform private.need(community, u, 1); if person = u or r is null or r >= private.rank(community, u) then raise exception 'not_yours'; end if;
  if ban then insert into public.community_bans (community, person) values (kick.community, kick.person) on conflict do nothing; end if;
  delete from public.community_members m where m.community = kick.community and m.person = kick.person; perform private.tell(person, 'community', '{}'); end $$;
create function public.unban(community uuid, person uuid) returns void language plpgsql security definer set search_path = '' as $$ begin perform private.need(community, private.me(), 1); delete from public.community_bans b where b.community = unban.community and b.person = unban.person; end $$;
create function public.set_role(community uuid, person uuid, role text) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  perform private.need(community, u, 2); if set_role.role not in ('mod', 'member') or person = u then raise exception 'not_yours'; end if;
  update public.community_members m set role = set_role.role where m.community = set_role.community and m.person = set_role.person; if not found then raise exception 'not_yours'; end if;
  perform private.tell_community(community, 'community', jsonb_build_object('community', community)); end $$;

create function public.edit_community(community uuid, name text, about text, color int, photo text) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); old text; begin
  perform private.need(community, u, 1); if char_length(btrim(coalesce(name, ''))) not between 1 and 40 then raise exception 'bad_name'; end if;
  perform private.slow_down('edit_community:' || u, 40, interval '1 hour'); select c.photo into old from public.communities c where c.id = edit_community.community;
  if photo is not null and photo is distinct from old and photo !~ ('^' || u || '/[0-9a-f-]{36}\.jpg$') then raise exception 'not_yours'; end if;
  update public.communities c set name = btrim(edit_community.name), about = left(btrim(coalesce(edit_community.about, '')), 200), color = greatest(0, least(7, edit_community.color)), photo = edit_community.photo where c.id = edit_community.community;
  perform private.tell_community(community, 'community', jsonb_build_object('community', community)); end $$;
-- The old invite stops working.
create function public.new_invite(community uuid) returns text language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); k text := private.new_code(); begin
  perform private.need(community, u, 1); perform private.slow_down('new_invite:' || u, 20, interval '1 hour'); update public.communities c set invite = k where c.id = new_invite.community;
  perform private.tell_community(community, 'community', jsonb_build_object('community', community)); return k; end $$;

create function public.add_channel(community uuid, name text, kind text default 'text', topic text default '', mods_only boolean default false) returns uuid language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); h uuid; begin
  perform private.need(community, u, 1); if char_length(btrim(coalesce(name, ''))) not between 1 and 30 or add_channel.kind not in ('text', 'voice') then raise exception 'bad_name'; end if;
  perform 1 from public.communities c where c.id = add_channel.community for update; if (select count(*) from public.chats x where x.community = add_channel.community) >= 30 then raise exception 'too_many_channels'; end if;
  insert into public.chats (is_group, name, community, kind, place, topic, mods_only) values (true, btrim(add_channel.name), add_channel.community, add_channel.kind, (select coalesce(max(x.place), 0) + 1 from public.chats x where x.community = add_channel.community), left(btrim(coalesce(add_channel.topic, '')), 120), add_channel.mods_only) returning id into h;
  insert into public.members (chat, person) select h, m.person from public.community_members m where m.community = add_channel.community;
  perform private.tell_community(community, 'community', jsonb_build_object('community', community)); return h; end $$;
create function public.edit_channel(chat uuid, name text, topic text, mods_only boolean) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); c uuid; begin
  select h.community into c from public.chats h where h.id = edit_channel.chat; perform private.need(c, u, 1); if char_length(btrim(coalesce(name, ''))) not between 1 and 30 then raise exception 'bad_name'; end if;
  update public.chats h set name = btrim(edit_channel.name), topic = left(btrim(coalesce(edit_channel.topic, '')), 120), mods_only = edit_channel.mods_only where h.id = edit_channel.chat;
  perform private.tell_community(c, 'community', jsonb_build_object('community', c)); end $$;
create function public.remove_channel(chat uuid) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); c uuid; begin
  select h.community into c from public.chats h where h.id = remove_channel.chat; perform private.need(c, u, 1); perform 1 from public.communities x where x.id = c for update;
  if (select count(*) from public.chats h where h.community = c) < 2 then raise exception 'last_channel'; end if;
  delete from public.chats h where h.id = remove_channel.chat; perform private.tell_community(c, 'community', jsonb_build_object('community', c)); end $$;
create function public.order_channels(community uuid, ids uuid[]) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  perform private.need(community, u, 1); update public.chats h set place = x.n from unnest(ids) with ordinality x(id, n) where h.id = x.id and h.community = order_channels.community;
  perform private.tell_community(community, 'community', jsonb_build_object('community', community)); end $$;

create function public.community_people(community uuid) returns jsonb language plpgsql stable security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  perform private.need(community, u, 0);
  return (select coalesce(jsonb_agg(private.card(m.person) || jsonb_build_object('role', m.role) order by m.role = 'owner' desc, m.role = 'mod' desc, p.last_seen desc), '[]') from public.community_members m join public.profiles p on p.id = m.person where m.community = community_people.community); end $$;
create function public.community_banned(community uuid) returns jsonb language plpgsql stable security definer set search_path = '' as $$ begin
  perform private.need(community, private.me(), 1); return (select coalesce(jsonb_agg(private.card(b.person) order by b.at desc), '[]') from public.community_bans b where b.community = community_banned.community); end $$;

-- People who run a community can take down what others wrote there.
create function public.take_down(id uuid) returns jsonb language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); g public.messages; c uuid; begin
  select h.community into c from public.messages m join public.chats h on h.id = m.chat where m.id = take_down.id; perform private.need(c, u, 1);
  update public.messages m set body = '', media = null, gone = true where m.id = take_down.id and not m.gone and (m.sender is null or m.sender = u or coalesce(private.rank(c, m.sender), 0) < private.rank(c, u)) returning * into g; if g.id is null then raise exception 'not_yours'; end if;
  delete from public.reactions r where r.message = g.id; perform private.tell_chat(g.chat, u, 'note', private.note(g)); return private.note(g); end $$;

-- ---------- who is in a voice channel ----------
create function private.voice(h uuid) returns jsonb language sql stable security definer set search_path = '' as $$
  select jsonb_build_object('chat', h, 'call', (select k.id from public.calls k where k.chat = h and k.ended_at is null), 'people', (select coalesce(jsonb_agg(private.card(p.person) order by p.beat_at), '[]') from public.call_people p join public.calls k on k.id = p.call
    where k.chat = h and k.ended_at is null and p.state = 'in' and p.beat_at > now() - interval '60 seconds')) $$;
create function private.voice_changed() returns trigger language plpgsql security definer set search_path = '' as $$ declare h public.chats; begin
  if tg_op = 'UPDATE' and new.state is not distinct from old.state then return null; end if;
  select c.* into h from public.chats c join public.calls k on k.chat = c.id where k.id = new.call; if h.community is null then return null; end if;
  perform private.tell_community(h.community, 'voice', private.voice(h.id) || jsonb_build_object('community', h.community)); return null; end $$;
create trigger voice_changed after insert or update of state on public.call_people for each row execute function private.voice_changed();

-- ---------- the older functions learn about channels ----------
do $$
declare f text; g text;
begin
  -- Private helper: every replacement has to hit, or the whole migration stops.
  f := pg_get_functiondef('public.home()'::regprocedure);
  g := replace(f, 'from public.members m join public.chats c on c.id = m.chat where m.person = u) y)', 'from public.members m join public.chats c on c.id = m.chat where m.person = u and c.community is null) y)'); if g = f then raise exception 'home 1'; end if; f := g;
  g := replace(f, 'where k.ended_at is null and k.started_at > now() - interval ''12 hours''', 'where k.ended_at is null and k.started_at > now() - interval ''12 hours'' and not exists (select 1 from public.chats z where z.id = k.chat and z.community is not null)'); if g = f then raise exception 'home 2'; end if; f := g;
  g := replace(f, 'where q.person = u and k.ended_at is not null order by', 'where q.person = u and k.ended_at is not null and not exists (select 1 from public.chats z where z.id = k.chat and z.community is not null) order by'); if g = f then raise exception 'home 3'; end if; f := g;
  g := replace(f, '''name_free_at'', p.name_changed_at', '''plus_until'', (select x.until from private.plus x where x.person = u and x.until > now()), ''plus_renews'', (select x.renews from private.plus x where x.person = u), ''kept_style'', p.style, ''name_free_at'', p.name_changed_at'); if g = f then raise exception 'home 4'; end if; f := g;
  g := replace(f, '''chats'', (select', '''communities'', (select coalesce(jsonb_agg(jsonb_build_object(''id'', c.id, ''name'', c.name, ''about'', c.about, ''color'', c.color, ''photo'', c.photo, ''owner'', c.owner, ''invite'', c.invite, ''role'', w.role, ''size'', private.community_size(c.id),
        ''count'', (select count(*) from public.community_members n where n.community = c.id), ''online'', (select count(*) from public.community_members n join public.profiles q on q.id = n.person where n.community = c.id and q.last_seen > now() - interval ''150 seconds''),
        ''channels'', (select coalesce(jsonb_agg(jsonb_build_object(''id'', h.id, ''name'', h.name, ''kind'', h.kind, ''topic'', h.topic, ''mods'', h.mods_only, ''muted'', m.muted, ''at'', h.last_at,
            ''last'', (select g.id from public.messages g where g.chat = h.id order by g.sent_at desc limit 1),
            ''unread'', case when h.kind = ''text'' then (select count(*) from (select 1 from public.messages g where g.chat = h.id and g.sent_at > m.read_at and g.sender is distinct from u and not exists (select 1 from public.blocks b where b.who = u and b.whom = g.sender) limit 100) z) else 0 end,
            ''voice'', case when h.kind = ''voice'' then private.voice(h.id) end) order by h.place, h.created_at), ''[]'') from public.chats h join public.members m on m.chat = h.id and m.person = u where h.community = c.id)) order by w.joined_at), ''[]'')
      from public.community_members w join public.communities c on c.id = w.community where w.person = u),
    ''chats'', (select'); if g = f then raise exception 'home 5'; end if; execute g;

  f := pg_get_functiondef('public.start_call(uuid)'::regprocedure);
  g := replace(f, 'if not c.is_group then', 'if c.community is not null and c.kind <> ''voice'' then raise exception ''not_yours''; end if; if not c.is_group then'); if g = f then raise exception 'start 1'; end if; f := g;
  g := replace(f, 'where m.chat = c.id and (m.person = u or not private.blocked(m.person, u))', 'where m.chat = c.id and (m.person = u or c.community is null and not private.blocked(m.person, u))'); if g = f then raise exception 'start 2'; end if; execute g;
  f := pg_get_functiondef('private.tidy_call(uuid)'::regprocedure);
  g := replace(f, '(here = 1 and ringing = 0)', '(here = 1 and ringing = 0 and not exists (select 1 from public.chats h where h.id = k.chat and h.community is not null))'); if g = f then raise exception 'tidy'; end if; execute g;
  f := pg_get_functiondef('private.call_card(uuid)'::regprocedure);
  g := replace(f, '''is_group'', h.is_group,', '''is_group'', h.is_group, ''community'', h.community,'); if g = f then raise exception 'card'; end if; execute g;
  f := pg_get_functiondef('public.add_people(uuid, uuid[])'::regprocedure); g := replace(f, 'if not coalesce(c.is_group, false)', 'if c.community is not null or not coalesce(c.is_group, false)'); if g = f then raise exception 'add'; end if; execute g;
  f := pg_get_functiondef('public.remove_person(uuid, uuid)'::regprocedure); g := replace(f, 'if not coalesce(c.is_group, false)', 'if c.community is not null or not coalesce(c.is_group, false)'); if g = f then raise exception 'remove'; end if; execute g;
  f := pg_get_functiondef('public.rename_group(uuid, text)'::regprocedure); g := replace(f, 'and c.is_group and', 'and c.is_group and c.community is null and'); if g = f then raise exception 'rename'; end if; execute g;
  f := pg_get_functiondef('public.send_message(uuid, uuid, text)'::regprocedure); g := replace(f, 'if c.id is null or not', 'if c.id is null or c.community is not null or not'); if g = f then raise exception 'send old'; end if; execute g;
  f := pg_get_functiondef('public.send_note(uuid, uuid, text, jsonb, uuid)'::regprocedure);
  g := replace(f, 'if send_note.media is not null then', 'if c.kind = ''voice'' or (c.mods_only and coalesce(private.rank(c.community, u), 0) < 1) then raise exception ''mods_only''; end if;
  if char_length(t) > (case when private.has_plus(u) then 4000 else 2000 end) then raise exception ''too_long''; end if;
  if send_note.media is not null then'); if g = f then raise exception 'send'; end if; execute g;
  f := pg_get_functiondef('public.edit_note(uuid, text)'::regprocedure); g := replace(f, 'char_length(t) > 2000', 'char_length(t) > (case when private.has_plus(u) then 4000 else 2000 end)'); if g = f then raise exception 'edit'; end if; execute g;
  f := pg_get_functiondef('public.react(uuid, text)'::regprocedure);
  g := replace(f, 'then raise exception ''bad_emoji''', 'and not (private.has_plus(u) and char_length(react.emoji) <= 12 and react.emoji !~ ''[ -~[:space:][:alpha:]]'') then raise exception ''bad_emoji'''); if g = f then raise exception 'react'; end if; execute g;
  f := pg_get_functiondef('public.mark_read(uuid)'::regprocedure);
  g := replace(f, 'if news then', 'if news and not exists (select 1 from public.chats h where h.id = mark_read.chat and h.community is not null) then'); if g = f then raise exception 'read'; end if; execute g;
  f := pg_get_functiondef('public.find_notes(text)'::regprocedure);
  g := replace(f, 'where not m.gone and', 'where not exists (select 1 from public.chats h where h.id = m.chat and h.community is not null) and not m.gone and'); if g = f then raise exception 'find'; end if; execute g;
  f := pg_get_functiondef('private.may_add(text, uuid)'::regprocedure);
  g := replace(f, 'count(*) < 400 and coalesce(sum((o.metadata->>''size'')::bigint), 0) < 125829120', 'count(*) < (case when private.has_plus(u) then 1200 else 400 end) and coalesce(sum((o.metadata->>''size'')::bigint), 0) < (case when private.has_plus(u) then 377487360 else 125829120 end)'); if g = f then raise exception 'may_add'; end if; execute g;
  f := pg_get_functiondef('public.old_files()'::regprocedure);
  g := replace(replace(f, 's > 94371840', 's > (case when private.has_plus(auth.uid()) then 314572800 else 94371840 end)'), 'n > 300', 'n > (case when private.has_plus(auth.uid()) then 1000 else 300 end)'); if g = f then raise exception 'old_files'; end if; execute g;
end $$;
alter table public.messages drop constraint messages_body_check, add constraint messages_body_check check (char_length(body) <= 4000 and (gone or media is not null or char_length(body) >= 1));

-- Community pictures live next to profile pictures.
alter policy "add your picture" on storage.objects with check (bucket_id = 'faces' and name ~ ('^' || (select auth.uid())::text || '/[0-9a-f-]{36}\.jpg$') and private.my_faces() < 25);

revoke all on function private.has_plus(uuid), private.rank(uuid, uuid), private.need(uuid, uuid, int), private.tell_community(uuid, text, jsonb), private.new_code(), private.room_for_one(uuid), private.left_community(), private.community_size(uuid), private.voice(uuid), private.voice_changed() from public, anon, authenticated;
do $$ declare r record; begin
  for r in select p.oid::regprocedure s from pg_proc p join pg_namespace n on n.oid = p.pronamespace where n.nspname = 'public' and p.proname in ('set_about', 'set_style', 'make_community', 'peek_community', 'join_community', 'leave_community', 'delete_community', 'kick', 'unban', 'set_role', 'edit_community', 'new_invite',
    'add_channel', 'edit_channel', 'remove_channel', 'order_channels', 'community_people', 'community_banned', 'take_down') loop
    execute format('revoke all on function %s from public, anon', r.s); execute format('grant execute on function %s to authenticated', r.s); end loop; end $$;
