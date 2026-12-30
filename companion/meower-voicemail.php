<?php
// SPDX-License-Identifier: AGPL-3.0-only
//
// Meower SIP voicemail list: lets the app show, play and delete one mailbox's messages.
// Copy it to /var/www/html/meower/ on the FreePBX server. The setup guide explains the rest.
//
// Each mailbox has its own key, so a key opens that one mailbox and nothing else.
// Keys are lines of "mailbox:key" in /etc/asterisk/meower-voicemail.keys.
//
//   GET  ?box=110                        the list
//   GET  ?box=110&folder=INBOX&audio=ID  the recording
//   POST ?box=110  action=heard|delete, folder=..., id=...

const MEOWER_FOLDERS = ['INBOX', 'Old'];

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

/** The key of this mailbox, or "" if it has none. */
function meower_key(string $file, string $box): string
{
    foreach (is_readable($file) ? file($file, FILE_IGNORE_NEW_LINES | FILE_SKIP_EMPTY_LINES) : [] as $line) {
        [$number, $key] = array_pad(explode(':', trim($line), 2), 2, '');
        if ($number === $box && strlen($key) >= 32) {
            return $key;
        }
    }
    return '';
}

/** The messages of one folder, each with the path of its files without the ending. */
function meower_messages(string $mailbox, string $folder): array
{
    $messages = [];
    foreach (glob("$mailbox/$folder/msg[0-9][0-9][0-9][0-9].txt") ?: [] as $file) {
        $fields = [];
        foreach (file($file, FILE_IGNORE_NEW_LINES) ?: [] as $line) {
            $parts = explode('=', $line, 2);
            if (count($parts) === 2) {
                $fields[$parts[0]] = $parts[1];
            }
        }
        if (empty($fields['msg_id'])) {
            continue;
        }
        // callerid is written as "Name" <number>
        $caller = $fields['callerid'] ?? '';
        $number = '';
        $name = '';
        if (preg_match('/^\s*(?:"(.*)"|([^<]*?))\s*<([^>]*)>\s*$/', $caller, $match)) {
            $name = trim($match[1] !== '' ? $match[1] : $match[2]);
            $number = $match[3];
        } else {
            $number = trim($caller);
        }
        $messages[] = [
            'id' => $fields['msg_id'],
            'folder' => $folder,
            'from' => $number,
            'name' => $name,
            'date' => (int) ($fields['origtime'] ?? 0),
            'seconds' => (int) ($fields['duration'] ?? 0),
            'path' => substr($file, 0, -4),
        ];
    }
    return $messages;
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

$meowerKeyFile = getenv('MEOWER_VOICEMAIL_KEYS') ?: '/etc/asterisk/meower-voicemail.keys';
if (!is_readable($meowerKeyFile)) {
    meower_reply(503, ['error' => 'not_set_up']);
}
$meowerBox = is_string($_GET['box'] ?? null) ? $_GET['box'] : '';
$meowerKey = preg_match('/^[0-9]{1,12}$/D', $meowerBox) ? meower_key($meowerKeyFile, $meowerBox) : '';
if ($meowerKey === '' || !hash_equals($meowerKey, (string) ($_SERVER['HTTP_X_MEOWER_TOKEN'] ?? ''))) {
    usleep(500000);
    meower_reply(401, ['error' => 'wrong_key']);
}

$meowerSpool = getenv('MEOWER_VOICEMAIL_DIR') ?: '/var/spool/asterisk/voicemail/default';
$meowerMailbox = "$meowerSpool/$meowerBox";
$meowerMethod = $_SERVER['REQUEST_METHOD'] ?? '';

/** One message by folder and id, found by reading the mailbox, never by building a path from input. */
function meower_find(string $mailbox, mixed $folder, mixed $id): array
{
    if (in_array($folder, MEOWER_FOLDERS, true) && is_string($id)) {
        foreach (meower_messages($mailbox, $folder) as $message) {
            if ($message['id'] === $id) {
                return $message;
            }
        }
    }
    meower_reply(404, ['error' => 'no_such_message']);
}

if ($meowerMethod === 'GET' && isset($_GET['audio'])) {
    $message = meower_find($meowerMailbox, $_GET['folder'] ?? null, $_GET['audio']);
    // Plain PCM first; "WAV" is the compressed kind FreePBX also writes.
    foreach (['.wav', '.WAV'] as $ending) {
        $file = $message['path'] . $ending;
        if (is_readable($file)) {
            header('Content-Type: audio/wav');
            header('Content-Length: ' . filesize($file));
            header('Cache-Control: no-store');
            header('X-Content-Type-Options: nosniff');
            readfile($file);
            exit;
        }
    }
    meower_reply(404, ['error' => 'no_recording']);
}

if ($meowerMethod === 'GET') {
    $list = array_merge(meower_messages($meowerMailbox, 'INBOX'), meower_messages($meowerMailbox, 'Old'));
    usort($list, fn($a, $b) => $b['date'] <=> $a['date']);
    foreach ($list as &$entry) {
        unset($entry['path']);
    }
    meower_reply(200, ['version' => 1, 'messages' => array_slice($list, 0, 200)]);
}

if ($meowerMethod !== 'POST') {
    meower_reply(405, ['error' => 'method_not_allowed']);
}

$meowerAction = $_POST['action'] ?? '';
if (!in_array($meowerAction, ['heard', 'delete'], true)) {
    meower_reply(400, ['error' => 'unknown_action']);
}
$meowerMessage = meower_find($meowerMailbox, $_POST['folder'] ?? null, $_POST['id'] ?? null);
if ($meowerAction === 'heard' && $meowerMessage['folder'] === 'Old') {
    meower_reply(200, ['ok' => true]);
}

// Asterisk itself moves and deletes, so that numbering and message lamps stay right.
// Anything FreePBX prints while loading must not end up in the answer.
ob_start();
try {
    $bootstrap_settings['freepbx_auth'] = false;
    if (!@include_once(getenv('FREEPBX_CONF') ?: '/etc/freepbx.conf')) {
        meower_reply(500, ['error' => 'freepbx_not_found']);
    }
    $request = [
        'Context' => basename($meowerSpool),
        'Mailbox' => $meowerBox,
        'Folder' => $meowerMessage['folder'],
        'ID' => $meowerMessage['id'],
    ];
    $result = $meowerAction === 'delete'
        ? $astman->send_request('VoicemailRemove', $request)
        : $astman->send_request('VoicemailMove', $request + ['ToFolder' => 'Old']);
} catch (\Throwable $error) {
    error_log('meower-voicemail: ' . $error->getMessage());
    meower_reply(500, ['error' => 'freepbx_failed']);
}

if (($result['Response'] ?? '') !== 'Success') {
    error_log('meower-voicemail: ' . ($result['Message'] ?? 'no answer from Asterisk'));
    meower_reply(500, ['error' => 'asterisk_refused']);
}
meower_reply(200, ['ok' => true]);
