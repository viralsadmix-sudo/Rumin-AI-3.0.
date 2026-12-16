<?php
// Rumin FAS bridge for a Linux/openNDS Universal Gateway.
// Keep /etc/rumin/router.env readable only by the FAS service account.
$envFile = '/etc/rumin/router.env';
if (!is_readable($envFile)) { http_response_code(503); exit('Rumin gateway is not configured.'); }
$env = parse_ini_file($envFile, false, INI_SCANNER_RAW);
$gateway = rtrim($env['RUMIN_GATEWAY_URL'] ?? '', '/');
$token = $env['RUMIN_ROUTER_TOKEN'] ?? '';
$portal = $env['RUMIN_CUSTOMER_PORTAL_URL'] ?? '';
if (!$gateway || !str_starts_with($gateway, 'https://') || strlen($token) < 32 ||
    !$portal || !str_starts_with($portal, 'https://') || filter_var($portal, FILTER_VALIDATE_URL) === false) {
    http_response_code(503); exit('Rumin gateway configuration is incomplete.');
}

// openNDS FAS secure levels 1/4 pass a base64-encoded "fas" query parameter.
// Never use fas_secure_enabled=0: it exposes the client token in clear text.
$encoded = str_replace(' ', '+', (string)($_GET['fas'] ?? ''));
$decoded = $encoded !== '' ? base64_decode($encoded, true) : false;
if ($decoded === false) { http_response_code(400); exit('Invalid openNDS FAS context.'); }

$fields = [];
parse_str(str_replace(',', '&', $decoded), $fields);
$mac = strtolower((string)($fields['clientmac'] ?? $fields['client_mac'] ?? ''));
$ip = (string)($fields['clientip'] ?? $fields['client_ip'] ?? '');
if (!preg_match('/^([0-9a-f]{2}:){5}[0-9a-f]{2}$/', $mac)) {
    http_response_code(400); exit('Client MAC was not supplied by openNDS.');
}
if ($ip !== '' && filter_var($ip, FILTER_VALIDATE_IP) === false) {
    http_response_code(400); exit('Invalid client IP.');
}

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
if ($http !== 200 || empty($data['context']) || !is_string($data['context'])) {
    http_response_code(502); exit('Rumin could not create a secure portal session.');
}

$separator = str_contains($portal, '?') ? '&' : '?';
$target = $portal.$separator.'ctx='.rawurlencode($data['context']);
header('Cache-Control: no-store, no-cache, must-revalidate');
header('Location: '.$target, true, 302);
exit;
