-- Follow-up router lifecycle controls added after the initial owner/router schema rollout.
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
revoke all on function public.owner_disable_router(uuid) from public,anon;
grant execute on function public.owner_disable_router(uuid) to authenticated;

create or replace function public.router_claim_commands(p_router_id uuid,p_limit integer default 10)
returns setof public.router_commands
language plpgsql security definer set search_path=''
as $function$
declare v_business_id uuid; v_router_status text;
begin
  if coalesce(auth.jwt() ->> 'role','') <> 'service_role' then raise exception 'Service role required' using errcode='42501'; end if;
  select business_id,status into v_business_id,v_router_status
  from public.business_routers where id=p_router_id and status in ('connected','disabled');
  if v_business_id is null then raise exception 'Paired router not found'; end if;
  if v_router_status='disabled' or not private.business_is_active(v_business_id) then
    update public.router_commands set status='expired',updated_at=now()
    where router_id=p_router_id and command_type='authorize' and status in ('pending','leased');
    update public.wifi_sessions set status='expired',provision_error='Business, license or router is inactive'
    where router_id=p_router_id and status='pending';
  end if;
  with expired as (
    select s.id,s.router_id,s.business_id,s.client_mac
    from public.wifi_sessions s
    where s.router_id=p_router_id and s.status='active'
      and (s.expires_at<=now() or not private.business_is_active(s.business_id))
    for update skip locked
  )
  insert into public.router_commands(router_id,business_id,session_id,command_type,payload,expires_at)
  select e.router_id,e.business_id,e.id,'revoke',
    jsonb_build_object('session_id',e.id,'client_mac',e.client_mac),'infinity'::timestamptz
  from expired e
  where not exists(
    select 1 from public.router_commands c where c.session_id=e.id
      and c.command_type='revoke' and c.status in ('pending','leased','acknowledged')
  );
  update public.wifi_sessions set status='expired'
  where router_id=p_router_id and status='active'
    and (expires_at<=now() or not private.business_is_active(business_id));
  return query
    with picked as (
      select c.id from public.router_commands c
      where c.router_id=p_router_id and c.expires_at>now()
        and ((v_router_status='connected' and private.business_is_active(v_business_id)) or c.command_type='revoke')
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
revoke all on function public.owner_test_router(uuid) from public,anon;
grant execute on function public.owner_test_router(uuid) to authenticated;

