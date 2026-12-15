import { createClient } from "npm:@supabase/supabase-js@2.49.8";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Content-Type": "application/json",
};
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: cors });
const db = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, { auth: { persistSession: false, autoRefreshToken: false } });

async function verifyContext(token: string) {
  const { data, error } = await db.rpc("router_verify_context", { p_token: token });
  if (error || !data) throw new Error(error?.message || "Invalid portal context");
  return data as { router_id: string; client_mac: string; client_ip: string; exp: number; nonce?: string };
}
async function loadSite(routerId: string) {
  const { data: router, error: routerError } = await db.from("business_routers").select("id,business_id,brand,model,ssid_name,status").eq("id", routerId).eq("status", "connected").gt("last_seen_at", new Date(Date.now() - 3 * 60 * 1000).toISOString()).maybeSingle();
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
    const amount = selectedPackage ? Number(selectedPackage.price_paisa) : days * Number(site.pricing?.daily_price_paisa ?? 0);
    if (!Number.isSafeInteger(amount) || amount < 1) return json({ error: "প্যাকেজ মূল্য সঠিক নয়" }, 400);
    if (!context.nonce || !/^[0-9a-f-]{36}$/i.test(String(context.nonce))) return json({ error: "QR/Portal context invalid. Wi-Fi থেকে নতুন করে সংযুক্ত হন।" }, 403);
    const { data: consumedContext, error: consumeError } = await db.rpc("router_consume_portal_context", {
      p_nonce: context.nonce, p_router_id: context.router_id, p_client_mac: context.client_mac,
    });
    if (consumeError || !consumedContext) return json({ error: "এই QR/Portal link মেয়াদোত্তীর্ণ অথবা ইতিমধ্যে ব্যবহার হয়েছে। নিজের Wi-Fi সংযোগ থেকে নতুন Portal link নিন।" }, 409);

    const phoneHashBytes = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(phone));
    const phoneHash = [...new Uint8Array(phoneHashBytes)].map(x => x.toString(16).padStart(2, "0")).join("");
    const since = new Date(Date.now() - 10 * 60 * 1000).toISOString();
    await db.from("portal_request_rate_limits").delete().lt("created_at", new Date(Date.now() - 24 * 60 * 60 * 1000).toISOString());
    const { count } = await db.from("portal_request_rate_limits").select("id", { count: "exact", head: true }).eq("router_id", context.router_id).eq("phone_hash", phoneHash).gte("created_at", since);
    if ((count || 0) >= 5) return json({ error: "অনেকগুলো অনুরোধ পাঠানো হয়েছে। ১০ মিনিট পরে আবার চেষ্টা করুন।" }, 429);
    await db.from("portal_request_rate_limits").insert({ router_id: context.router_id, phone_hash: phoneHash });
    const requestCode = "RUM-" + crypto.randomUUID().replace(/-/g, "").slice(0, 12).toUpperCase();
    const { data: request, error: requestError } = await db.from("customer_requests").insert({
      business_id: site.business.id, customer_user_id: null, customer_name: 'Wi-Fi Customer', customer_phone: phone,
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
