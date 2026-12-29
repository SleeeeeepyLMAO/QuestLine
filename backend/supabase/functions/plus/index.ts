// QuestLine Plus: opens Stripe's own pay page and listens to what Stripe says afterwards.
// Nobody gets Plus because the app said so. Every change is read back from Stripe first.
// Secrets, set in Supabase: STRIPE_KEY, STRIPE_PRICE (price_...), STRIPE_HOOK (whsec_...). Without them it isn't on sale.
const env = (k: string) => Deno.env.get(k) ?? "";
const url = env("SUPABASE_URL"), anon = env("SUPABASE_ANON_KEY"), boss = env("SUPABASE_SERVICE_ROLE_KEY"), api = env("STRIPE_API") || "https://api.stripe.com", site = "https://sleeeeeepylmao.github.io/QuestLine/";
const reply = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
const stripe = async (path: string, form?: Record<string, string>) => {
  const a = await fetch(api + "/v1/" + path, { method: form ? "POST" : "GET", headers: { authorization: "Bearer " + env("STRIPE_KEY"), "stripe-version": "2024-06-20", "content-type": "application/x-www-form-urlencoded" }, body: form ? new URLSearchParams(form) : undefined, signal: AbortSignal.timeout(12000) });
  const o = await a.json(); if (!a.ok) { console.error("Stripe", a.status, o?.error?.code ?? ""); throw new Error("stripe"); } return o; };
const sql = async (name: string, args: unknown) => { const a = await fetch(url + "/rest/v1/rpc/" + name, { method: "POST", headers: { apikey: boss, authorization: "Bearer " + boss, "content-type": "application/json" }, body: JSON.stringify(args) }); if (!a.ok) { console.error(name, a.status); throw new Error("db"); } const t = await a.text(); return t ? JSON.parse(t) : null; };
const enc = new TextEncoder();
async function signed(raw: string, head: string) {
  const parts = head.split(",").map((x) => x.trim().split("=")), t = parts.find((p) => p[0] === "t")?.[1] ?? "";
  if (!env("STRIPE_HOOK") || !/^\d+$/.test(t) || Math.abs(Date.now() / 1000 - Number(t)) > 300) return false;
  const key = await crypto.subtle.importKey("raw", enc.encode(env("STRIPE_HOOK")), { name: "HMAC", hash: "SHA-256" }, false, ["verify"]);
  for (const [k, v] of parts) if (k === "v1" && /^[0-9a-f]{64}$/.test(v ?? "") && await crypto.subtle.verify("HMAC", key, Uint8Array.from(v.match(/../g)!, (h) => parseInt(h, 16)), enc.encode(t + "." + raw))) return true;
  return false; }
// Reads a subscription from Stripe and writes down until when it's paid.
async function settle(id: string) {
  const s = await stripe("subscriptions/" + encodeURIComponent(id)); const who = s.metadata?.person || await sql("plus_who", { customer: s.customer }); if (!who) return;
  const end = s.current_period_end ?? s.items?.data?.[0]?.current_period_end ?? 0; const live = s.status === "active" || s.status === "trialing"; const over = !live && s.status !== "past_due";
  // A day extra, so a payment that's a bit late doesn't switch it off.
  const until = over ? Math.min(end, s.ended_at ?? Math.floor(Date.now() / 1000)) : end + 86400;
  await sql("plus_set", { who, until: new Date(until * 1000).toISOString(), source: "stripe", ref: s.id, customer: s.customer, renews: live && !s.cancel_at_period_end }); }
let shown: { at: number; price: string } | null = null;

Deno.serve(async (r) => {
  if (r.method !== "POST") return reply({ error: "bad_request" }, 405);
  try {
    const raw = await r.text(); const head = r.headers.get("stripe-signature");
    if (head) {
      if (!await signed(raw, head)) return reply({ error: "bad_signature" }, 400);
      const e = JSON.parse(raw), o = e.data?.object ?? {};
      const sub = e.type === "checkout.session.completed" || String(e.type).startsWith("invoice.") ? o.subscription ?? o.parent?.subscription_details?.subscription : String(e.type).startsWith("customer.subscription.") ? o.id : null;
      if (sub) await settle(String(sub)); return reply({ ok: true });
    }
    const me = await fetch(url + "/auth/v1/user", { headers: { apikey: anon, authorization: r.headers.get("authorization") ?? "" } }); const who = await me.json().catch(() => null); if (!me.ok || !who?.id) return reply({ error: "signed_out" }, 401);
    const open = env("STRIPE_KEY") && env("STRIPE_PRICE") && env("STRIPE_HOOK"); const { action } = JSON.parse(raw || "{}");
    if (action === "info") {
      if (!open) return reply({ price: null });
      if (!shown || Date.now() - shown.at > 600_000) { const p = await stripe("prices/" + encodeURIComponent(env("STRIPE_PRICE"))); shown = { at: Date.now(), price: new Intl.NumberFormat("en-US", { style: "currency", currency: String(p.currency).toUpperCase() }).format(p.unit_amount / 100) }; }
      return reply({ price: shown.price });
    }
    if (!open) return reply({ error: "not_open" }, 400);
    const customer = await sql("plus_customer", { who: who.id });
    if (action === "buy") {
      if (customer) { const l = await stripe("subscriptions?status=active&limit=1&customer=" + encodeURIComponent(customer)); if (l.data?.length) { await settle(l.data[0].id); return reply({ error: "already_plus" }, 400); } }
      const s = await stripe("checkout/sessions", { mode: "subscription", "line_items[0][price]": env("STRIPE_PRICE"), "line_items[0][quantity]": "1", client_reference_id: who.id, "metadata[person]": who.id, "subscription_data[metadata][person]": who.id, success_url: site + "docs/plus.html?paid", cancel_url: site + "docs/plus.html", ...(customer ? { customer } : {}) });
      return reply({ url: s.url });
    }
    if (action === "manage") { if (!customer) return reply({ error: "not_open" }, 400); const s = await stripe("billing_portal/sessions", { customer, return_url: site + "docs/plus.html" }); return reply({ url: s.url }); }
    return reply({ error: "bad_request" }, 400);
  } catch (e) { console.error(e instanceof Error ? e.message : "error"); return reply({ error: "try_again" }, 500); }
});
