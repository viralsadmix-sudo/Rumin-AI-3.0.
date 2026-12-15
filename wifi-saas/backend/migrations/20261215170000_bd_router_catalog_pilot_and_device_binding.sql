-- Bangladesh-first router model submissions, pilot capacity guard and single-client session binding.
-- Apply after 20261215150000_owner_router_workflows.sql.
-- This is source migration only; it is not deployed to Supabase by this commit.

create table if not exists public.wifi_platform_settings (
  singleton boolean primary key default true check (singleton),
  pilot_mode boolean not null default true,
  pilot_gateway_limit integer not null default 3 check (pilot_gateway_limit between 1 and 100),
  updated_at timestamptz not null default now()
);
insert into public.wifi_platform_settings(singleton,pilot_mode,pilot_gateway_limit)
values(true,true,3)
on conflict(singleton) do nothing;
alter table public.wifi_platform_settings enable row level security;
revoke all on public.wifi_platform_settings from public,anon,authenticated;
grant select,update on public.wifi_platform_settings to authenticated;
create policy wifi_platform_settings_admin_read on public.wifi_platform_settings
for select to authenticated using (private.is_platform_admin());
create policy wifi_platform_settings_admin_update on public.wifi_platform_settings
for update to authenticated using (private.is_platform_admin())
with check (private.is_platform_admin());

create or replace function private.enforce_wifi_pilot_gateway_limit()
returns trigger language plpgsql security definer set search_path=''
as $function$
declare v_settings public.wifi_platform_settings%rowtype; v_count integer;
begin
  if new.status='disabled' then return new; end if;
  if tg_op='UPDATE' and old.status <> 'disabled' then return new; end if;
  perform pg_advisory_xact_lock(hashtext('rumin_wifi_pilot_gateway_cap'));
  select * into v_settings from public.wifi_platform_settings where singleton=true;
  if coalesce(v_settings.pilot_mode,false) then
    select count(*) into v_count from public.business_routers
    where status in ('pending_pairing','connected','offline');
    if v_count >= v_settings.pilot_gateway_limit then
      raise exception 'Rumin Wi-Fi pilot is limited to % gateways. Super Admin must expand or end pilot mode before adding another gateway.',v_settings.pilot_gateway_limit
        using errcode='54000';
    end if;
  end if;
  return new;
end;
$function$;
drop trigger if exists wifi_pilot_gateway_limit on public.business_routers;
create trigger wifi_pilot_gateway_limit
before insert or update of status on public.business_routers
for each row execute function private.enforce_wifi_pilot_gateway_limit();

-- A signed captive-portal context is bound to the gateway-observed client MAC.
-- Do not create multiple pending/active grants for the same physical client on one gateway.
create unique index if not exists wifi_sessions_one_live_client_per_router_uidx
on public.wifi_sessions(router_id,lower(client_mac))
where router_id is not null and client_mac is not null and status in ('pending','active');

create table if not exists public.router_model_submissions (
  id uuid primary key default gen_random_uuid(),
  business_id uuid not null references public.businesses(id) on delete cascade,
  submitted_by uuid not null references auth.users(id) on delete cascade,
  brand text not null,
  model text not null,
  firmware_version text not null default '',
  photo_url text,
  notes text not null default '',
  status text not null default 'pending' check(status in ('pending','approved','rejected')),
  reviewed_by uuid references auth.users(id) on delete set null,
  reviewed_at timestamptz,
  created_at timestamptz not null default now(),
  constraint router_model_submission_brand_len check(length(btrim(brand)) between 2 and 50),
  constraint router_model_submission_model_len check(length(btrim(model)) between 2 and 120),
  constraint router_model_submission_notes_len check(length(notes)<=1000)
);
create index if not exists router_model_submissions_status_created_idx
on public.router_model_submissions(status,created_at desc);
create index if not exists router_model_submissions_business_created_idx
on public.router_model_submissions(business_id,created_at desc);
alter table public.router_model_submissions enable row level security;
revoke all on public.router_model_submissions from public,anon,authenticated;
grant select,insert,update on public.router_model_submissions to authenticated;
create policy router_model_submissions_read on public.router_model_submissions
for select to authenticated
using (private.owns_business(business_id) or private.is_platform_admin());
create policy router_model_submissions_owner_insert on public.router_model_submissions
for insert to authenticated
with check (
  submitted_by=(select auth.uid())
  and status='pending'
  and reviewed_by is null
  and reviewed_at is null
  and private.owns_business(business_id)
  and private.business_is_active(business_id)
);
create policy router_model_submissions_admin_review on public.router_model_submissions
for update to authenticated
using (private.is_platform_admin())
with check (private.is_platform_admin());

-- Publicly readable model photos; only an authenticated owner of the matching business
-- may upload beneath that business UUID folder. Use a random filename, never a customer photo.
insert into storage.buckets(id,name,public,file_size_limit,allowed_mime_types)
values('router-model-photos','router-model-photos',true,5242880,array['image/jpeg','image/png','image/webp'])
on conflict(id) do update set public=true,file_size_limit=5242880,allowed_mime_types=array['image/jpeg','image/png','image/webp'];
drop policy if exists router_model_photos_owner_upload on storage.objects;
create policy router_model_photos_owner_upload on storage.objects
for insert to authenticated
with check (
  bucket_id='router-model-photos'
  and array_length(storage.foldername(name),1)>=1
  and (storage.foldername(name))[1] ~* '^[0-9a-f-]{36}$'
  and private.owns_business(((storage.foldername(name))[1])::uuid)
  and private.business_is_active(((storage.foldername(name))[1])::uuid)
);
drop policy if exists router_model_photos_owner_delete on storage.objects;
create policy router_model_photos_owner_delete on storage.objects
for delete to authenticated
using (
  bucket_id='router-model-photos'
  and (storage.foldername(name))[1] ~* '^[0-9a-f-]{36}$'
  and private.owns_business(((storage.foldername(name))[1])::uuid)
);
drop policy if exists router_model_photos_public_read on storage.objects;
create policy router_model_photos_public_read on storage.objects
for select to public using (bucket_id='router-model-photos');
