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

function validText(value: unknown, min: number, max: number): value is string {
  return typeof value === "string" && value.trim().length >= min && value.trim().length <= max;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return json({ error: "POST required" }, 405);
  let invitedUserId: string | null = null;
  try {
    const authorization = req.headers.get("authorization") || "";
    const token = authorization.replace(/^Bearer\s+/i, "").trim();
    if (!token || token === authorization) return json({ error: "Authenticated Super Admin session required" }, 401);

    // Verify the caller's JWT and require a completed TOTP step-up (AAL2).
    const caller = createClient(projectUrl, anonKey, {
      auth: { persistSession: false, autoRefreshToken: false },
    });
    const { data: claimsData, error: claimsError } = await caller.auth.getClaims(token);
    const claims = claimsData?.claims as Record<string, unknown> | undefined;
    if (claimsError || !claims?.sub) return json({ error: "Session is invalid or expired. Sign in again." }, 401);
    if (claims.aal !== "aal2") return json({ error: "Super Admin TOTP verification (AAL2) is required." }, 403);

    const { data: profile, error: profileError } = await adminDb
      .from("profiles").select("role").eq("id", String(claims.sub)).maybeSingle();
    if (profileError) throw profileError;
    if (profile?.role !== "platform_admin") return json({ error: "Only the Super Admin can invite Business Owners." }, 403);

    const body = await req.json();
    const email = String(body.owner_email || "").trim().toLowerCase();
    const ownerName = String(body.owner_name || "").trim();
    const businessName = String(body.business_name || "").trim();
    const phone = String(body.contact_phone || "").trim();
    const address = String(body.address || "").trim();
    const ownerPassword = typeof body.owner_password === "string" ? body.owner_password : "";

    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) || email.length > 254) {
      return json({ error: "একটি সঠিক Owner email address দিন।" }, 400);
    }
    if (!validText(ownerName, 2, 120)) return json({ error: "Owner name ২–১২০ অক্ষরের মধ্যে দিন।" }, 400);
    if (!validText(businessName, 2, 120)) return json({ error: "Business name ২–১২০ অক্ষরের মধ্যে দিন।" }, 400);
    if (!validText(phone, 8, 24)) return json({ error: "সঠিক Mobile Number দিন।" }, 400);
    if (!validText(address, 3, 240)) return json({ error: "Business Location দিন।" }, 400);
    if (ownerPassword.length < 12 || ownerPassword.length > 128) return json({ error: "Owner Password কমপক্ষে ১২ এবং সর্বোচ্চ ১২৮ অক্ষরের হতে হবে।" }, 400);

    // Create a confirmed account with the initial password set by Super Admin.
    // Never request or send the Owner's Gmail password.
    const { data: createData, error: createError } = await adminDb.auth.admin.createUser({
      email,
      password: ownerPassword,
      email_confirm: true,
      user_metadata: { full_name: ownerName, phone },
    });
    if (createError) {
      const msg = createError.message || "Business Owner account could not be created.";
      if (/already registered|already exists|already been registered/i.test(msg)) {
        return json({ error: "এই email-এ আগে থেকেই Auth account আছে। অন্য email ব্যবহার করুন।" }, 409);
      }
      return json({ error: "Business Owner account তৈরি করা যায়নি: " + msg }, 400);
    }
    const invitedUser = createData.user;

    if (!invitedUser?.id) throw new Error("Auth invitation succeeded but no user ID was returned.");
    invitedUserId = invitedUser.id;

    const { error: profileUpsertError } = await adminDb.from("profiles").upsert({
      id: invitedUser.id,
      full_name: ownerName,
      phone,
      role: "business_owner",
    }, { onConflict: "id" });
    if (profileUpsertError) throw profileUpsertError;

    const { data: business, error: businessError } = await adminDb.from("businesses").insert({
      owner_user_id: invitedUser.id,
      name: businessName,
      contact_phone: phone,
      address,
      status: "pending",
    }).select("id,name,status").single();
    if (businessError) throw businessError;

    invitedUserId = null;
    return json({
      ok: true,
      account_created: true,
      owner_user_id: invitedUser.id,
      business_id: business.id,
      business_name: business.name,
      status: business.status,
      message: "Business Owner account created with the password set by Super Admin. The business is pending approval and license issuance.",
    });
  } catch (error) {
    if (invitedUserId) {
      await adminDb.auth.admin.deleteUser(invitedUserId);
    }
    const message = error instanceof Error ? error.message : "Unexpected server error";
    return json({ error: message }, 500);
  }
});
