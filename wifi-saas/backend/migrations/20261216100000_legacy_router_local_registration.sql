-- Gateway-free registration for legacy PPPoE routers.
-- This records tenant ownership only; it does not claim the router is remotely connected
-- or that local MAC-filter control has been verified.
alter table public.business_routers
  drop constraint if exists business_routers_connection_method_check;
alter table public.business_routers
  add constraint business_routers_connection_method_check
  check (connection_method in (
    'mikrotik_routeros7','openwrt_opennds','tp_link_omada',
    'universal_gateway','manual_pending','legacy_local_app'
  ));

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
  if p_method <> 'legacy_local_app' and length(coalesce(p_pairing_secret,'')) < 32 then raise exception 'Registration token generation failed'; end if;
  if p_method not in ('mikrotik_routeros7','openwrt_opennds','tp_link_omada','universal_gateway','manual_pending','legacy_local_app') then
    raise exception 'Unsupported connection method';
  end if;
  if length(btrim(coalesce(p_brand,''))) not between 2 and 50
     or length(btrim(coalesce(p_model,''))) not between 2 and 100
     or length(btrim(coalesce(p_ssid,''))) not between 1 and 80 then
    raise exception 'Brand, model and SSID are required';
  end if;
  insert into public.business_routers(
    business_id,label,brand,model,firmware_version,ssid_name,mac_address,
    serial_number,connection_method,credential_hash
  ) values (
    p_business_id,left(btrim(coalesce(p_label,'')),80),btrim(p_brand),btrim(p_model),
    left(coalesce(p_firmware,''),80),btrim(p_ssid),
    nullif(lower(btrim(coalesce(p_mac,''))),''),nullif(btrim(coalesce(p_serial,'')),''),
    p_method,case when p_method='legacy_local_app' then encode(extensions.digest(convert_to(gen_random_uuid()::text,'UTF8'),'sha256'),'hex') else encode(extensions.digest(convert_to(p_pairing_secret,'UTF8'),'sha256'),'hex') end
  ) returning * into v_router;
  insert into public.router_events(router_id,business_id,event_type,details)
  values(v_router.id,p_business_id,'router_registered',
    jsonb_build_object('brand',v_router.brand,'model',v_router.model,
      'connection_method',v_router.connection_method,
      'gateway_required',p_method<>'legacy_local_app',
      'local_control_verified',false));
  return jsonb_build_object(
    'router_id',v_router.id,
    'status',v_router.status,
    'connection_method',v_router.connection_method,
    'registration_status','saved',
    'local_control_status',case when p_method='legacy_local_app' then 'not_configured' else 'pending_pairing' end,
    'pairing_expires_at',v_router.pairing_expires_at
  );
end;
$function$;
revoke all on function public.owner_register_router(uuid,text,text,text,text,text,text,text,text,text) from public,anon;
grant execute on function public.owner_register_router(uuid,text,text,text,text,text,text,text,text,text) to authenticated;
