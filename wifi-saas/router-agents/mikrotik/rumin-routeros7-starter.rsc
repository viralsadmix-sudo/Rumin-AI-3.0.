# Rumin Wi-Fi SaaS — RouterOS 7 adapter starter
# Review and adapt to the exact RouterOS 7.x build and Hotspot configuration before enabling.
# The token is a secret. Use a dedicated RouterOS user with minimum required script/fetch/hotspot permissions.
:global ruminApi "https://jzhrngxneitdbzqtxbdn.supabase.co/functions/v1/wifi-router-gateway";
:global ruminToken "PASTE_ONE_TIME_PAIRING_SECRET_HERE";

# Pair once. Owner Dashboard must have created this Router record first.
:local pairBody "{\\"action\\":\\"pair\\",\\"agent\\":\\"mikrotik-routeros7\\"}";
:local pairResult [/tool fetch url=$ruminApi http-method=post check-certificate=yes http-header-field=("Content-Type:application/json,Authorization: Bearer " . $ruminToken) http-data=$pairBody output=user as-value];
:log info ("Rumin pair response: " . ($pairResult->"data"));

# Create a second script from this body and schedule it every 15–30 seconds.
# Commands are leased server-side; ACK only after the local Hotspot change succeeds.
:local heartbeatBody "{\\"action\\":\\"heartbeat\\"}";\n/tool fetch url=$ruminApi http-method=post check-certificate=yes http-header-field=("Content-Type:application/json,Authorization: Bearer " . $ruminToken) http-data=$heartbeatBody output=none;\n:local pollBody "{\\"action\\":\\"poll\\",\\"limit\\":\\"10\\"}";
:local pollResult [/tool fetch url=$ruminApi http-method=post check-certificate=yes http-header-field=("Content-Type:application/json,Authorization: Bearer " . $ruminToken) http-data=$pollBody output=user as-value];
:local parsed [:deserialize from=json value=($pollResult->"data")];
:foreach cmd in=($parsed->"commands") do={
  :local commandId ($cmd->"id");
  :local kind ($cmd->"command_type");
  :local payload ($cmd->"payload");
  :local mac ($payload->"client_mac");
  :local sessionId ($payload->"session_id");
  :local success true;
  :local err "";
  :if ($kind="authorize") do={
    :if ([:len $mac] < 17) do={:set success false; :set err "invalid MAC"} else={
      :local comment ("RUMIN-" . $sessionId);
      :if ([:len [/ip hotspot ip-binding find where comment=$comment]]=0) do={
        :do {/ip hotspot ip-binding add mac-address=$mac type=bypassed comment=$comment} on-error={:set success false; :set err "hotspot ip-binding add failed"};
      }
    }
  }
  :if ($kind="revoke") do={
    :local comment ("RUMIN-" . $sessionId);
    :do {/ip hotspot ip-binding remove [find where comment=$comment]} on-error={:set success false; :set err "hotspot ip-binding remove failed"};
  }
  :local ackObject {"action"="ack";"command_id"=$commandId;"success"=$success;"result"={"error"=$err}};\n  :local ackBody [:serialize to=json value=$ackObject options=json.no-string-conversion];
  :do {/tool fetch url=$ruminApi http-method=post check-certificate=yes http-header-field=("Content-Type:application/json,Authorization: Bearer " . $ruminToken) http-data=$ackBody output=none} on-error={:log error "Rumin command ACK failed"};
}
