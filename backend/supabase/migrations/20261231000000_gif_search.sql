-- GIF search. gif_pass says who is asking and stops too many searches. It returns a made-up id, so KLIPY never learns who you are.
create function public.gif_pass() returns text language plpgsql security definer set search_path = '' as $$ declare u uuid := private.me(); begin
  perform private.slow_down('gif:' || u, 40, interval '1 minute'); return left(encode(extensions.digest('gifs' || u::text, 'sha256'), 'hex'), 24); end $$;
revoke all on function public.gif_pass() from public, anon; grant execute on function public.gif_pass() to authenticated;
-- Only the gifs function on the server can read the key, which sits encrypted in the vault.
create function public.klipy_key() returns text language sql stable security definer set search_path = '' as $$ select decrypted_secret from vault.decrypted_secrets where name = 'klipy_key' $$;
revoke all on function public.klipy_key() from public, anon, authenticated; grant execute on function public.klipy_key() to service_role;
