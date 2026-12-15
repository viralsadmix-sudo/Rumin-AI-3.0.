-- A Super Admin account must never create a Business Owner tenant, even through direct Data API inserts.
create or replace function private.is_platform_admin_account()
returns boolean language sql stable security definer set search_path=''
as $function$
  select exists (
    select 1 from public.profiles
    where id=(select auth.uid()) and role='platform_admin'
  );
$function$;
revoke all on function private.is_platform_admin_account() from public,anon;
grant execute on function private.is_platform_admin_account() to authenticated;

drop policy if exists businesses_insert_owner on public.businesses;
create policy businesses_insert_owner on public.businesses
for insert to authenticated
with check (
  owner_user_id = (select auth.uid())
  and status = 'pending'
  and not private.is_platform_admin_account()
);
