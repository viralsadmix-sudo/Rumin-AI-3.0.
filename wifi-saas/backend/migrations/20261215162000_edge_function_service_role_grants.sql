-- Service-role CRUD is required by the private Edge Function adapters.
-- The service-role key is never exposed to browser or Android clients.
grant select,insert,update,delete on table
  public.businesses,
  public.business_licenses,
  public.business_portal_settings,
  public.business_payment_methods,
  public.wifi_packages,
  public.duration_pricing,
  public.customer_requests,
  public.payment_records,
  public.wifi_sessions,
  public.business_routers,
  public.router_commands,
  public.router_events,
  public.portal_request_rate_limits
to service_role;

grant usage,select on all sequences in schema public to service_role;
