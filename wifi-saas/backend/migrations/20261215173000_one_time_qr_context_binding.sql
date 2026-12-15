-- One-time, gateway-issued captive portal contexts.
-- A copied QR/URL must never authorize the device that scans it; the grant remains bound
-- to the client MAC observed by the gateway when the context was issued.
create table if not exists private.router_portal_contexts (
  nonce uuid primary key,
  router_id uuid not null references public.business_routers(id) on delete cascade,
  client_mac text not null check(client_mac ~* '^([0-9a-f]{2}:){5}[0-9a-f]{2}$'),
  client_ip inet,
  expires_at timestamptz not null,
  redeemed_at timestamptz,
  created_at timestamptz not null default now()
);
create index if not exists router_portal_contexts_expiry_idx
on private.router_portal_contexts(expires_at);
revoke all on private.router_portal_contexts from public,anon,authenticated,service_role;

create or replace function public.router_register_portal_context(
  p_nonce uuid,p_router_id uuid,p_client_mac text,p_client_ip inet,p_expires_at timestamptz
) returns void language plpgsql security definer set search_path=''
as $function$
begin
  if coalesce(auth.jwt()->>'role','') <> 'service_role' then
    raise exception 'Service role required' using errcode='42501';
  end if;
  if p_nonce is null or p_router_id is null or p_client_mac is null or p_client_mac !~* '^([0-9a-f]{2}:){5}[0-9a-f]{2}$'
     or p_expires_at <= now() or p_expires_at > now()+interval '15 minutes' then
    raise exception 'Invalid portal context registration';
  end if;
  if not exists(select 1 from public.business_routers r where r.id=p_router_id and r.status='connected') then
    raise exception 'Gateway is not connected';
  end if;
  insert into private.router_portal_contexts(nonce,router_id,client_mac,client_ip,expires_at)
  values(p_nonce,p_router_id,lower(p_client_mac),p_client_ip,p_expires_at);
end;
$function$;
revoke all on function public.router_register_portal_context(uuid,uuid,text,inet,timestamptz) from public,anon,authenticated;
grant execute on function public.router_register_portal_context(uuid,uuid,text,inet,timestamptz) to service_role;

create or replace function public.router_consume_portal_context(p_nonce uuid,p_router_id uuid,p_client_mac text)
returns jsonb language plpgsql security definer set search_path=''
as $function$
declare v_context private.router_portal_contexts%rowtype;
begin
  if coalesce(auth.jwt()->>'role','') <> 'service_role' then
    raise exception 'Service role required' using errcode='42501';
  end if;
  update private.router_portal_contexts
     set redeemed_at=now()
   where nonce=p_nonce and router_id=p_router_id and client_mac=lower(p_client_mac)
     and redeemed_at is null and expires_at>now()
   returning * into v_context;
  if not found then
    raise exception 'এই QR/Portal link মেয়াদোত্তীর্ণ অথবা ইতিমধ্যে ব্যবহার হয়েছে। নিজের Wi-Fi সংযোগ থেকে নতুন Portal link নিন।'
      using errcode='28000';
  end if;
  return jsonb_build_object(
    'router_id',v_context.router_id,
    'client_mac',v_context.client_mac,
    'client_ip',v_context.client_ip,
    'redeemed_at',v_context.redeemed_at
  );
end;
$function$;
revoke all on function public.router_consume_portal_context(uuid,uuid,text) from public,anon,authenticated;
grant execute on function public.router_consume_portal_context(uuid,uuid,text) to service_role;

-- Expired nonces are safe to remove; this function can be called by a scheduled maintenance job.
create or replace function public.router_cleanup_portal_contexts()
returns integer language plpgsql security definer set search_path=''
as $function$
declare v_deleted integer;
begin
  if coalesce(auth.jwt()->>'role','') <> 'service_role' then
    raise exception 'Service role required' using errcode='42501';
  end if;
  delete from private.router_portal_contexts where expires_at < now()-interval '1 day';
  get diagnostics v_deleted = row_count;
  return v_deleted;
end;
$function$;
revoke all on function public.router_cleanup_portal_contexts() from public,anon,authenticated;
grant execute on function public.router_cleanup_portal_contexts() to service_role;
