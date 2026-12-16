import { createClient } from "npm:@supabase/supabase-js@2.49.8";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Vary": "Origin",
  "Content-Type": "application/json",
};
const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: corsHeaders });

const projectUrl = Deno.env.get("SUPABASE_URL")!;
const anonKey = Deno.env.get("SUPABASE_ANON_KEY")!;
const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const adminDb = createClient(projectUrl, serviceKey, {
  auth: { persistSession: false, autoRefreshToken: false },
});

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return json({ error: "POST required" }, 405);

  try {
    const authorization = req.headers.get("authorization") || "";
    const token = authorization.startsWith("Bearer ") ? authorization.slice(7).trim() : "";
    if (!token || token === authorization) {
      return json({ error: "Authenticated Super Admin session required" }, 401);
    }

    // Verify the real Supabase user and require the Super Admin's completed TOTP step-up; reject requests without a valid Bearer token.
    const caller = createClient(projectUrl, anonKey, {
      auth: { persistSession: false, autoRefreshToken: false },
    });
    const { data: claimsData, error: claimsError } = await caller.auth.getClaims(token);
    const claims = claimsData?.claims as Record<string, unknown> | undefined;
    if (claimsError || !claims?.sub) {
      return json({ error: "Session is invalid or expired. Sign in again." }, 401);
    }
    if (claims.aal !== "aal2") {
      return json({ error: "Super Admin TOTP verification (AAL2) is required." }, 403);
    }

    const { data: profile, error: profileError } = await adminDb
      .from("profiles")
      .select("role")
      .eq("id", String(claims.sub))
      .maybeSingle();
    if (profileError) throw profileError;
    if (profile?.role !== "platform_admin") {
      return json({ error: "Only the Super Admin can reset Business Owner passwords." }, 403);
    }

    const body = await req.json();
    const businessId = typeof body.business_id === "string" ? body.business_id.trim() : "";
    const password = typeof body.new_password === "string" ? body.new_password : "";
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(businessId)) {
      return json({ error: "Valid Business ID is required." }, 400);
    }
    if (password.length < 12 || password.length > 128) {
      return json({ error: "Password must be 12–128 characters." }, 400);
    }

    const { data: business, error: businessError } = await adminDb
      .from("businesses")
      .select("id,owner_user_id")
      .eq("id", businessId)
      .maybeSingle();
    if (businessError) throw businessError;
    if (!business?.owner_user_id) {
      return json({ error: "Business Owner account was not found for this business." }, 404);
    }

    const { data: ownerProfile, error: ownerProfileError } = await adminDb
      .from("profiles")
      .select("role")
      .eq("id", business.owner_user_id)
      .maybeSingle();
    if (ownerProfileError) throw ownerProfileError;
    if (ownerProfile?.role !== "business_owner") {
      return json({ error: "The linked account is not a Business Owner account." }, 409);
    }

    // Privileged Auth Admin API is used only after AAL2 + platform_admin + tenant ownership checks.
    const { error: updateError } = await adminDb.auth.admin.updateUserById(
      business.owner_user_id,
      { password },
    );
    if (updateError) throw updateError;

    return json({
      ok: true,
      business_id: business.id,
      message: "Business Owner password updated. Deliver the new password to the verified Owner securely.",
    });
  } catch (error) {
    const message = error instanceof Error ? error.message : "Unexpected server error";
    return json({ error: message }, 500);
  }
});
