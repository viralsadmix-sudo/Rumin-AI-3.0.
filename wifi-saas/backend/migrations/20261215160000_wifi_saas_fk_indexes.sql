-- Cover foreign keys used by tenant lookups, session cleanup and audit screens.
create index if not exists business_licenses_business_id_idx on public.business_licenses(business_id);
create index if not exists audit_logs_actor_user_id_idx on public.audit_logs(actor_user_id);
create index if not exists audit_logs_business_id_idx on public.audit_logs(business_id);
create index if not exists customer_requests_router_id_idx on public.customer_requests(router_id);
create index if not exists customer_requests_payment_method_id_idx on public.customer_requests(payment_method_id);
create index if not exists payment_records_request_id_idx on public.payment_records(request_id);
create index if not exists payment_records_verified_by_idx on public.payment_records(verified_by);
create index if not exists router_commands_business_id_idx on public.router_commands(business_id);
create index if not exists router_commands_session_id_idx on public.router_commands(session_id);
create index if not exists router_events_router_id_idx on public.router_events(router_id);
create index if not exists wifi_packages_business_id_idx on public.wifi_packages(business_id);
create index if not exists wifi_sessions_business_id_idx on public.wifi_sessions(business_id);
create index if not exists wifi_sessions_customer_user_id_idx on public.wifi_sessions(customer_user_id);
create index if not exists wifi_sessions_router_id_idx on public.wifi_sessions(router_id);
