// GIF search for signed-in people. The key for KLIPY stays here, so it's never inside the app.
const url = Deno.env.get("SUPABASE_URL")!, secret = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, anon = Deno.env.get("SUPABASE_ANON_KEY")!;
const reply = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
const rpc = (name: string, key: string, bearer: string, args: unknown = {}) => fetch(url + "/rest/v1/rpc/" + name, { method: "POST", headers: { apikey: key, authorization: "Bearer " + bearer, "content-type": "application/json" }, body: JSON.stringify(args) });

let key = "";
// The same search again within an hour doesn't count against KLIPY's limit.
const kept = new Map<string, { at: number; body: unknown }>();

Deno.serve(async (r) => {
  if (r.method !== "POST") return reply({ error: "bad_request" }, 405);
  try {
    const pass = (r.headers.get("authorization") ?? "").replace(/^Bearer /i, "");
    const who = await rpc("gif_pass", anon, pass); const me = await who.json();
    if (!who.ok) return reply({ error: typeof me?.message === "string" && /^[a-z_]+$/.test(me.message) ? me.message : "signed_out" }, me?.message === "too_fast" ? 429 : 401);
    key ||= Deno.env.get("KLIPY_KEY") ?? ((await (await rpc("klipy_key", secret, secret)).json()) || ""); if (!key) return reply({ error: "no_gifs" }, 404);
    const b = await r.json().catch(() => ({})); const q = String(b.q ?? "").trim().slice(0, 60).toLowerCase(), page = Math.min(20, Math.max(1, Number(b.page) | 0 || 1));
    const id = q + "|" + page, old = kept.get(id); if (old && Date.now() - old.at < 3_600_000) return reply(old.body);
    const ask = new URLSearchParams({ per_page: "24", page: String(page), rating: "pg", customer_id: me, locale: "en_US" }); if (q) ask.set("q", q);
    const a = await fetch(`https://api.klipy.com/api/v1/${key}/gifs/${q ? "search" : "trending"}?${ask}`, { signal: AbortSignal.timeout(9000) });
    if (!a.ok) { console.error("KLIPY", a.status); return reply({ error: a.status === 429 ? "too_fast" : "try_again" }, 503); }
    const d = (await a.json())?.data; const good = (u: unknown) => typeof u === "string" && u.startsWith("https://static.klipy.com/");
    const gifs = (d?.data ?? []).filter((g: any) => g?.type === "gif" && g.file).map((g: any) => {
      const f = g.file, sizes = [f.hd, f.md, f.sm, f.xs].map((x: any) => x?.gif).filter((x: any) => good(x?.url)), full = sizes.find((x: any) => x.size < 4_000_000) ?? sizes.at(-1), small = [f.sm?.webp, f.sm?.gif, f.xs?.gif].find((x: any) => good(x?.url));
      return full && small ? { url: full.url, w: full.width, h: full.height, small: small.url, title: String(g.title ?? "").slice(0, 80) } : null;
    }).filter(Boolean);
    const body = { gifs, more: !!d?.has_next }; if (kept.size > 300) kept.clear(); kept.set(id, { at: Date.now(), body }); return reply(body);
  } catch (e) { console.error(String(e).replace(key || "-", "KEY")); return reply({ error: "try_again" }, 500); }
});
