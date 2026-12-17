-- Allow a Business Owner to block one previously authorized customer device.
-- The gateway applies the revoke and ACKs; the session is not marked revoked before enforcement succeeds.
create or replace function public.owner_revoke_wifi_session(p_session_id uuid)
returns jsonb language plpgsql security definer set search_path=''
as $function$
declare
  v_session public.wifi_sessions%rowtype;
  v_router public.business_routers%rowtype;
  v_command public.router_commands%rowtype;
begin
  if auth.uid() is null then
    raise exception 'Authentication required' using errcode='42501';
  end if;

  select * into v_session
    from public.wifi_sessions
   where id=p_session_id
   for update;

  if not found
     or not private.owns_business(v_session.business_id)
     or not private.business_is_active(v_session.business_id) then
    raise exception 'Session not found or owner access denied' using errcode='42501';
  end if;

  if v_session.status <> 'active' then
    raise exception 'Only active device sessions can be blocked; pending devices have no internet access yet';
  end if;

  select * into v_router
    from public.business_routers
   where id=v_session.router_id
     and business_id=v_session.business_id
     and status in ('connected','offline','disabled')
   for update;

  if not found then
    raise exception 'Router record not found';
  end if;

  select * into v_command
    from public.router_commands
   where session_id=v_session.id
     and command_type='revoke'
     and status in ('pending','leased')
   order by created_at desc
   limit 1;

  if not found then
    insert into public.router_commands(router_id,business_id,session_id,command_type,payload,expires_at)
    values(
      v_router.id,
      v_session.business_id,
      v_session.id,
      'revoke',
      jsonb_build_object('session_id',v_session.id,'client_mac',v_session.client_mac,'reason','owner_blocked_device'),
      'infinity'::timestamptz
    )
    returning * into v_command;
  end if;

  insert into public.audit_logs(actor_user_id,business_id,action,target_type,target_id,details)
  values(auth.uid(),v_session.business_id,'wifi_device_block_queued','wifi_session',v_session.id::text,
    jsonb_build_object('router_id',v_router.id,'client_mac',v_session.client_mac,'router_command_id',v_command.id));

  return jsonb_build_object(
    'session_id',v_session.id,
    'router_command_id',v_command.id,
    'status','revoke_queued',
    'message','Device block queued; internet access is removed after the gateway ACKs.'
  );
end;
$function$;
revoke all on function public.owner_revoke_wifi_session(uuid) from public,anon;
grant execute on function public.owner_revoke_wifi_session(uuid) to authenticated;
