-- Remove the fixed issuer phone constraint/default from license records.
-- New license records use the authenticated Super Admin profile phone when available.
alter table public.business_licenses
  drop constraint if exists business_licenses_issuer_phone_fixed,
  alter column issued_by_phone drop default,
  alter column issued_by_phone drop not null;

create or replace function public.admin_approve_business(p_business_id uuid,p_duration_days integer default 30)
returns jsonb language plpgsql security invoker set search_path to ''
as $function$
declare v_business public.businesses%rowtype; v_license public.business_licenses%rowtype; v_issuer_phone text;
begin
  if not private.is_platform_admin() then raise exception 'Platform admin MFA session required' using errcode='42501'; end if;
  if p_duration_days is null or p_duration_days < 1 or p_duration_days > 365 then raise exception 'License duration must be between 1 and 365 days'; end if;
  select nullif(btrim(p.phone),'') into v_issuer_phone from public.profiles p where p.id=(select auth.uid());
  select * into v_business from public.businesses where id=p_business_id for update;
  if not found then raise exception 'Business not found'; end if;
  update public.businesses set status='approved' where id=p_business_id;
  update public.business_licenses set status='revoked' where business_id=p_business_id and status='active';
  insert into public.business_licenses(business_id,license_code,status,starts_at,expires_at,issued_by_name,issued_by_role,issued_by_phone)
  values(p_business_id,'RUM-'||upper(substr(replace(gen_random_uuid()::text,'-',''),1,16)),'active',now(),now()+make_interval(days=>p_duration_days),'Sabbir Ahmed Rubel','Super Admin',v_issuer_phone)
  returning * into v_license;
  return jsonb_build_object('business_id',v_business.id,'business_name',v_business.name,'license_id',v_license.id,'license_code',v_license.license_code,'starts_at',v_license.starts_at,'expires_at',v_license.expires_at,'duration_days',p_duration_days,'issued_by_name',v_license.issued_by_name,'issued_by_role',v_license.issued_by_role,'issued_by_phone',v_license.issued_by_phone);
end;
$function$;

create or replace function public.admin_issue_license(p_business_id uuid,p_duration_days integer default 30)
returns jsonb language plpgsql security invoker set search_path to ''
as $function$
declare v_business public.businesses%rowtype; v_license public.business_licenses%rowtype; v_issuer_phone text;
begin
  if not private.is_platform_admin() then raise exception 'Platform admin MFA session required' using errcode='42501'; end if;
  if p_duration_days is null or p_duration_days < 1 or p_duration_days > 365 then raise exception 'License duration must be between 1 and 365 days'; end if;
  select nullif(btrim(p.phone),'') into v_issuer_phone from public.profiles p where p.id=(select auth.uid());
  select * into v_business from public.businesses where id=p_business_id for update;
  if not found then raise exception 'Business not found'; end if;
  if v_business.status <> 'approved' then raise exception 'Approve the business before issuing a license'; end if;
  update public.business_licenses set status='revoked' where business_id=p_business_id and status='active';
  insert into public.business_licenses(business_id,license_code,status,starts_at,expires_at,issued_by_name,issued_by_role,issued_by_phone)
  values(p_business_id,'RUM-'||upper(substr(replace(gen_random_uuid()::text,'-',''),1,16)),'active',now(),now()+make_interval(days=>p_duration_days),'Sabbir Ahmed Rubel','Super Admin',v_issuer_phone)
  returning * into v_license;
  return jsonb_build_object('business_id',v_business.id,'business_name',v_business.name,'license_id',v_license.id,'license_code',v_license.license_code,'starts_at',v_license.starts_at,'expires_at',v_license.expires_at,'duration_days',p_duration_days,'issued_by_name',v_license.issued_by_name,'issued_by_role',v_license.issued_by_role,'issued_by_phone',v_license.issued_by_phone);
end;
$function$;
