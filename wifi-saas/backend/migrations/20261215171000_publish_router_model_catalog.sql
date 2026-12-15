-- Published, centrally managed router model catalog.
-- Super Admin publishes approved owner submissions; authenticated owners can read the catalog.
create table if not exists public.router_model_catalog (
  id uuid primary key default gen_random_uuid(),
  brand text not null,
  model text not null,
  firmware_version text not null default '',
  photo_url text,
  source_submission_id uuid references public.router_model_submissions(id) on delete set null,
  verified_by uuid references auth.users(id) on delete set null,
  verified_at timestamptz not null default now(),
  created_at timestamptz not null default now(),
  constraint router_model_catalog_brand_model_unique unique(brand,model),
  constraint router_model_catalog_brand_len check(length(btrim(brand)) between 2 and 50),
  constraint router_model_catalog_model_len check(length(btrim(model)) between 2 and 120)
);
alter table public.router_model_catalog enable row level security;
revoke all on public.router_model_catalog from public,anon,authenticated;
grant select on public.router_model_catalog to authenticated;
grant insert,update,delete on public.router_model_catalog to authenticated;
create policy router_model_catalog_owner_read on public.router_model_catalog
for select to authenticated using (true);
create policy router_model_catalog_admin_insert on public.router_model_catalog
for insert to authenticated with check (private.is_platform_admin());
create policy router_model_catalog_admin_update on public.router_model_catalog
for update to authenticated using (private.is_platform_admin())
with check (private.is_platform_admin());
create policy router_model_catalog_admin_delete on public.router_model_catalog
for delete to authenticated using (private.is_platform_admin());
create index if not exists router_model_catalog_brand_model_idx
on public.router_model_catalog(brand,model);
