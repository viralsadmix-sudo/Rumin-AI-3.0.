-- Wi-Fi SaaS: mandatory platform-owner attribution on every license.
-- Also introduces tenant-owned Customer Portal settings and configurable payment methods.
-- Source migration only: apply through the reviewed Supabase migration workflow.

alter table public.business_licenses
  add column if not exists issued_by_name text not null default 'Sabbir Ahmed Rubel',
  add column if not exists issued_by_role text not null default 'Super Admin',
  add column if not exists issued_by_phone text not null default '01784904304';

update public.business_licenses
set issued_by_name = 'Sabbir Ahmed Rubel',
    issued_by_role = 'Super Admin',
    issued_by_phone = '01784904304'
where issued_by_name is distinct from 'Sabbir Ahmed Rubel'
   or issued_by_role is distinct from 'Super Admin'
   or issued_by_phone is distinct from '01784904304';

alter table public.business_licenses
  alter column issued_by_name set default 'Sabbir Ahmed Rubel',
  alter column issued_by_role set default 'Super Admin',
  alter column issued_by_phone set default '01784904304';

do $migration$
begin
  if not exists (
    select 1 from pg_constraint
    where conrelid = 'public.business_licenses'::regclass
      and conname = 'business_licenses_issuer_phone_fixed'
  ) then
    alter table public.business_licenses
      add constraint business_licenses_issuer_phone_fixed
      check (issued_by_phone = '01784904304');
  end if;
end
$migration$;

do $migration$
begin
  if not exists (select 1 from pg_constraint where conrelid='public.business_licenses'::regclass and conname='business_licenses_issuer_name_nonblank') then
    alter table public.business_licenses add constraint business_licenses_issuer_name_nonblank check (issued_by_name = 'Sabbir Ahmed Rubel');
  end if;
  if not exists (select 1 from pg_constraint where conrelid='public.business_licenses'::regclass and conname='business_licenses_issuer_role_nonblank') then
    alter table public.business_licenses add constraint business_licenses_issuer_role_nonblank check (issued_by_role = 'Super Admin');
  end if;
end
$migration$;

create table if not exists public.business_portal_settings (
  id uuid primary key default gen_random_uuid(),
  business_id uuid not null unique references public.businesses(id) on delete cascade,
  ssid_name text not null default '',
  portal_title text not null default '',
  welcome_text text not null default '',
  language_code text not null default 'bn',
  logo_url text,
  banner_url text,
  background_color text not null default '#080b1b',
  accent_color text not null default '#ff2bd6',
  button_color text not null default '#477eea',
  contact_phone text,
  terms_text text not null default '',
  home_layout jsonb not null default '{"sections":["brand","welcome","packages","payment","contact","terms"]}'::jsonb,
  published boolean not null default false,
  updated_at timestamptz not null default now(),
  created_at timestamptz not null default now(),
  constraint business_portal_settings_language_check
    check (language_code in ('bn','en','bn-en')),
  constraint business_portal_settings_colors_check
    check (background_color ~ '^#[0-9A-Fa-f]{6}$'
       and accent_color ~ '^#[0-9A-Fa-f]{6}$'
       and button_color ~ '^#[0-9A-Fa-f]{6}$')
);

create table if not exists public.business_payment_methods (
  id uuid primary key default gen_random_uuid(),
  business_id uuid not null references public.businesses(id) on delete cascade,
  method_code text not null,
  provider_type text not null default 'manual',
  display_name text not null,
  account_label text not null default '',
  account_number text not null default '',
  customer_instructions text not null default '',
  enabled boolean not null default true,
  sort_order integer not null default 0,
  public_metadata jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint business_payment_methods_type_check
    check (provider_type in ('manual','gateway')),
  constraint business_payment_methods_code_nonblank
    check (length(btrim(method_code)) > 0),
  constraint business_payment_methods_name_nonblank
    check (length(btrim(display_name)) > 0)
);

create index if not exists business_payment_methods_business_enabled_idx
  on public.business_payment_methods(business_id, enabled, sort_order);

alter table public.business_portal_settings enable row level security;
alter table public.business_payment_methods enable row level security;

revoke all on public.business_portal_settings from public, anon;
revoke all on public.business_payment_methods from public, anon;
grant select, insert, update, delete on public.business_portal_settings to authenticated;
grant select, insert, update, delete on public.business_payment_methods to authenticated;

drop policy if exists business_portal_settings_owner_select on public.business_portal_settings;
create policy business_portal_settings_owner_select on public.business_portal_settings
for select to authenticated
using (
  private.is_platform_admin()
  or exists (
    select 1 from public.businesses b
    where b.id = business_portal_settings.business_id
      and b.owner_user_id = (select auth.uid())
  )
);

drop policy if exists business_portal_settings_owner_insert on public.business_portal_settings;
create policy business_portal_settings_owner_insert on public.business_portal_settings
for insert to authenticated
with check (
  exists (
    select 1 from public.businesses b
    where b.id = business_portal_settings.business_id
      and b.owner_user_id = (select auth.uid())
      and b.status = 'approved'
  )
);

drop policy if exists business_portal_settings_owner_update on public.business_portal_settings;
create policy business_portal_settings_owner_update on public.business_portal_settings
for update to authenticated
using (
  private.is_platform_admin()
  or exists (
    select 1 from public.businesses b
    where b.id = business_portal_settings.business_id
      and b.owner_user_id = (select auth.uid())
  )
)
with check (
  private.is_platform_admin()
  or exists (
    select 1 from public.businesses b
    where b.id = business_portal_settings.business_id
      and b.owner_user_id = (select auth.uid())
      and b.status = 'approved'
  )
);

drop policy if exists business_portal_settings_admin_delete on public.business_portal_settings;
create policy business_portal_settings_admin_delete on public.business_portal_settings
for delete to authenticated
using (private.is_platform_admin());

drop policy if exists business_payment_methods_owner_select on public.business_payment_methods;
create policy business_payment_methods_owner_select on public.business_payment_methods
for select to authenticated
using (
  private.is_platform_admin()
  or exists (
    select 1 from public.businesses b
    where b.id = business_payment_methods.business_id
      and b.owner_user_id = (select auth.uid())
  )
);

drop policy if exists business_payment_methods_owner_insert on public.business_payment_methods;
create policy business_payment_methods_owner_insert on public.business_payment_methods
for insert to authenticated
with check (
  exists (
    select 1 from public.businesses b
    where b.id = business_payment_methods.business_id
      and b.owner_user_id = (select auth.uid())
      and b.status = 'approved'
  )
);

drop policy if exists business_payment_methods_owner_update on public.business_payment_methods;
create policy business_payment_methods_owner_update on public.business_payment_methods
for update to authenticated
using (
  private.is_platform_admin()
  or exists (
    select 1 from public.businesses b
    where b.id = business_payment_methods.business_id
      and b.owner_user_id = (select auth.uid())
  )
)
with check (
  private.is_platform_admin()
  or exists (
    select 1 from public.businesses b
    where b.id = business_payment_methods.business_id
      and b.owner_user_id = (select auth.uid())
      and b.status = 'approved'
  )
);

drop policy if exists business_payment_methods_admin_delete on public.business_payment_methods;
create policy business_payment_methods_admin_delete on public.business_payment_methods
for delete to authenticated
using (private.is_platform_admin());

-- Public customers can only read enabled, published tenant settings and payment
-- instructions through a future tenant-resolving server endpoint. No anon table
-- policy is granted here: router/gateway identity must resolve the tenant first.

create or replace function public.admin_approve_business(p_business_id uuid,p_duration_days integer default 30)
returns jsonb language plpgsql security invoker set search_path to ''
as $function$
declare v_business public.businesses%rowtype; v_license public.business_licenses%rowtype;
begin
  if not private.is_platform_admin() then raise exception 'Platform admin MFA session required' using errcode='42501'; end if;
  if p_duration_days is null or p_duration_days < 1 or p_duration_days > 365 then raise exception 'License duration must be between 1 and 365 days'; end if;
  select * into v_business from public.businesses where id=p_business_id for update;
  if not found then raise exception 'Business not found'; end if;
  update public.businesses set status='approved' where id=p_business_id;
  update public.business_licenses set status='revoked' where business_id=p_business_id and status='active';
  insert into public.business_licenses(business_id,license_code,status,starts_at,expires_at,issued_by_name,issued_by_role,issued_by_phone)
  values(p_business_id,'RUM-'||upper(substr(replace(gen_random_uuid()::text,'-',''),1,16)),'active',now(),now()+make_interval(days=>p_duration_days),'Sabbir Ahmed Rubel','Super Admin','01784904304')
  returning * into v_license;
  return jsonb_build_object('business_id',v_business.id,'business_name',v_business.name,'license_id',v_license.id,'license_code',v_license.license_code,'starts_at',v_license.starts_at,'expires_at',v_license.expires_at,'duration_days',p_duration_days,'issued_by_name',v_license.issued_by_name,'issued_by_role',v_license.issued_by_role,'issued_by_phone',v_license.issued_by_phone);
end;
$function$;

create or replace function public.admin_issue_license(p_business_id uuid,p_duration_days integer default 30)
returns jsonb language plpgsql security invoker set search_path to ''
as $function$
declare v_business public.businesses%rowtype; v_license public.business_licenses%rowtype;
begin
  if not private.is_platform_admin() then raise exception 'Platform admin MFA session required' using errcode='42501'; end if;
  if p_duration_days is null or p_duration_days < 1 or p_duration_days > 365 then raise exception 'License duration must be between 1 and 365 days'; end if;
  select * into v_business from public.businesses where id=p_business_id for update;
  if not found then raise exception 'Business not found'; end if;
  if v_business.status <> 'approved' then raise exception 'Approve the business before issuing a license'; end if;
  update public.business_licenses set status='revoked' where business_id=p_business_id and status='active';
  insert into public.business_licenses(business_id,license_code,status,starts_at,expires_at,issued_by_name,issued_by_role,issued_by_phone)
  values(p_business_id,'RUM-'||upper(substr(replace(gen_random_uuid()::text,'-',''),1,16)),'active',now(),now()+make_interval(days=>p_duration_days),'Sabbir Ahmed Rubel','Super Admin','01784904304')
  returning * into v_license;
  return jsonb_build_object('business_id',v_business.id,'business_name',v_business.name,'license_id',v_license.id,'license_code',v_license.license_code,'starts_at',v_license.starts_at,'expires_at',v_license.expires_at,'duration_days',p_duration_days,'issued_by_name',v_license.issued_by_name,'issued_by_role',v_license.issued_by_role,'issued_by_phone',v_license.issued_by_phone);
end;
$function$;
