-- A Super Admin must never create a Business Owner tenant, even through direct Data API inserts.
drop policy if exists businesses_insert_owner on public.businesses;
create policy businesses_insert_owner on public.businesses
for insert to authenticated
with check (
  owner_user_id = (select auth.uid())
  and status = 'pending'
  and not private.is_platform_admin()
);
