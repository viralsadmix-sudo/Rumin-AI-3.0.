# Rumin Wi-Fi SaaS — MikroTik RouterOS 7 one-time pairing
# Run manually once after registering the router in the Business Owner dashboard.
# Replace the secret. Keep it private and use HTTPS certificate validation.
:global ruminApi "https://jzhrngxneitdbzqtxbdn.supabase.co/functions/v1/wifi-router-gateway";
:global ruminToken "PASTE_ONE_TIME_PAIRING_SECRET_HERE";
:local pairPayload {"action"="pair";"agent"="mikrotik-routeros7"};
:local pairBody [:serialize to=json value=$pairPayload options=json.no-string-conversion];
:local headers ("Content-Type:application/json,Authorization: Bearer " . $ruminToken);
:local result [/tool fetch url=$ruminApi http-method=post check-certificate=yes http-header-field=$headers http-data=$pairBody output=user as-value];
:log info ("Rumin pair result: " . ($result->"data"));
