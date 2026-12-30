<?php
// SPDX-License-Identifier: AGPL-3.0-only
//
// Meower SIP phone directory: a read-only list of extensions and display names.
// Copy it to /var/www/html/meower/ on the FreePBX server. README.md explains the rest.
// It hands out nothing else: no passwords, no settings, and it cannot change anything.

function meower_reply(int $status, array $body): never
{
    while (ob_get_level() > 0) {
        ob_end_clean();
    }
    http_response_code($status);
    header('Content-Type: application/json; charset=utf-8');
    header('Cache-Control: no-store');
    header('X-Content-Type-Options: nosniff');
    echo json_encode($body, JSON_UNESCAPED_UNICODE | JSON_INVALID_UTF8_SUBSTITUTE);
    exit;
}

if (($_SERVER['REQUEST_METHOD'] ?? '') !== 'GET') {
    meower_reply(405, ['error' => 'method_not_allowed']);
}

// The key may cross the internet only inside HTTPS.
$meowerHttps = !empty($_SERVER['HTTPS']) && $_SERVER['HTTPS'] !== 'off';
$meowerLocal = filter_var(
    $_SERVER['REMOTE_ADDR'] ?? '',
    FILTER_VALIDATE_IP,
    FILTER_FLAG_NO_PRIV_RANGE | FILTER_FLAG_NO_RES_RANGE
) === false;
if (!$meowerHttps && !$meowerLocal) {
    meower_reply(400, ['error' => 'https_required']);
}

$meowerKeyFile = getenv('MEOWER_KEY_FILE') ?: '/etc/asterisk/meower-directory.key';
$meowerKey = is_readable($meowerKeyFile) ? trim((string) file_get_contents($meowerKeyFile)) : '';
if (strlen($meowerKey) < 32) {
    meower_reply(503, ['error' => 'not_set_up']);
}
if (!hash_equals($meowerKey, (string) ($_SERVER['HTTP_X_MEOWER_TOKEN'] ?? ''))) {
    meower_reply(401, ['error' => 'wrong_key']);
}

// Only now load FreePBX. Anything it prints must not end up in the answer.
ob_start();
try {
    $bootstrap_settings['freepbx_auth'] = false;
    if (!@include_once(getenv('FREEPBX_CONF') ?: '/etc/freepbx.conf')) {
        meower_reply(500, ['error' => 'freepbx_not_found']);
    }
    $meowerUsers = [];
    foreach (\FreePBX::Core()->getAllUsers() as $meowerUser) {
        $meowerUsers[] = [
            'extension' => (string) $meowerUser['extension'],
            'name' => trim((string) ($meowerUser['name'] ?? '')),
        ];
    }
} catch (\Throwable $error) {
    error_log('meower-directory: ' . $error->getMessage());
    meower_reply(500, ['error' => 'freepbx_failed']);
}

meower_reply(200, ['version' => 1, 'users' => $meowerUsers]);
