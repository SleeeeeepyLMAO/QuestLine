-- Test reports somebody sends from the Developer page. Nobody can read them through the app.
create table private.test_reports (id bigint generated always as identity primary key, person uuid references public.profiles on delete cascade, at timestamptz not null default now(), body text not null check (char_length(body) between 1 and 20000));
create index on private.test_reports (person, at);
create function public.send_report(body text) returns void language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  perform private.slow_down('test_report:' || u, 30, interval '1 hour');
  delete from private.test_reports r where r.at < now() - interval '30 days' or (r.person = u and r.id not in (select x.id from private.test_reports x where x.person = u order by x.id desc limit 19));
  insert into private.test_reports (person, body) values (u, left(send_report.body, 20000)); end $$;
revoke all on function public.send_report(text) from public, anon; grant execute on function public.send_report(text) to authenticated;
