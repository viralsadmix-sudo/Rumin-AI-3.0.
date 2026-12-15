import { createClient } from "npm:@supabase/supabase-js@2.49.8";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Content-Type": "application/json",
};
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: cors });
const url = Deno.env.get("SUPABASE_URL")!;
const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const contextSecret = Deno.env.get("ROUTER_CONTEXT_SECRET")!;
const db = createClient(url, serviceKey, { auth: { persistSession: false, autoRefreshToken: false } });

function b64url(bytes: Uint8Array) {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
}
async function sha256(value: string) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return [...new Uint8Array(digest)].map(x => x.toString(16).padStart(2, "0")).join("");
}
async function signContext(payload: Record<string, unknown>) {
  if (!contextSecret || contextSecret.length < 32) throw new Error("ROUTER_CONTEXT_SECRET must be configured with at least 32 characters");
  const body = b64url(new TextEncoder().encode(JSON.stringify(payload)));
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(contextSecret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const signature = new Uint8Array(await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(body)));
  return body + "." + b64url(signature);
}
async function authenticateRouter(req: Request) {
  const token = (req.headers.get("authorization") || "").replace(/^Bearer\s+/i, "").trim();
  if (token.length < 32) throw new Error("Router bearer credential is missing");
  const hash = await sha256(token);
  const { data, error } = await db.from("business_routers").select("id,business_id,status,pairing_expires_at").eq("credential_hash", hash).maybeSingle();
  if (error || !data) throw new Error("Router credential is invalid");
  return { router: data, token };
}
Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return json({ error: "POST required" }, 405);
  try {
    const body = await req.json();
    const action = String(body.action || "");
    const { router } = await authenticateRouter(req);
    if (action === "pair") {
      if (router.status !== "pending_pairing" || !router.pairing_expires_at || new Date(router.pairing_expires_at).getTime() < Date.now()) {
        return json({ error: "Pairing window expired or router is already paired" }, 409);
      }
      const { error } = await db.from("business_routers").update({ status: "connected", pairing_expires_at: null, last_seen_at: new Date().toISOString(), last_ip: req.headers.get("x-forwarded-for")?.split(",")[0]?.trim() || null }).eq("id", router.id);
      if (error) throw error;
      await db.from("router_events").insert({ router_id: router.id, business_id: router.business_id, event_type: "router_paired", details: { agent: String(body.agent || "generic").slice(0, 80) } });
      return json({ ok: true, router_id: router.id, status: "connected", message: "Router paired. Configure captive portal and walled garden before customer service." });
    }
    if (router.status !== "connected" && action !== "pair") return json({ error: "Router is not paired" }, 409);
    if (action === "heartbeat") {
      const { error } = await db.from("business_routers").update({ last_seen_at: new Date().toISOString(), last_ip: req.headers.get("x-forwarded-for")?.split(",")[0]?.trim() || null, status: "connected" }).eq("id", router.id);
      if (error) throw error;
      return json({ ok: true, server_time: new Date().toISOString() });
    }
    if (action === "issue_portal_context") {
      const mac = String(body.client_mac || "").toLowerCase();
      if (!/^([0-9a-f]{2}:){5}[0-9a-f]{2}$/.test(mac)) return json({ error: "Valid client MAC is required" }, 400);
      const exp = Math.floor(Date.now() / 1000) + 600;
      const ctx = await signContext({ router_id: router.id, client_mac: mac, client_ip: String(body.client_ip || "").slice(0, 64), exp, nonce: crypto.randomUUID() });
      return json({ ok: true, context: ctx, expires_at: new Date(exp * 1000).toISOString() });
    }
    if (action === "poll") {
      const { data, error } = await db.rpc("router_claim_commands", { p_router_id: router.id, p_limit: Math.min(25, Math.max(1, Number(body.limit || 10))) });
      if (error) throw error;
      return json({ ok: true, commands: data || [], server_time: new Date().toISOString() });
    }
    if (action === "ack") {
      const commandId = String(body.command_id || "");
      if (!/^[0-9a-f-]{36}$/i.test(commandId)) return json({ error: "Invalid command id" }, 400);
      const { data, error } = await db.rpc("router_ack_command", {
        p_router_id: router.id, p_command_id: commandId, p_success: body.success === true,
        p_result: body.result && typeof body.result === "object" ? body.result : {},
      });
      if (error) throw error;
      return json({ ok: true, result: data });
    }
    return json({ error: "Unknown action" }, 400);
  } catch (error) {
    return json({ error: error instanceof Error ? error.message : "Gateway request failed" }, 401);
  }
});
