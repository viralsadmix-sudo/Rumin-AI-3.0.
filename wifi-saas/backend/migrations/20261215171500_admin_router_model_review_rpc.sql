create or replace function public.admin_review_router_model(p_submission_id uuid,p_decision text)
returns jsonb language plpgsql security definer set search_path=''
as $function$
declare v_submission public.router_model_submissions%rowtype; v_status text;
begin
  if auth.uid() is null or not private.is_platform_admin() then
    raise exception 'Super Admin access required' using errcode='42501';
  end if;
  if p_decision not in ('approve','reject') then raise exception 'Decision must be approve or reject'; end if;
  select * into v_submission from public.router_model_submissions where id=p_submission_id for update;
  if not found then raise exception 'Router model submission not found'; end if;
  if v_submission.status <> 'pending' then raise exception 'Submission has already been reviewed'; end if;
  v_status:=case when p_decision='approve' then 'approved' else 'rejected' end;
  update public.router_model_submissions
    set status=v_status,reviewed_by=auth.uid(),reviewed_at=now()
    where id=p_submission_id;
  if p_decision='approve' then
    insert into public.router_model_catalog(brand,model,firmware_version,photo_url,source_submission_id,verified_by,verified_at)
    values(v_submission.brand,v_submission.model,v_submission.firmware_version,v_submission.photo_url,v_submission.id,auth.uid(),now())
    on conflict(brand,model) do update set
      firmware_version=excluded.firmware_version,
      photo_url=coalesce(excluded.photo_url,public.router_model_catalog.photo_url),
      source_submission_id=excluded.source_submission_id,
      verified_by=excluded.verified_by,
      verified_at=now();
  end if;
  return jsonb_build_object('submission_id',p_submission_id,'status',v_status,'catalog_published',p_decision='approve');
end;
$function$;
revoke all on function public.admin_review_router_model(uuid,text) from public,anon;
grant execute on function public.admin_review_router_model(uuid,text) to authenticated;
