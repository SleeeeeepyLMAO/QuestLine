// Sign up, sign in and recovery with a username, for people who don't want to use an email.
const url = Deno.env.get("SUPABASE_URL")!, secret = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, anon = Deno.env.get("SUPABASE_ANON_KEY")!;

type Answer = { ok: boolean; data: any };
async function ask(path: string, body: unknown, key = secret, bearer = key, method = "POST"): Promise<Answer> {
  const r = await fetch(url + path, { method, headers: { apikey: key, authorization: "Bearer " + bearer, "content-type": "application/json" }, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await r.text(); return { ok: r.ok, data: text ? JSON.parse(text) : null };
}
const rpc = (name: string, args: unknown) => ask("/rest/v1/rpc/" + name, args);
const reply = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
const no = (error: string, status = 400) => reply({ error }, status);
const newCode = () => { const a = "ABCDEFGHJKMNPQRSTUVWXYZ23456789", b = crypto.getRandomValues(new Uint8Array(16)); return [...b].map((x, i) => (i && i % 4 === 0 ? "-" : "") + a[x % a.length]).join(""); };
const plain = (s: string) => s.toUpperCase().replace(/[^A-Z0-9]/g, "");
const allowed = async (key: string, most: number, minutes: number) => (await rpc("account_tries", { key, most, minutes })).data === true;

async function stopPaying(person: string) {
  const key = Deno.env.get("STRIPE_KEY"), api = (Deno.env.get("STRIPE_API") || "https://api.stripe.com") + "/v1/subscriptions"; if (!key) return true;
  const c = await rpc("plus_customer", { who: person }); if (!c.ok) return false; if (!c.data) return true;
  const headers = { authorization: "Bearer " + key, "stripe-version": "2024-06-20" };
  try {
    const l = await fetch(api + "?limit=20&customer=" + encodeURIComponent(c.data), { headers }); if (!l.ok) return false;
    for (const s of (await l.json()).data ?? []) if (!(await fetch(api + "/" + s.id, { method: "DELETE", headers })).ok) return false;
    return true;
  } catch { return false; }
}

async function signIn(email: string, password: string) {
  const r = await ask("/auth/v1/token?grant_type=password", { email, password }, anon);
  return r.ok ? { access_token: r.data.access_token, refresh_token: r.data.refresh_token, expires_in: r.data.expires_in } : null;
}

Deno.serve(async (r) => {
  if (r.method !== "POST") return no("bad_request", 405);
  try {
    const b = await r.json(); const name = String(b.username ?? "").trim().toLowerCase(), password = String(b.password ?? "");
    const ip = r.headers.get("x-forwarded-for")?.split(",")[0].trim() ?? "unknown";

    if (b.action === "signup") {
      if (!/^[a-z0-9_.]{3,20}$/.test(name)) return no("bad_username");
      if (password.length < 8 || password.length > 72) return no("bad_password");
      if ((await rpc("account_find", { name })).data?.length) return no("username_taken");
      if (!await allowed("signup:" + ip, 8, 60)) return no("too_fast", 429);
      // Supabase wants an email. This one is random and never used, so changing your username can't break signing in.
      const email = crypto.randomUUID() + "@users.questline.invalid";
      const made = await ask("/auth/v1/admin/users", { email, password, email_confirm: true });
      if (!made.ok) return no(/password/i.test(JSON.stringify(made.data)) ? "weak_password" : "try_again");
      const session = await signIn(email, password); if (!session) return no("try_again");
      const profile = await ask("/rest/v1/rpc/make_profile", { username: name, name: String(b.name ?? "").trim() || name, color: Number(b.color) || 0 }, anon, session.access_token);
      if (!profile.ok) { await ask("/auth/v1/admin/users/" + made.data.id, undefined, secret, secret, "DELETE"); return no(profile.data?.message ?? "try_again"); }
      const code = newCode(); await rpc("account_set_code", { person: made.data.id, code: plain(code) });
      return reply({ ...session, recovery: code });
    }

    if (b.action === "signin" || b.action === "recover") {
      if (!await allowed("try:" + name, 10, 15) || !await allowed("ip:" + ip, 60, 15)) return no("too_fast", 429);
      const who = (await rpc("account_find", { name })).data?.[0];
      if (b.action === "signin") { const s = who && await signIn(who.email, password); return s ? reply(s) : no("wrong", 401); }
      if (password.length < 8 || password.length > 72) return no("bad_password");
      if (!who || (await rpc("account_check_code", { person: who.id, code: plain(String(b.code ?? "")) })).data !== true) return no("wrong_code", 401);
      if (!(await ask("/auth/v1/admin/users/" + who.id, { password }, secret, secret, "PUT")).ok) return no("weak_password");
      const code = newCode(); await rpc("account_set_code", { person: who.id, code: plain(code) });
      const s = await signIn(who.email, password); return s ? reply({ ...s, recovery: code }) : no("try_again");
    }

    // These two need you to be signed in.
    const me = await ask("/auth/v1/user", undefined, anon, (r.headers.get("authorization") ?? "").replace(/^Bearer /i, ""), "GET");
    if (!me.ok || !me.data?.id) return no("signed_out", 401);
    if (b.action === "new_code") { const code = newCode(); await rpc("account_set_code", { person: me.data.id, code: plain(code) }); return reply({ recovery: code }); }
    if (b.action === "delete") {
      // Someone who pays for Plus must not keep paying for an account that's gone, so that ends first.
      if (!await stopPaying(me.data.id)) return no("still_paying");
      // Picture files don't go away with the account by themselves.
      const files = await ask("/storage/v1/object/list/faces", { prefix: me.data.id, limit: 100 });
      if (files.ok && files.data?.length) await ask("/storage/v1/object/faces", { prefixes: files.data.map((f: any) => me.data.id + "/" + f.name) }, secret, secret, "DELETE");
      for (let i = 0; i < 5; i++) {
        const sent = await rpc("account_files", { person: me.data.id }); if (!sent.ok || !sent.data?.length) break;
        if (!(await ask("/storage/v1/object/media", { prefixes: sent.data }, secret, secret, "DELETE")).ok) break;
      }
      const gone = await ask("/auth/v1/admin/users/" + me.data.id, undefined, secret, secret, "DELETE"); return gone.ok ? reply({ ok: true }) : no("try_again");
    }
    return no("bad_request");
  } catch (e) { console.error(e); return no("try_again", 500); }
});
