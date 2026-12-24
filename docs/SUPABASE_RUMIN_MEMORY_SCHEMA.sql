-- Private, temporary Rumin Android memory store.
-- Payloads are encrypted on-device with AES-256-GCM before reaching Supabase.
-- The only client identity permitted by these policies is this app's anonymous Auth user.

create table if not exists public.rumin_app_memory (
    user_id uuid primary key references auth.users (id) on delete cascade,
    envelope jsonb not null,
    updated_at timestamptz not null default now(),
    constraint rumin_app_memory_envelope_format check (
        jsonb_typeof(envelope) = 'object'
        and envelope ->> 'format' = 'rumin-central-memory-encrypted'
        and envelope ->> 'version' = '1'
        and jsonb_typeof(envelope -> 'wrappedKey') = 'object'
        and jsonb_typeof(envelope -> 'iv') = 'string'
        and jsonb_typeof(envelope -> 'ciphertext') = 'string'
        and octet_length(envelope::text) <= 15 * 1024 * 1024
    )
);

alter table public.rumin_app_memory enable row level security;

-- Do not leave the default broad public-schema grants in place.
revoke all on table public.rumin_app_memory from anon, authenticated;
grant select, insert, update, delete on table public.rumin_app_memory to authenticated;

drop policy if exists "Rumin anonymous owner can read own memory" on public.rumin_app_memory;
create policy "Rumin anonymous owner can read own memory"
on public.rumin_app_memory for select
to authenticated
using (
    (select auth.uid()) = user_id
    and (select auth.jwt() ->> 'is_anonymous') = 'true'
);

drop policy if exists "Rumin anonymous owner can create own memory" on public.rumin_app_memory;
create policy "Rumin anonymous owner can create own memory"
on public.rumin_app_memory for insert
to authenticated
with check (
    (select auth.uid()) = user_id
    and (select auth.jwt() ->> 'is_anonymous') = 'true'
);

drop policy if exists "Rumin anonymous owner can update own memory" on public.rumin_app_memory;
create policy "Rumin anonymous owner can update own memory"
on public.rumin_app_memory for update
to authenticated
using (
    (select auth.uid()) = user_id
    and (select auth.jwt() ->> 'is_anonymous') = 'true'
)
with check (
    (select auth.uid()) = user_id
    and (select auth.jwt() ->> 'is_anonymous') = 'true'
);

drop policy if exists "Rumin anonymous owner can delete own memory" on public.rumin_app_memory;
create policy "Rumin anonymous owner can delete own memory"
on public.rumin_app_memory for delete
to authenticated
using (
    (select auth.uid()) = user_id
    and (select auth.jwt() ->> 'is_anonymous') = 'true'
);
