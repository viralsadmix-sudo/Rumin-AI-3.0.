-- Remove the duplicate catalog SELECT policy and harden owner router RPCs.
drop policy if exists router_model_catalog_admin_write on public.router_model_catalog;
create policy router_model_catalog_admin_insert on public.router_model_catalog
for insert to authenticated with check (private.is_platform_admin());
create policy router_model_catalog_admin_update on public.router_model_catalog
for update to authenticated using (private.is_platform_admin())
with check (private.is_platform_admin());
create policy router_model_catalog_admin_delete on public.router_model_catalog
for delete to authenticated using (private.is_platform_admin());

create or replace function public.owner_disable_router(p_router_id uuid)
returns jsonb language plpgsql security definer set search_path=''
as $function$
declare v_router public.business_routers%rowtype;
begin
  if auth.uid() is null then raise exception 'Authentication required' using errcode='42501'; end if;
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
  update public.wifi_sessions set status='expired',provision_error='Router disabled by Business Owner' where router_id=p_router_id and status='pending';
  update public.router_commands set status='expired',updated_at=now() where router_id=p_router_id and command_type='authorize' and status in ('pending','leased');
  update public.wifi_sessions set status='expired' where router_id=p_router_id and status='active';
  insert into public.router_events(router_id,business_id,event_type,details)
  values(p_router_id,v_router.business_id,'router_disabled','{}'::jsonb);
  return jsonb_build_object('router_id',p_router_id,'status','disabled','message','Revocation commands queued');
end;
$function$;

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

create or replace function public.owner_test_router(p_router_id uuid)
returns jsonb language plpgsql security definer set search_path=''
as $function$
declare v_router public.business_routers%rowtype; v_command public.router_commands%rowtype;
begin
  if auth.uid() is null then raise exception 'Authentication required' using errcode='42501'; end if;
  select * into v_router from public.business_routers where id=p_router_id for update;
  if not found or not private.owns_business(v_router.business_id) or not private.business_is_active(v_router.business_id) then
    raise exception 'Router not found or owner access denied' using errcode='42501';
  end if;
  if v_router.status<>'connected' then raise exception 'Router must be paired and connected before testing'; end if;
  insert into public.router_commands(router_id,business_id,command_type,payload)
  values(v_router.id,v_router.business_id,'test',jsonb_build_object('requested_by',auth.uid()))
  returning * into v_command;
  insert into public.router_events(router_id,business_id,event_type,details)
  values(v_router.id,v_router.business_id,'router_test_queued',jsonb_build_object('command_id',v_command.id));
  return jsonb_build_object('router_id',v_router.id,'command_id',v_command.id,'status','queued');
end;
$function$;

comment on function public.owner_disable_router(uuid) is
'Intentional SECURITY DEFINER RPC: requires authenticated owner of an active licensed tenant; revocation is queued for gateway ACK.';
comment on function public.owner_retry_router_session(uuid) is
'Intentional SECURITY DEFINER RPC: requires authenticated owner of an active licensed tenant and queues one retry only.';
comment on function public.owner_test_router(uuid) is
'Intentional SECURITY DEFINER RPC: requires authenticated owner of an active licensed tenant and queues a test command.';
comment on function public.admin_review_router_model(uuid,text) is
'Intentional SECURITY DEFINER RPC: requires Super Admin profile and AAL2 before publishing router models.';
