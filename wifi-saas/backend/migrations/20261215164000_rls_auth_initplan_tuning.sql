-- Cache auth.uid() once per statement in the public catalog policies.
drop policy if exists packages_select_active_or_owner on public.wifi_packages;
create policy packages_select_active_or_owner on public.wifi_packages
for select to anon,authenticated
using(
  private.business_is_active(business_id)
  and (is_active or ((select auth.uid()) is not null and private.owns_business(business_id)))
);

drop policy if exists pricing_select_active_or_owner on public.duration_pricing;
create policy pricing_select_active_or_owner on public.duration_pricing
for select to anon,authenticated
using(
  private.business_is_active(business_id)
  and (is_active or ((select auth.uid()) is not null and private.owns_business(business_id)))
);
