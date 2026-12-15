# Rumin Wi-Fi SaaS — MikroTik RouterOS 7 command poller
# Requires global ruminApi and ruminToken set by the one-time pairing script.
# Add this body as a RouterOS script and schedule it every 15–30 seconds.
:global ruminApi;
:global ruminToken;
:local headers ("Content-Type:application/json,Authorization: Bearer " . $ruminToken);
:local heartbeatPayload {"action"="heartbeat"};
:local heartbeatBody [:serialize to=json value=$heartbeatPayload options=json.no-string-conversion];
/tool fetch url=$ruminApi http-method=post check-certificate=yes http-header-field=$headers http-data=$heartbeatBody output=none;
:local pollPayload {"action"="poll";"limit"=10};
:local pollBody [:serialize to=json value=$pollPayload options=json.no-string-conversion];
:local pollResult [/tool fetch url=$ruminApi http-method=post check-certificate=yes http-header-field=$headers http-data=$pollBody output=user as-value];
:local parsed [:deserialize from=json value=($pollResult->"data")];
:foreach cmd in=($parsed->"commands") do={
  :local commandId ($cmd->"id");
  :local kind ($cmd->"command_type");
  :local payload ($cmd->"payload");
  :local mac ($payload->"client_mac");
  :local sessionId ($payload->"session_id");
  :local success true;
  :local err "";
  :local comment ("RUMIN-" . $sessionId);
  :if ($kind="authorize") do={
    :if ([:len $mac] < 17) do={:set success false; :set err "invalid MAC"} else={
      :if ([:len [/ip hotspot ip-binding find where comment=$comment]]=0) do={
        :do {/ip hotspot ip-binding add mac-address=$mac type=bypassed comment=$comment} on-error={:set success false; :set err "hotspot ip-binding add failed"};
      }
    }
  }
  :if ($kind="test") do={:if ([:len [/ip hotspot find where disabled=no]]=0) do={:set success false; :set err "no enabled Hotspot server"}}
  :if ($kind="revoke") do={
    :do {/ip hotspot ip-binding remove [find where comment=$comment]} on-error={:set success false; :set err "hotspot ip-binding remove failed"};
  }
  :local ackPayload {"action"="ack";"command_id"=$commandId;"success"=$success;"result"={"error"=$err}};
  :local ackBody [:serialize to=json value=$ackPayload options=json.no-string-conversion];
  :do {/tool fetch url=$ruminApi http-method=post check-certificate=yes http-header-field=$headers http-data=$ackBody output=none} on-error={:log error "Rumin command ACK failed"};
}
