// Short-lived passwords for Cloudflare's relay, for signed-in people. It carries a call when a strict Wi-Fi blocks the direct way.
// The two secrets are set in Supabase. Without them the list is empty and calls go straight between headsets, as always.
const url = Deno.env.get("SUPABASE_URL")!, anon = Deno.env.get("SUPABASE_ANON_KEY")!;
const reply = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
const given = new Map<string, { at: number; body: unknown }>();

Deno.serve(async (r) => {
  if (r.method !== "POST") return reply({ error: "bad_request" }, 405);
  try {
    const me = await fetch(url + "/auth/v1/user", { headers: { apikey: anon, authorization: r.headers.get("authorization") ?? "" } }); const who = await me.json().catch(() => null);
    if (!me.ok || !who?.id) return reply({ error: "signed_out" }, 401);
    const id = Deno.env.get("TURN_KEY_ID"), token = Deno.env.get("TURN_KEY_TOKEN"); if (!id || !token) return reply([]);
    const old = given.get(who.id); if (old && Date.now() - old.at < 3_600_000) return reply(old.body);
    const a = await fetch(`https://rtc.live.cloudflare.com/v1/turn/keys/${id}/credentials/generate-ice-servers`, { method: "POST", headers: { authorization: "Bearer " + token, "content-type": "application/json" }, body: JSON.stringify({ ttl: 172800 }), signal: AbortSignal.timeout(8000) });
    if (!a.ok) { console.error("Cloudflare", a.status); return reply({ error: "try_again" }, 503); }
    const list = ((await a.json()).iceServers ?? []).filter((s: any) => s.username && s.credential).map((s: any) => ({ urls: [s.urls].flat(), username: s.username, password: s.credential }));
    if (given.size > 500) given.clear(); given.set(who.id, { at: Date.now(), body: list }); return reply(list);
  } catch (e) { console.error(e instanceof Error ? e.name : "error"); return reply({ error: "try_again" }, 500); }
});
