-- Consolidate overlapping RLS policies without broadening tenant access.
-- Owner write operations remain active-license scoped; public reads expose only active catalog data.

drop policy if exists licenses_admin_manage on public.business_licenses;
create policy licenses_admin_insert on public.business_licenses
for insert to authenticated with check(private.is_platform_admin());
create policy licenses_admin_update on public.business_licenses
for update to authenticated using(private.is_platform_admin()) with check(private.is_platform_admin());
create policy licenses_admin_delete on public.business_licenses
for delete to authenticated using(private.is_platform_admin());

drop policy if exists business_payment_methods_admin_delete on public.business_payment_methods;
drop policy if exists business_payment_methods_owner_delete on public.business_payment_methods;
create policy business_payment_methods_owner_or_admin_delete on public.business_payment_methods
for delete to authenticated
using(private.is_platform_admin() or (private.owns_business(business_id) and private.business_is_active(business_id)));

drop policy if exists packages_owner_manage on public.wifi_packages;
drop policy if exists packages_read_active on public.wifi_packages;
create policy packages_select_active_or_owner on public.wifi_packages
for select to anon,authenticated
using(
  private.business_is_active(business_id)
  and (is_active or (auth.uid() is not null and private.owns_business(business_id)))
);
create policy packages_owner_insert on public.wifi_packages
for insert to authenticated
with check(private.owns_business(business_id) and private.business_is_active(business_id));
create policy packages_owner_update on public.wifi_packages
for update to authenticated
using(private.owns_business(business_id) and private.business_is_active(business_id))
with check(private.owns_business(business_id) and private.business_is_active(business_id));
create policy packages_owner_delete on public.wifi_packages
for delete to authenticated
using(private.owns_business(business_id) and private.business_is_active(business_id));

drop policy if exists pricing_owner_manage on public.duration_pricing;
drop policy if exists pricing_read_active on public.duration_pricing;
create policy pricing_select_active_or_owner on public.duration_pricing
for select to anon,authenticated
using(
  private.business_is_active(business_id)
  and (is_active or (auth.uid() is not null and private.owns_business(business_id)))
);
create policy pricing_owner_insert on public.duration_pricing
for insert to authenticated
with check(private.owns_business(business_id) and private.business_is_active(business_id));
create policy pricing_owner_update on public.duration_pricing
for update to authenticated
using(private.owns_business(business_id) and private.business_is_active(business_id))
with check(private.owns_business(business_id) and private.business_is_active(business_id));
create policy pricing_owner_delete on public.duration_pricing
for delete to authenticated
using(private.owns_business(business_id) and private.business_is_active(business_id));

-- Explicit service-only policy documents the intentionally private rate-limit table.
create policy portal_request_rate_limits_service_role on public.portal_request_rate_limits
for all to service_role using(true) with check(true);

comment on function public.owner_decide_access_request(uuid,text) is
'Intentional SECURITY DEFINER RPC: atomic tenant-checked payment verification and router-command enqueue. Requires authenticated owner of an active licensed business.';
comment on function public.owner_register_router(uuid,text,text,text,text,text,text,text,text,text) is
'Intentional SECURITY DEFINER RPC: tenant-checked router registration; stores only a SHA-256 pairing credential hash.';
comment on function public.router_claim_commands(uuid,integer) is
'Service-role-only SECURITY DEFINER RPC: atomically leases router commands and queues expiry/suspension revocations.';
