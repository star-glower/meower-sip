<?php
// SPDX-License-Identifier: AGPL-3.0-only
//
// Switches every feature on and off on a real FreePBX and checks what changed.
// For a TEST server only: it needs extensions 110 (with voicemail) and 200 (without), and an
// inbound route for 4930123456. Run as root or asterisk, with the module installed:
//   php companion/freepbx/test.php
$bootstrap_settings['freepbx_auth'] = false;
include '/etc/freepbx.conf';

$module = \FreePBX::Meowersip();
$tables = \FreePBX::Database();
$asterisk = \FreePBX::create()->astman;
$failed = 0;

function check(string $what, bool $ok): void {
	global $failed;
	echo $ok ? 'ok:   ' : 'FAIL: ', $what, "\n";
	$failed += $ok ? 0 : 1;
}
function send(string $command, array $data = []): array {
	global $module;
	$_REQUEST['command'] = $command;
	$_POST['data'] = json_encode($data);
	return $module->ajaxHandler();
}
function row(string $sql): array {
	global $tables;
	return $tables->query($sql)->fetch(\PDO::FETCH_ASSOC) ?: [];
}
function extension(array $answer, string $ext): array {
	return array_column($answer['state']['extensions'], null, 'ext')[$ext];
}

$deviceBefore = row("SELECT dial, hint_override FROM devices WHERE id = '110'");
$userBefore = row("SELECT noanswer_dest, chanunavail_dest FROM users WHERE extension = '110'");
$routeBefore = row("SELECT destination FROM incoming WHERE extension = '4930123456'");

check('a server name with a path is refused', !send('host', ['host' => 'pbx.example.org/x'])['ok']);
check('a server name with a space is refused', !send('host', ['host' => 'a b'])['ok']);
check('a server name is kept', send('host', ['host' => 'pbx.example.org'])['state']['host'] === 'pbx.example.org');

check('directory on', send('directory', ['on' => true])['state']['directory']);
check('the key is private', (fileperms('/etc/asterisk/meower-directory.key') & 0777) === 0600);

$answer = send('list', ['ext' => '110', 'on' => true]);
check('voicemail list on', extension($answer, '110')['list'] && !extension($answer, '200')['list']);
check('voicemail list needs a mailbox', !send('list', ['ext' => '200', 'on' => true])['ok']);
check('an unknown extension is refused', !send('list', ['ext' => '999', 'on' => true])['ok']);
check('an extension cannot smuggle in a line', !send('list', ['ext' => "110\n111", 'on' => true])['ok']);

$url = 'https://pbx.example.org:8090/AbCdEf123';
foreach (['', 'javascript:alert(1)', 'https://pbx/${SHELL(id)}', 'https://pbx.example.org:8090/a,b', "$url,title=x"] as $bad) {
	check("alert address refused: '$bad'", !send('alerts', ['ext' => '110', 'on' => true, 'url' => $bad])['ok']);
}
$answer = send('alerts', ['ext' => '110', 'on' => true, 'url' => "$url/", 'level' => 'critical', 'text' => 'Zum "Annehmen" ${tippen}', 'missed' => '', 'live' => '']);
check('alerts on', $answer['ok'] && extension($answer, '110')['alerts']);
check('the address is saved', $asterisk->database_get('meower-push', '110') === $url);
check('dangerous characters are dropped from texts', $asterisk->database_get('meower-push-text', '110') === 'Zum Annehmen tippen');
check('calls go through the alert', $asterisk->database_get('DEVICE', '110/dial') === 'Local/110@meower-wake');
check('busy lamps follow the phone', row("SELECT hint_override h FROM devices WHERE id = '110'")['h'] === $deviceBefore['dial']);
send('alerts', ['ext' => '110', 'on' => true, 'url' => $url]);

$answer = send('live', ['ext' => '110', 'on' => true]);
check('live voicemail on', extension($answer, '110')['live']);
send('live', ['ext' => '110', 'on' => true]);

$answer = send('route', ['did' => '4930123456', 'cid' => '', 'ext' => '110']);
check('asking on an outside line', $answer['state']['routes'][0]['asks'] === '110');
$answer = send('route', ['did' => '4930123456', 'cid' => '', 'ext' => '200']);
check('asking for another extension', $answer['state']['routes'][0]['asks'] === '200');
check('an unknown route is refused', !send('route', ['did' => 'x', 'cid' => '', 'ext' => '110'])['ok']);

check('allowed numbers', send('allowed', ['numbers' => ['+49 30 123-456', '', '0301234']])['state']['allowed'] === ['+4930123456', '0301234']);
check('a bad allowed number changes nothing', !send('allowed', ['numbers' => ['rm -rf']])['ok']
	&& send('state')['state']['allowed'] === ['+4930123456', '0301234']);

$setup = send('setup', ['ext' => '110'])['setup'];
parse_str(parse_url($setup['link'], PHP_URL_QUERY), $fields);
check('setup code', $fields['server'] === 'pbx.example.org' && $fields['extension'] === '110'
	&& strlen($fields['secret']) >= 8 && strlen($fields['directory']) === 48 && strlen($fields['voicemail']) === 48);

exec('fwconsole reload 2>&1', $out, $code);
check('FreePBX accepts the configuration', $code === 0 && !preg_grep('/bad destination|error/i', $out));
foreach (send('check')['checks'] as $one) {
	echo "      check {$one['id']}: {$one['result']} {$one['detail']}\n";
	if (in_array($one['id'], ['dialplan', 'ask', 'modules'], true)) {
		check("check {$one['id']}", $one['result'] === 'ok');
	}
}

send('alerts', ['ext' => '110', 'on' => false]);
send('live', ['ext' => '110', 'on' => false]);
send('route', ['did' => '4930123456', 'cid' => '', 'ext' => '']);
send('list', ['ext' => '110', 'on' => false]);
send('directory', ['on' => false]);
send('allowed', ['numbers' => []]);
$device = row("SELECT dial, hint_override FROM devices WHERE id = '110'");
check('alerts off restores the extension', $device['dial'] === $deviceBefore['dial'] && (string) $device['hint_override'] === (string) $deviceBefore['hint_override']);
check('and the live value', $asterisk->database_get('DEVICE', '110/dial') === $deviceBefore['dial']);
check('live voicemail off restores the destinations', row("SELECT noanswer_dest, chanunavail_dest FROM users WHERE extension = '110'") == $userBefore);
check('the route has its old destination back', row("SELECT destination FROM incoming WHERE extension = '4930123456'") == $routeBefore);
$answer = send('state');
check('everything is off', !$answer['state']['directory'] && !extension($answer, '110')['list'] && !$answer['state']['allowed']);

echo $failed ? "$failed failed\n" : "module: ok\n";
exit($failed ? 1 : 0);
