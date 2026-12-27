-- Profile pictures, and what your friends are playing.
alter table public.profiles add photo text check (photo ~ '^[0-9a-f-]{36}/[0-9a-f-]{36}\.jpg$'),
  add game_name text check (char_length(game_name) between 1 and 60), add game_pkg text check (game_pkg ~ '^[A-Za-z0-9_.]{3,200}$'), add game_at timestamptz;

create or replace function private.card(u uuid) returns jsonb language sql stable security definer set search_path = '' as $$
  select jsonb_build_object('id', id, 'username', username, 'name', display_name, 'color', color, 'seen', last_seen, 'photo', photo) from public.profiles where id = u $$;
-- Only friends get this one. A game stops showing when the headset stops checking in.
create function private.friend_card(u uuid) returns jsonb language sql stable security definer set search_path = '' as $$
  select private.card(u) || jsonb_build_object('game', case when p.game_pkg is not null and p.last_seen > now() - interval '3 minutes' then jsonb_build_object('name', p.game_name, 'pkg', p.game_pkg, 'at', p.game_at) end) from public.profiles p where p.id = u $$;
revoke all on function private.friend_card(uuid) from public, anon, authenticated;

create function public.set_photo(path text) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  if path is not null and path !~ ('^' || u || '/[0-9a-f-]{36}\.jpg$') then raise exception 'not_yours'; end if;
  perform private.slow_down('photo:' || u, 20, interval '1 hour');
  update public.profiles set photo = path where id = u;
  perform private.tell(x.p, 'changed', '{}') from (select distinct person p from public.members where chat in (select chat from public.members where person = u) union select case when a = u then b else a end from public.friends where u in (a, b)) x; end $$;

-- Null for both means you stopped playing, or don't want to show it.
create function public.playing(pkg text, name text) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); old text; begin
  if pkg is not null and (pkg !~ '^[A-Za-z0-9_.]{3,200}$' or char_length(btrim(coalesce(name, ''))) not between 1 and 60) then raise exception 'bad_name'; end if;
  select game_pkg into old from public.profiles where id = u;
  if old is not distinct from pkg then update public.profiles set last_seen = now() where id = u; return; end if;
  perform private.slow_down('game:' || u, 90, interval '1 hour');
  update public.profiles set game_pkg = pkg, game_name = case when pkg is null then null else btrim(playing.name) end, game_at = case when pkg is null then null else now() end, last_seen = now() where id = u;
  perform private.tell(case when a = u then b else a end, 'playing', private.friend_card(u)) from public.friends where u in (a, b) and accepted; end $$;

revoke all on function public.set_photo(text), public.playing(text, text) from public, anon;
grant execute on function public.set_photo(text), public.playing(text, text) to authenticated;

do $$ declare f text := pg_get_functiondef('public.home()'::regprocedure); begin
  f := replace(f, '''friends'', (select coalesce(jsonb_agg(private.card(case', '''friends'', (select coalesce(jsonb_agg(private.friend_card(case');
  if f not like '%friend_card%' then raise exception 'home() changed'; end if; execute f; end $$;

-- ---------- picture files ----------
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types) values ('faces', 'faces', true, 400000, array['image/jpeg']) on conflict (id) do nothing;
create function private.my_faces() returns int language sql stable security definer set search_path = '' as $$ select count(*)::int from storage.objects where bucket_id = 'faces' and name like auth.uid()::text || '/%' $$;
revoke all on function private.my_faces() from public, anon; grant execute on function private.my_faces() to authenticated;
create policy "add your picture" on storage.objects for insert to authenticated with check (bucket_id = 'faces' and name ~ ('^' || (select auth.uid())::text || '/[0-9a-f-]{36}\.jpg$') and private.my_faces() < 5);
create policy "see your picture files" on storage.objects for select to authenticated using (bucket_id = 'faces' and (storage.foldername(name))[1] = (select auth.uid())::text);
create policy "remove your picture" on storage.objects for delete to authenticated using (bucket_id = 'faces' and (storage.foldername(name))[1] = (select auth.uid())::text);
