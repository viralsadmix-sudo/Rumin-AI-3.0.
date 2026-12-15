-- Applied to Supabase project jzhrngxneitdbzqtxbdn.
-- Admin RLS checks require a verified TOTP session (JWT aal2).
create or replace function private.is_platform_admin()
returns boolean
language sql stable security definer
set search_path to ''
as $function$
  select coalesce(auth.jwt() ->> 'aal', 'aal1') = 'aal2'
    and exists (
      select 1 from public.profiles
      where id = (select auth.uid()) and role = 'platform_admin'
    );
$function$;
revoke all on function private.is_platform_admin() from public, anon;
grant execute on function private.is_platform_admin() to authenticated;

create or replace function private.log_wifi_saas_admin_audit()
returns trigger
language plpgsql security definer
set search_path to ''
as $function$
declare
  v_business_id uuid;
  v_target_id text;
  v_action text;
  v_details jsonb;
begin
  if tg_table_name = 'businesses' then
    v_business_id := case when tg_op = 'DELETE' then old.id else new.id end;
    v_target_id := v_business_id::text;
    v_action := 'business_' || lower(tg_op);
    v_details := jsonb_build_object(
      'operation', tg_op,
      'business_name', case when tg_op = 'DELETE' then old.name else new.name end,
      'old_status', case when tg_op = 'INSERT' then null else old.status end,
      'new_status', case when tg_op = 'DELETE' then null else new.status end
    );
  elsif tg_table_name = 'business_licenses' then
    v_business_id := case when tg_op = 'DELETE' then old.business_id else new.business_id end;
    v_target_id := (case when tg_op = 'DELETE' then old.id else new.id end)::text;
    v_action := 'license_' || lower(tg_op);
    v_details := jsonb_build_object(
      'operation', tg_op,
      'old_status', case when tg_op = 'INSERT' then null else old.status end,
      'new_status', case when tg_op = 'DELETE' then null else new.status end,
      'old_expires_at', case when tg_op = 'INSERT' then null else old.expires_at end,
      'new_expires_at', case when tg_op = 'DELETE' then null else new.expires_at end
    );
  else
    raise exception 'Unsupported audit table: %', tg_table_name;
  end if;
  insert into public.audit_logs(actor_user_id,business_id,action,target_type,target_id,details)
  values (auth.uid(),v_business_id,v_action,tg_table_name,v_target_id,coalesce(v_details,'{}'::jsonb));
  if tg_op = 'DELETE' then return old; end if;
  return new;
end;
$function$;
revoke all on function private.log_wifi_saas_admin_audit() from public, anon, authenticated;

drop trigger if exists wifi_saas_business_audit on public.businesses;
create trigger wifi_saas_business_audit after insert or update or delete on public.businesses
for each row execute function private.log_wifi_saas_admin_audit();
drop trigger if exists wifi_saas_license_audit on public.business_licenses;
create trigger wifi_saas_license_audit after insert or update or delete on public.business_licenses
for each row execute function private.log_wifi_saas_admin_audit();
