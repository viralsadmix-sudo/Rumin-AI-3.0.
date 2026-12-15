<?php
// Local openNDS FAS bridge. Configure openNDS fas_secure_enabled=4 and a private faskey.
// Keep this file and /etc/rumin/router.env readable only by the web service account.
$envFile = '/etc/rumin/router.env';
if (!is_readable($envFile)) { http_response_code(503); exit('Rumin gateway is not configured.'); }
$env = parse_ini_file($envFile, false, INI_SCANNER_RAW);
$gateway = rtrim($env['RUMIN_GATEWAY_URL'] ?? '', '/');
$token = $env['RUMIN_ROUTER_TOKEN'] ?? '';
$portal = $env['RUMIN_CUSTOMER_PORTAL_URL'] ?? '';
if (!$gateway || strlen($token) < 32 || !$portal) { http_response_code(503); exit('Rumin gateway configuration is incomplete.'); }

// Secure FAS levels 1/4 pass a base64-encoded "fas" field. Never use level 0.
$encoded = $_GET['fas'] ?? '';
$decoded = $encoded ? base64_decode($encoded, true) : false;
if ($decoded === false) { http_response_code(400); exit('Invalid openNDS FAS context.'); }
$mac = '';
$ip = '';
if (preg_match('/(?:^|,\\s*)clientmac=([0-9a-f:]{17})(?:,|$)/i', $decoded, $m)) $mac = strtolower($m[1]);
if (preg_match('/(?:^|,\\s*)clientip=([0-9a-f:.]+)(?:,|$)/i', $decoded, $m)) $ip = $m[1];
if (!$mac) { http_response_code(400); exit('Client MAC was not supplied by openNDS.'); }

$payload = json_encode(['action'=>'issue_portal_context','client_mac'=>$mac,'client_ip'=>$ip], JSON_UNESCAPED_SLASHES);
$ch = curl_init($gateway);
curl_setopt_array($ch, [
  CURLOPT_POST => true, CURLOPT_RETURNTRANSFER => true, CURLOPT_CONNECTTIMEOUT => 5, CURLOPT_TIMEOUT => 12,
  CURLOPT_HTTPHEADER => ['Authorization: Bearer '.$token, 'Content-Type: application/json'],
  CURLOPT_POSTFIELDS => $payload,
]);
$response = curl_exec($ch);
$http = curl_getinfo($ch, CURLINFO_HTTP_CODE);
curl_close($ch);
$data = $response ? json_decode($response, true) : null;
if ($http !== 200 || empty($data['context'])) { http_response_code(502); exit('Rumin could not create a secure portal session.'); }
$target = $portal.'?ctx='.rawurlencode($data['context']);
header('Cache-Control: no-store, no-cache, must-revalidate');
header('Location: '.$target, true, 302);
exit;
