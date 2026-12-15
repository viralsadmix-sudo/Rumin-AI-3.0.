import { createClient } from "npm:@supabase/supabase-js@2.49.8";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Content-Type": "application/json",
};
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: cors });
const db = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, { auth: { persistSession: false, autoRefreshToken: false } });
const contextSecret = Deno.env.get("ROUTER_CONTEXT_SECRET")!;

function decodeB64url(value: string) {
  const base = value.replace(/-/g, "+").replace(/_/g, "/");
  const padded = base + "=".repeat((4 - base.length % 4) % 4);
  return atob(padded);
}
async function verifyContext(token: string) {
  const [body, signature, extra] = token.split(".");
  if (!body || !signature || extra || !contextSecret || contextSecret.length < 32) throw new Error("Invalid portal context");
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(contextSecret), { name: "HMAC", hash: "SHA-256" }, false, ["verify"]);
  const sig = Uint8Array.from(decodeB64url(signature), c => c.charCodeAt(0));
  const valid = await crypto.subtle.verify("HMAC", key, sig, new TextEncoder().encode(body));
  if (!valid) throw new Error("Portal context signature is invalid");
  const payload = JSON.parse(decodeB64url(body));
  if (!payload.exp || payload.exp < Math.floor(Date.now() / 1000)) throw new Error("Portal context expired; reconnect to Wi-Fi");
  if (!payload.router_id || !/^([0-9a-f]{2}:){5}[0-9a-f]{2}$/i.test(payload.client_mac || "")) throw new Error("Portal context is incomplete");
  return payload as { router_id: string; client_mac: string; client_ip: string; exp: number };
}
async function loadSite(routerId: string) {
  const { data: router, error: routerError } = await db.from("business_routers").select("id,business_id,brand,model,ssid_name,status").eq("id", routerId).eq("status", "connected").maybeSingle();
  if (routerError || !router) throw new Error("এই Wi-Fi Gateway এখন সংযুক্ত নয়");
  const { data: business } = await db.from("businesses").select("id,name,status").eq("id", router.business_id).eq("status", "approved").maybeSingle();
  if (!business) throw new Error("এই Wi-Fi ব্যবসা বর্তমানে সক্রিয় নয়");
  const { data: license } = await db.from("business_licenses").select("id").eq("business_id", business.id).eq("status", "active").lte("starts_at", new Date().toISOString()).gt("expires_at", new Date().toISOString()).limit(1).maybeSingle();
  if (!license) throw new Error("এই Wi-Fi ব্যবসার লাইসেন্স সক্রিয় নেই");
  const { data: settings } = await db.from("business_portal_settings").select("portal_title,welcome_text,language_code,logo_url,banner_url,background_color,accent_color,button_color,contact_phone,terms_text,ssid_name").eq("business_id", business.id).eq("published", true).maybeSingle();
  if (!settings) throw new Error("এই Wi-Fi Customer Portal এখনো প্রকাশ করা হয়নি");
  const [{ data: packages }, { data: pricing }, { data: methods }] = await Promise.all([
    db.from("wifi_packages").select("id,name,duration_days,price_paisa,speed_label,data_allowance").eq("business_id", business.id).eq("is_active", true).order("price_paisa"),
    db.from("duration_pricing").select("daily_price_paisa,max_days").eq("business_id", business.id).eq("is_active", true).maybeSingle(),
    db.from("business_payment_methods").select("id,method_code,display_name,account_label,account_number,customer_instructions").eq("business_id", business.id).eq("enabled", true).order("sort_order"),
  ]);
  return { router, business, settings, packages: packages || [], pricing, payment_methods: methods || [] };
}
Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  try {
    if (req.method === "GET") {
      const context = await verifyContext(new URL(req.url).searchParams.get("ctx") || "");
      const site = await loadSite(context.router_id);
      return json({ ok: true, context: { client_mac: context.client_mac }, ...site });
    }
    if (req.method !== "POST") return json({ error: "GET or POST required" }, 405);
    const body = await req.json();
    const context = await verifyContext(String(body.ctx || ""));
    const site = await loadSite(context.router_id);
    const phone = String(body.customer_phone || "").replace(/[^0-9+]/g, "").slice(0, 24);
    const transaction = String(body.transaction_reference || "").trim().slice(0, 120);
    const days = Number(body.requested_days);
    const methodId = String(body.payment_method_id || "");
    const packageId = String(body.package_id || "");
    if (phone.length < 8 || !transaction || !Number.isInteger(days) || days < 1) return json({ error: "মোবাইল নম্বর, Transaction ID এবং সঠিক মেয়াদ দিন" }, 400);
    const method = site.payment_methods.find((m: any) => m.id === methodId);
    if (!method) return json({ error: "পেমেন্ট পদ্ধতি পাওয়া যায়নি" }, 400);
    const selectedPackage = packageId ? site.packages.find((p: any) => p.id === packageId) : null;
    if (packageId && !selectedPackage) return json({ error: "প্যাকেজটি পাওয়া যায়নি" }, 400);
    if (!selectedPackage && (!site.pricing || days > Number(site.pricing.max_days))) return json({ error: "এই মেয়াদ Owner-এর অনুমোদিত সীমার বাইরে" }, 400);
    const billedDays = selectedPackage ? Number(selectedPackage.duration_days) : days;
    const amount = selectedPackage ? Number(selectedPackage.price_paisa) : days * Number(site.pricing.daily_price_paisa);
    if (!Number.isSafeInteger(amount) || amount < 1) return json({ error: "প্যাকেজ মূল্য সঠিক নয়" }, 400);
    const phoneHashBytes = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(phone));
    const phoneHash = [...new Uint8Array(phoneHashBytes)].map(x => x.toString(16).padStart(2, "0")).join("");
    const since = new Date(Date.now() - 10 * 60 * 1000).toISOString();
    const { count } = await db.from("portal_request_rate_limits").select("id", { count: "exact", head: true }).eq("router_id", context.router_id).eq("phone_hash", phoneHash).gte("created_at", since);
    if ((count || 0) >= 5) return json({ error: "অনেকগুলো অনুরোধ পাঠানো হয়েছে। ১০ মিনিট পরে আবার চেষ্টা করুন।" }, 429);
    await db.from("portal_request_rate_limits").insert({ router_id: context.router_id, phone_hash: phoneHash });
    const requestCode = "RUM-" + crypto.randomUUID().replace(/-/g, "").slice(0, 12).toUpperCase();
    const { data: request, error: requestError } = await db.from("customer_requests").insert({
      business_id: site.business.id, customer_user_id: null, customer_name: null, customer_phone: phone,
      requested_days: billedDays, quoted_price_paisa: amount, status: "pending", router_id: context.router_id,
      client_mac: context.client_mac, client_ip: context.client_ip || null, payment_method_id: method.id, request_code: requestCode,
    }).select("id,request_code,status,quoted_price_paisa").single();
    if (requestError) throw requestError;
    const { error: paymentError } = await db.from("payment_records").insert({
      request_id: request.id, amount_paisa: amount, method: method.display_name,
      payment_method_id: method.id, transaction_reference: transaction, status: "pending",
    });
    if (paymentError) {
      await db.from("customer_requests").delete().eq("id", request.id);
      throw paymentError;
    }
    return json({ ok: true, request_code: request.request_code, status: request.status, amount_paisa: request.quoted_price_paisa, message: "অনুরোধ Business Owner-এর কাছে পাঠানো হয়েছে। অনুমোদনের আগে ইন্টারনেট চালু হবে না।" }, 201);
  } catch (error) {
    return json({ error: error instanceof Error ? error.message : "Customer portal request failed" }, 400);
  }
});
