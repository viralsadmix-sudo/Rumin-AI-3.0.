-- Applied to the existing Rumin Supabase project on 2026-12-24.
-- Make the anonymous-user requirement restrictive so future permissive policies
-- cannot accidentally grant permanent authenticated users access to this table.

drop policy if exists "Rumin memory requires anonymous Auth" on public.rumin_app_memory;
create policy "Rumin memory requires anonymous Auth"
on public.rumin_app_memory
as restrictive
for all
to authenticated
using ((select auth.jwt() ->> 'is_anonymous') = 'true')
with check ((select auth.jwt() ->> 'is_anonymous') = 'true');
