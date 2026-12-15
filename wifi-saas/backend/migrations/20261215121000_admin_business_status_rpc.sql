create or replace function public.admin_set_business_status(p_business_id uuid,p_status text)
returns jsonb language plpgsql security invoker set search_path to ''
as $function$
declare v_business public.businesses%rowtype;
begin
  if not private.is_platform_admin() then raise exception 'Platform admin MFA session required' using errcode='42501'; end if;
  if p_status not in ('pending','rejected','suspended') then raise exception 'Use the approval workflow to approve a business'; end if;
  select * into v_business from public.businesses where id=p_business_id for update;
  if not found then raise exception 'Business not found'; end if;
  update public.businesses set status=p_status where id=p_business_id;
  update public.business_licenses set status='revoked' where business_id=p_business_id and status='active';
  return jsonb_build_object('business_id',v_business.id,'business_name',v_business.name,'status',p_status);
end;
$function$;
revoke all on function public.admin_set_business_status(uuid,text) from public,anon;
grant execute on function public.admin_set_business_status(uuid,text) to authenticated;
