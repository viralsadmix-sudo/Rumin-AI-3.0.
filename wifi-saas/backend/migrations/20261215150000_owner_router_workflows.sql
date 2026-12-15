-- Rumin Wi-Fi SaaS: tenant-safe owner workflows and router gateway control plane.
-- Apply after 20261215133000_license_issuer_and_owner_portal.sql.
-- This migration is source code; do not mark routers connected until hardware acceptance passes.

-- Identify a platform-admin account independently of its current MFA assurance level.
create or replace function private.is_platform_admin_account()
returns boolean language sql stable security definer set search_path=''
as $function$
  select exists (
    select 1 from public.profiles
    where id=(select auth.uid()) and role='platform_admin'
  );
$function$;
revoke all on function private.is_platform_admin_account() from public,anon;
grant execute on function private.is_platform_admin_account() to authenticated;

-- Prevent Business Owners from self-approving or changing their own business status.
drop policy if exists businesses_insert_owner on public.businesses;
create policy businesses_insert_owner on public.businesses
for insert to authenticated
with check (owner_user_id = (select auth.uid()) and status = 'pending' and not private.is_platform_admin_account());
drop policy if exists businesses_update_owner_admin on public.businesses;
create policy businesses_update_admin_only on public.businesses
for update to authenticated
using (private.is_platform_admin())
with check (private.is_platform_admin());

-- The application RPC creates the pending tenant and sets the non-privileged owner role.
create or replace function public.owner_submit_business_application(
  p_name text, p_contact_phone text, p_address text
) returns jsonb
language plpgsql security definer set search_path = ''
as $function$
declare v_uid uuid := auth.uid(); v_business public.businesses%rowtype;
begin
  if v_uid is null then raise exception 'Authentication required' using errcode='42501'; end if;
  if length(btrim(coalesce(p_name,''))) not between 2 and 120 then raise exception 'Business name must be 2–120 characters'; end if;
  if length(btrim(coalesce(p_contact_phone,''))) not between 8 and 24 then raise exception 'Valid contact phone is required'; end if;
  if length(btrim(coalesce(p_address,''))) not between 3 and 240 then raise exception 'Business address is required'; end if;
  if exists(select 1 from public.profiles where id=v_uid and role='platform_admin') then raise exception 'Platform Admin accounts cannot register as Business Owners' using errcode='42501'; end if;
  if exists(select 1 from public.businesses where owner_user_id=v_uid) then
    raise exception 'A business application already exists for this account';
  end if;
  insert into public.profiles(id,full_name,phone,role)
  values(v_uid,coalesce(nullif(btrim(auth.jwt()->'user_metadata'->>'full_name'),''),btrim(p_name)),btrim(p_contact_phone),'business_owner')
  on conflict(id) do update set phone=excluded.phone,
    role=case when public.profiles.role='platform_admin' then public.profiles.role else 'business_owner' end;
  insert into public.businesses(owner_user_id,name,contact_phone,address,status)
  values(v_uid,btrim(p_name),btrim(p_contact_phone),btrim(p_address),'pending')
  returning * into v_business;
  return jsonb_build_object('business_id',v_business.id,'status',v_business.status,'message','Application submitted for Super Admin review');
end;
$function$;
revoke all on function public.owner_submit_business_application(text,text,text) from public,anon;
grant execute on function public.owner_submit_business_application(text,text,text) to authenticated;

create or replace function public.owner_update_business_profile(
  p_business_id uuid, p_name text, p_contact_phone text, p_address text
) returns jsonb language plpgsql security definer set search_path=''
as $function$
declare v_business public.businesses%rowtype;
begin
  if auth.uid() is null or not private.owns_business(p_business_id) or not private.business_is_active(p_business_id) then
    raise exception 'Active Business Owner access required' using errcode='42501';
  end if;
  if length(btrim(coalesce(p_name,''))) not between 2 and 120
     or length(btrim(coalesce(p_contact_phone,''))) not between 8 and 24
     or length(btrim(coalesce(p_address,''))) not between 3 and 240 then
    raise exception 'Invalid business profile fields';
  end if;
  update public.businesses set name=btrim(p_name),contact_phone=btrim(p_contact_phone),address=btrim(p_address)
  where id=p_business_id returning * into v_business;
  return jsonb_build_object('business_id',v_business.id,'name',v_business.name,'contact_phone',v_business.contact_phone,'address',v_business.address);
end;
$function$;
revoke all on function public.owner_update_business_profile(uuid,text,text,text) from public,anon;
grant execute on function public.owner_update_business_profile(uuid,text,text,text) to authenticated;

alter table public.wifi_packages
  add column if not exists speed_label text not null default '',
  add column if not exists data_allowance text not null default 'Unlimited',
  add column if not exists display_order integer not null default 0;


-- HMAC portal context keys stay in the private schema. Only service_role can sign/verify.
create table if not exists private.router_context_secrets (
  singleton boolean primary key default true check(singleton),
  secret bytea not null,
  created_at timestamptz not null default now()
);
insert into private.router_context_secrets(singleton,secret)
values(true,extensions.gen_random_bytes(32))
on conflict(singleton) do nothing;
revoke all on private.router_context_secrets from public,anon,authenticated,service_role;

create or replace function public.router_sign_context(p_payload jsonb)
returns text language plpgsql security definer set search_path=''
as $function$
declare v_body text; v_signature text; v_secret bytea;
begin
  if coalesce(auth.jwt()->>'role','') <> 'service_role' then raise exception 'Service role required' using errcode='42501'; end if;
  if p_payload is null or not (p_payload ? 'router_id') or not (p_payload ? 'client_mac') or not (p_payload ? 'exp') then
    raise exception 'Portal context payload is incomplete';
  end if;
  select secret into v_secret from private.router_context_secrets where singleton=true;
  v_body:=translate(rtrim(replace(encode(convert_to(p_payload::text,'UTF8'),'base64'),E'\n',''),'='),'+/','-_');
  v_signature:=translate(rtrim(replace(encode(extensions.hmac(convert_to(v_body,'UTF8'),v_secret,'sha256'),'base64'),E'\n',''),'='),'+/','-_');
  return v_body||'.'||v_signature;
end;
$function$;
revoke all on function public.router_sign_context(jsonb) from public,anon,authenticated;
grant execute on function public.router_sign_context(jsonb) to service_role;

create or replace function public.router_verify_context(p_token text)
returns jsonb language plpgsql security definer set search_path=''
as $function$
declare v_body text; v_signature text; v_secret bytea; v_expected bytea; v_actual bytea; v_payload jsonb; v_encoded text;
begin
  if coalesce(auth.jwt()->>'role','') <> 'service_role' then raise exception 'Service role required' using errcode='42501'; end if;
  if length(coalesce(p_token,''))>4096 or array_length(string_to_array(p_token,'.'),1) is distinct from 2 then raise exception 'Invalid portal context'; end if;
  v_body:=split_part(p_token,'.',1); v_signature:=split_part(p_token,'.',2);
  select secret into v_secret from private.router_context_secrets where singleton=true;
  v_encoded:=translate(v_body,'-_','+/')||repeat('=',(4-length(v_body)%4)%4);
  v_payload:=convert_from(decode(v_encoded,'base64'),'UTF8')::jsonb;
  v_expected:=extensions.hmac(convert_to(v_body,'UTF8'),v_secret,'sha256');
  v_encoded:=translate(v_signature,'-_','+/')||repeat('=',(4-length(v_signature)%4)%4);
  v_actual:=decode(v_encoded,'base64');
  if v_actual<>v_expected then raise exception 'Portal context signature is invalid'; end if;
  if coalesce((v_payload->>'exp')::bigint,0)<extract(epoch from now())::bigint then raise exception 'Portal context expired'; end if;
  if not (v_payload ? 'router_id') or not (v_payload ? 'client_mac') then raise exception 'Portal context is incomplete'; end if;
  return v_payload;
end;
$function$;
revoke all on function public.router_verify_context(text) from public,anon,authenticated;
grant execute on function public.router_verify_context(text) to service_role;

-- Router inventory: the credential hash is never readable by browser clients.
create table if not exists public.business_routers (
  id uuid primary key default gen_random_uuid(),
  business_id uuid not null references public.businesses(id) on delete cascade,
  label text not null default '',
  brand text not null,
  model text not null,
  firmware_version text not null default '',
  ssid_name text not null,
  mac_address text,
  serial_number text,
  connection_method text not null check(connection_method in ('mikrotik_routeros7','openwrt_opennds','tp_link_omada','universal_gateway','manual_pending')),
  status text not null default 'pending_pairing' check(status in ('pending_pairing','connected','offline','disabled','pairing_expired')),
  credential_hash text not null,
  pairing_expires_at timestamptz not null default now()+interval '24 hours',
  last_seen_at timestamptz,
  last_ip inet,
  capabilities jsonb not null default '{}'::jsonb,
  metadata jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint business_routers_mac_format check(mac_address is null or mac_address ~* '^([0-9a-f]{2}:){5}[0-9a-f]{2}$')
);
create index if not exists business_routers_business_status_idx on public.business_routers(business_id,status);
create table if not exists public.router_commands (
  id uuid primary key default gen_random_uuid(),
  router_id uuid not null references public.business_routers(id) on delete cascade,
  business_id uuid not null references public.businesses(id) on delete cascade,
  session_id uuid references public.wifi_sessions(id) on delete set null,
  command_type text not null check(command_type in ('authorize','revoke','sync','test')),
  payload jsonb not null default '{}'::jsonb,
  status text not null default 'pending' check(status in ('pending','leased','acknowledged','failed','expired')),
  attempts integer not null default 0,
  lease_expires_at timestamptz,
  result jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  expires_at timestamptz not null default now()+interval '2 days'
);
create index if not exists router_commands_poll_idx on public.router_commands(router_id,status,created_at);
create table if not exists public.router_events (
  id bigint generated always as identity primary key,
  router_id uuid not null references public.business_routers(id) on delete cascade,
  business_id uuid not null references public.businesses(id) on delete cascade,
  event_type text not null,
  details jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);
create index if not exists router_events_business_created_idx on public.router_events(business_id,created_at desc);

alter table public.customer_requests alter column customer_user_id drop not null;
alter table public.wifi_sessions alter column customer_user_id drop not null;
alter table public.customer_requests
  add column if not exists router_id uuid references public.business_routers(id) on delete set null,
  add column if not exists client_mac text,
  add column if not exists client_ip inet,
  add column if not exists payment_method_id uuid references public.business_payment_methods(id) on delete set null,
  add column if not exists request_code text;
create unique index if not exists customer_requests_request_code_uidx on public.customer_requests(request_code) where request_code is not null;
alter table public.payment_records
  add column if not exists payment_method_id uuid references public.business_payment_methods(id) on delete set null;
create unique index if not exists payment_records_method_transaction_uidx
  on public.payment_records(payment_method_id,transaction_reference)
  where payment_method_id is not null and transaction_reference is not null and length(btrim(transaction_reference))>0;
alter table public.wifi_sessions
  add column if not exists router_id uuid references public.business_routers(id) on delete set null,
  add column if not exists client_mac text,
  add column if not exists provision_error text;
create unique index if not exists wifi_sessions_request_id_uidx on public.wifi_sessions(request_id);

create table if not exists public.portal_request_rate_limits (
  id bigint generated always as identity primary key,
  router_id uuid not null references public.business_routers(id) on delete cascade,
  phone_hash text not null,
  created_at timestamptz not null default now()
);
create index if not exists portal_rate_limit_lookup_idx on public.portal_request_rate_limits(router_id,phone_hash,created_at desc);

alter table public.business_routers enable row level security;
alter table public.router_commands enable row level security;
alter table public.router_events enable row level security;
alter table public.portal_request_rate_limits enable row level security;
revoke all on public.business_routers,public.router_commands,public.router_events,public.portal_request_rate_limits from anon,authenticated;
grant select (id,business_id,label,brand,model,firmware_version,ssid_name,mac_address,serial_number,connection_method,status,pairing_expires_at,last_seen_at,last_ip,capabilities,metadata,created_at,updated_at)
  on public.business_routers to authenticated;
grant select (id,router_id,business_id,session_id,command_type,payload,status,attempts,result,created_at,updated_at,expires_at)
  on public.router_commands to authenticated;
grant select on public.router_events to authenticated;

drop policy if exists business_routers_owner_read on public.business_routers;
create policy business_routers_owner_read on public.business_routers
for select to authenticated using(private.owns_business(business_id) or private.is_platform_admin());
drop policy if exists router_commands_owner_read on public.router_commands;
create policy router_commands_owner_read on public.router_commands
for select to authenticated using(private.owns_business(business_id) or private.is_platform_admin());
drop policy if exists router_events_owner_read on public.router_events;
create policy router_events_owner_read on public.router_events
for select to authenticated using(private.owns_business(business_id) or private.is_platform_admin());

-- Router pairing: only an approved, licensed owner can register a router.
create or replace function public.owner_register_router(
  p_business_id uuid,p_brand text,p_model text,p_firmware text,p_ssid text,
  p_mac text,p_serial text,p_method text,p_pairing_secret text,p_label text default ''
) returns jsonb language plpgsql security definer set search_path=''
as $function$
declare v_router public.business_routers%rowtype;
begin
  if auth.uid() is null or not private.owns_business(p_business_id) or not private.business_is_active(p_business_id) then
    raise exception 'Active Business Owner access required' using errcode='42501';
  end if;
  if length(coalesce(p_pairing_secret,'')) < 32 then raise exception 'Pairing secret must contain at least 32 characters'; end if;
  if p_method not in ('mikrotik_routeros7','openwrt_opennds','tp_link_omada','universal_gateway','manual_pending') then raise exception 'Unsupported connection method'; end if;
  if length(btrim(coalesce(p_brand,''))) not between 2 and 50 or length(btrim(coalesce(p_model,''))) not between 2 and 100
     or length(btrim(coalesce(p_ssid,''))) not between 1 and 80 then raise exception 'Brand, model and SSID are required'; end if;
  insert into public.business_routers(business_id,label,brand,model,firmware_version,ssid_name,mac_address,serial_number,connection_method,credential_hash)
  values(p_business_id,left(btrim(coalesce(p_label,'')),80),btrim(p_brand),btrim(p_model),left(coalesce(p_firmware,''),80),btrim(p_ssid),nullif(lower(btrim(coalesce(p_mac,''))),''),nullif(btrim(coalesce(p_serial,'')),''),p_method,encode(extensions.digest(convert_to(p_pairing_secret,'UTF8'),'sha256'),'hex'))
  returning * into v_router;
  insert into public.router_events(router_id,business_id,event_type,details)
  values(v_router.id,p_business_id,'router_registered',jsonb_build_object('brand',v_router.brand,'model',v_router.model,'connection_method',v_router.connection_method));
  return jsonb_build_object('router_id',v_router.id,'status',v_router.status,'pairing_expires_at',v_router.pairing_expires_at);
end;
$function$;
revoke all on function public.owner_register_router(uuid,text,text,text,text,text,text,text,text,text) from public,anon;
grant execute on function public.owner_register_router(uuid,text,text,text,text,text,text,text,text,text) to authenticated;


create or replace function public.owner_rotate_router_pairing(p_router_id uuid,p_pairing_secret text)
returns jsonb language plpgsql security definer set search_path=''
as $function$
declare v_router public.business_routers%rowtype;
begin
  if auth.uid() is null or length(coalesce(p_pairing_secret,''))<32 then raise exception 'Authentication and a 32-character pairing secret are required' using errcode='42501'; end if;
  select * into v_router from public.business_routers where id=p_router_id for update;
  if not found or not private.owns_business(v_router.business_id) or not private.business_is_active(v_router.business_id) then
    raise exception 'Router not found or owner access denied' using errcode='42501';
  end if;
  update public.business_routers set credential_hash=encode(extensions.digest(convert_to(p_pairing_secret,'UTF8'),'sha256'),'hex'),
    status='pending_pairing',pairing_expires_at=now()+interval '24 hours',last_seen_at=null,updated_at=now()
  where id=p_router_id;
  insert into public.router_events(router_id,business_id,event_type,details)
  values(p_router_id,v_router.business_id,'router_pairing_rotated','{}'::jsonb);
  return jsonb_build_object('router_id',p_router_id,'status','pending_pairing','pairing_expires_at',now()+interval '24 hours');
end;
$function$;
revoke all on function public.owner_rotate_router_pairing(uuid,text) from public,anon;
grant execute on function public.owner_rotate_router_pairing(uuid,text) to authenticated;

create or replace function public.owner_disable_router(p_router_id uuid)
returns jsonb language plpgsql security definer set search_path=''
as $function$
declare v_router public.business_routers%rowtype;
begin
  select * into v_router from public.business_routers where id=p_router_id for update;
  if not found or not private.owns_business(v_router.business_id) or not private.business_is_active(v_router.business_id) then
    raise exception 'Router not found or owner access denied' using errcode='42501';
  end if;
  update public.business_routers set status='disabled',updated_at=now() where id=p_router_id;
  with active_sessions as (
    select id,business_id,client_mac from public.wifi_sessions where router_id=p_router_id and status='active' for update
  )
  insert into public.router_commands(router_id,business_id,session_id,command_type,payload,expires_at)
  select p_router_id,business_id,id,'revoke',jsonb_build_object('session_id',id,'client_mac',client_mac),'infinity'::timestamptz
  from active_sessions;
  update public.wifi_sessions set status='expired' where router_id=p_router_id and status='active';
  insert into public.router_events(router_id,business_id,event_type,details)
  values(p_router_id,v_router.business_id,'router_disabled','{}'::jsonb);
  return jsonb_build_object('router_id',p_router_id,'status','disabled','message','Revocation commands queued');
end;
$function$;
revoke all on function public.owner_disable_router(uuid) from public,anon;
grant execute on function public.owner_disable_router(uuid) to authenticated;

-- One owner decision atomically verifies/rejects payment, records the decision and queues the router command.
create or replace function public.owner_decide_access_request(p_request_id uuid,p_decision text)
returns jsonb language plpgsql security definer set search_path=''
as $function$
declare v_request public.customer_requests%rowtype; v_payment public.payment_records%rowtype;
  v_router public.business_routers%rowtype; v_session public.wifi_sessions%rowtype; v_command public.router_commands%rowtype;
begin
  if auth.uid() is null then raise exception 'Authentication required' using errcode='42501'; end if;
  if p_decision not in ('accept','reject') then raise exception 'Decision must be accept or reject'; end if;
  select * into v_request from public.customer_requests where id=p_request_id for update;
  if not found or not private.owns_business(v_request.business_id) or not private.business_is_active(v_request.business_id) then
    raise exception 'Request not found or owner access denied' using errcode='42501';
  end if;
  if v_request.status <> 'pending' then raise exception 'Request is no longer pending'; end if;
  select * into v_payment from public.payment_records where request_id=v_request.id order by created_at desc limit 1 for update;
  if not found then raise exception 'Payment record not found'; end if;
  if p_decision='reject' then
    update public.payment_records set status='rejected',verified_by=auth.uid(),verified_at=now() where id=v_payment.id;
    update public.customer_requests set status='rejected',reviewed_at=now() where id=v_request.id;
    insert into public.audit_logs(actor_user_id,business_id,action,target_type,target_id,details)
    values(auth.uid(),v_request.business_id,'customer_request_rejected','customer_request',v_request.id::text,'{}'::jsonb);
    return jsonb_build_object('request_id',v_request.id,'status','rejected');
  end if;
  if v_payment.status <> 'pending' then raise exception 'Payment is not awaiting verification'; end if;
  if v_request.router_id is null or v_request.client_mac is null then raise exception 'Request has no verified router/device context'; end if;
  select * into v_router from public.business_routers where id=v_request.router_id and business_id=v_request.business_id and status in ('connected','offline') for update;
  if not found then raise exception 'Paired router is unavailable for this request'; end if;
  update public.payment_records set status='verified',verified_by=auth.uid(),verified_at=now() where id=v_payment.id;
  update public.customer_requests set status='accepted',reviewed_at=now() where id=v_request.id;
  insert into public.wifi_sessions(request_id,business_id,customer_user_id,router_id,client_mac,status)
  values(v_request.id,v_request.business_id,v_request.customer_user_id,v_request.router_id,v_request.client_mac,'pending')
  returning * into v_session;
  insert into public.router_commands(router_id,business_id,session_id,command_type,payload)
  values(v_router.id,v_request.business_id,v_session.id,'authorize',
    jsonb_build_object('session_id',v_session.id,'client_mac',v_request.client_mac,'duration_days',v_request.requested_days))
  returning * into v_command;
  insert into public.audit_logs(actor_user_id,business_id,action,target_type,target_id,details)
  values(auth.uid(),v_request.business_id,'customer_request_accepted','customer_request',v_request.id::text,jsonb_build_object('router_command_id',v_command.id,'session_id',v_session.id));
  return jsonb_build_object('request_id',v_request.id,'status','accepted','session_id',v_session.id,'router_command_id',v_command.id,'provisioning_status','queued');
end;
$function$;
revoke all on function public.owner_decide_access_request(uuid,text) from public,anon;
grant execute on function public.owner_decide_access_request(uuid,text) to authenticated;

-- Never allow a customer to change request status or a browser to write router sessions.
drop policy if exists requests_owner_review on public.customer_requests;
create policy requests_owner_review on public.customer_requests
for update to authenticated using(private.owns_business(business_id) or private.is_platform_admin())
with check(private.owns_business(business_id) or private.is_platform_admin());
revoke insert,update,delete on public.customer_requests from anon,authenticated;
grant select on public.customer_requests to authenticated;
revoke insert,update,delete on public.payment_records from anon,authenticated;
grant select on public.payment_records to authenticated;
revoke insert,update,delete on public.wifi_sessions from anon,authenticated;
grant select on public.wifi_sessions to authenticated;

-- Owner cannot edit platform-owned fields or use portal design to alter another tenant.
drop policy if exists business_portal_settings_owner_update on public.business_portal_settings;
create policy business_portal_settings_owner_update on public.business_portal_settings
for update to authenticated using(private.owns_business(business_id) and private.business_is_active(business_id))
with check(private.owns_business(business_id) and private.business_is_active(business_id));
drop policy if exists business_payment_methods_owner_update on public.business_payment_methods;
create policy business_payment_methods_owner_update on public.business_payment_methods
for update to authenticated using(private.owns_business(business_id) and private.business_is_active(business_id))
with check(private.owns_business(business_id) and private.business_is_active(business_id));
drop policy if exists business_portal_settings_owner_insert on public.business_portal_settings;
create policy business_portal_settings_owner_insert on public.business_portal_settings
for insert to authenticated with check(private.owns_business(business_id) and private.business_is_active(business_id));
drop policy if exists business_payment_methods_owner_insert on public.business_payment_methods;
create policy business_payment_methods_owner_insert on public.business_payment_methods
for insert to authenticated with check(private.owns_business(business_id) and private.business_is_active(business_id));

drop policy if exists packages_owner_manage on public.wifi_packages;
create policy packages_owner_manage on public.wifi_packages
for all to authenticated using(private.owns_business(business_id) and private.business_is_active(business_id))
with check(private.owns_business(business_id) and private.business_is_active(business_id));
drop policy if exists pricing_owner_manage on public.duration_pricing;
create policy pricing_owner_manage on public.duration_pricing
for all to authenticated using(private.owns_business(business_id) and private.business_is_active(business_id))
with check(private.owns_business(business_id) and private.business_is_active(business_id));


-- Atomic command leasing prevents two router pollers from receiving the same action.
create or replace function public.router_claim_commands(p_router_id uuid,p_limit integer default 10)
returns setof public.router_commands
language plpgsql security definer set search_path=''
as $function$
declare v_business_id uuid; v_router_status text;
begin
  if coalesce(auth.jwt() ->> 'role','') <> 'service_role' then raise exception 'Service role required' using errcode='42501'; end if;
  select business_id,status into v_business_id,v_router_status from public.business_routers where id=p_router_id and status in ('connected','disabled');
  if v_business_id is null then raise exception 'Connected router not found'; end if;
  -- Queue revocation for any session that has reached its expiry.
  with expired as (
    select s.id,s.router_id,s.business_id,s.client_mac
    from public.wifi_sessions s
    where s.router_id=p_router_id and s.status='active' and (s.expires_at<=now() or not private.business_is_active(s.business_id))
    for update skip locked
  )
  insert into public.router_commands(router_id,business_id,session_id,command_type,payload,expires_at)
  select e.router_id,e.business_id,e.id,'revoke',jsonb_build_object('session_id',e.id,'client_mac',e.client_mac),'infinity'::timestamptz
  from expired e
  where not exists(select 1 from public.router_commands c where c.session_id=e.id and c.command_type='revoke' and c.status in ('pending','leased','acknowledged'));
  update public.wifi_sessions set status='expired'
  where router_id=p_router_id and status='active' and (expires_at<=now() or not private.business_is_active(business_id));
  return query
    with picked as (
      select c.id from public.router_commands c
      where c.router_id=p_router_id and c.expires_at>now()
        and (v_router_status='connected' or c.command_type='revoke')
        and (c.status='pending' or (c.status='leased' and c.lease_expires_at<now()))
      order by c.created_at
      for update skip locked limit greatest(1,least(coalesce(p_limit,10),25))
    )
    update public.router_commands c
      set status='leased',attempts=c.attempts+1,lease_expires_at=now()+interval '90 seconds',updated_at=now()
    from picked where c.id=picked.id returning c.*;
end;
$function$;
revoke all on function public.router_claim_commands(uuid,integer) from public,anon,authenticated;
grant execute on function public.router_claim_commands(uuid,integer) to service_role;

create or replace function public.router_ack_command(
  p_router_id uuid,p_command_id uuid,p_success boolean,p_result jsonb default '{}'::jsonb
) returns jsonb language plpgsql security definer set search_path=''
as $function$
declare v_command public.router_commands%rowtype; v_days integer;
begin
  if auth.role() <> 'service_role' then raise exception 'Service role required' using errcode='42501'; end if;
  select * into v_command from public.router_commands
  where id=p_command_id and router_id=p_router_id and status='leased' for update;
  if not found then raise exception 'Leased router command not found'; end if;
  update public.router_commands set status=case when p_success then 'acknowledged' else 'failed' end,
    result=coalesce(p_result,'{}'::jsonb),lease_expires_at=null,updated_at=now()
  where id=v_command.id;
  if v_command.session_id is not null then
    if v_command.command_type='authorize' and p_success then
      v_days:=greatest(1,least(365,coalesce((v_command.payload->>'duration_days')::integer,1)));
      update public.wifi_sessions set status='active',started_at=now(),expires_at=now()+make_interval(days=>v_days),provision_error=null
      where id=v_command.session_id and status='pending';
    elsif v_command.command_type='authorize' and not p_success then
      update public.wifi_sessions set provision_error=left(coalesce(p_result->>'error','Router rejected authorization'),500)
      where id=v_command.session_id and status='pending';
    elsif v_command.command_type='revoke' and p_success then
      update public.wifi_sessions set status='revoked',revoked_at=now() where id=v_command.session_id and status in ('active','expired');
    end if;
  end if;
  insert into public.router_events(router_id,business_id,event_type,details)
  values(p_router_id,v_command.business_id,'command_'||case when p_success then 'acknowledged' else 'failed' end,
    jsonb_build_object('command_id',p_command_id,'command_type',v_command.command_type,'result',coalesce(p_result,'{}'::jsonb)));
  return jsonb_build_object('command_id',p_command_id,'status',case when p_success then 'acknowledged' else 'failed' end);
end;
$function$;
revoke all on function public.router_ack_command(uuid,uuid,boolean,jsonb) from public,anon,authenticated;
grant execute on function public.router_ack_command(uuid,uuid,boolean,jsonb) to service_role;

drop policy if exists business_payment_methods_owner_delete on public.business_payment_methods;
create policy business_payment_methods_owner_delete on public.business_payment_methods
for delete to authenticated using(private.owns_business(business_id) and private.business_is_active(business_id));


create or replace function public.owner_retry_router_session(p_session_id uuid)
returns jsonb language plpgsql security definer set search_path=''
as $function$
declare v_session public.wifi_sessions%rowtype; v_router public.business_routers%rowtype; v_command public.router_commands%rowtype;
begin
  if auth.uid() is null then raise exception 'Authentication required' using errcode='42501'; end if;
  select * into v_session from public.wifi_sessions where id=p_session_id for update;
  if not found or not private.owns_business(v_session.business_id) or not private.business_is_active(v_session.business_id) then
    raise exception 'Session not found or owner access denied' using errcode='42501';
  end if;
  if v_session.status <> 'pending' then raise exception 'Only pending sessions can be retried'; end if;
  select * into v_router from public.business_routers where id=v_session.router_id and business_id=v_session.business_id and status in ('connected','offline');
  if not found then raise exception 'Router is unavailable'; end if;
  if exists(select 1 from public.router_commands where session_id=v_session.id and command_type='authorize' and status in ('pending','leased')) then
    raise exception 'An authorization command is already queued';
  end if;
  insert into public.router_commands(router_id,business_id,session_id,command_type,payload)
  values(v_router.id,v_session.business_id,v_session.id,'authorize',jsonb_build_object('session_id',v_session.id,'client_mac',v_session.client_mac,'duration_days',greatest(1,least(365,coalesce((select requested_days from public.customer_requests where id=v_session.request_id),1)))))
  returning * into v_command;
  update public.wifi_sessions set provision_error=null where id=v_session.id;
  return jsonb_build_object('session_id',v_session.id,'router_command_id',v_command.id,'status','queued');
end;
$function$;
revoke all on function public.owner_retry_router_session(uuid) from public,anon;
grant execute on function public.owner_retry_router_session(uuid) to authenticated;

-- Keep all operational data private to backend adapters and authenticated tenant owners.
-- Router command/session tables are written only by trusted backend functions using service credentials.
