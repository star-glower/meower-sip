<?php
// SPDX-License-Identifier: AGPL-3.0-only
//
// Sets up Meower SIP from the command line, with the same switches as its page in FreePBX.
// Meant for the prompts in the README. Run as root, with the module installed:
//
//   php setup.php status                        what is on, and what is missing. Changes nothing.
//   php setup.php host pbx.example.org          the name phones use to reach this server
//   php setup.php directory on|off              company directory
//   php setup.php ask on|off                    the "Ask reason for calling" button
//   php setup.php list 110 on|off               voicemail list of an extension
//   php setup.php live 110 on|off               Live Voicemail of an extension
//   php setup.php extension 110 "Anna Weber"    a new extension with voicemail; never touches an existing one
//   php setup.php encrypt 110                   encrypted voice for an existing extension, where its phone can
//   php setup.php tls pbx.example.org           switches TLS on, with this certificate of Certificate Management
//   php setup.php nat 203.0.113.5 192.168.1.0/24   the public address, and the networks behind the router
//
// "extension", "tls" and "nat" only add what is missing: what is already set up, they leave alone and say so.
// Nothing takes effect before "fwconsole reload"; tls and nat need "fwconsole restart", which ends calls.
// It never prints a password. A phone's code is on the page: Connectivity, Meower SIP, Set up phone.
$bootstrap_settings['freepbx_auth'] = false;
include '/etc/freepbx.conf';

function stop(string $why): never {
	fwrite(STDERR, "error: $why\n");
	exit(1);
}

function page(string $command, array $data = []): array {
	$_REQUEST['command'] = $command;
	$_POST['data'] = json_encode($data);
	$answer = \FreePBX::Meowersip()->ajaxHandler();
	return $answer['ok'] ? $answer : stop($answer['error']);
}

function isOn(string $word): bool {
	return match ($word) { 'on' => true, 'off' => false, default => stop('say "on" or "off"') };
}

function addExtension(string $number, string $name): void {
	if (!preg_match('/^[1-9]\d{1,9}$/', $number) || $name === '') {
		stop('needs a number and a name');
	}
	$core = \FreePBX::Core();
	if ($core->getDevice($number) || $core->getUser($number)) {
		stop("$number exists already and was left alone");
	}
	// It may also be a ring group, a queue or a conference.
	$used = \FreePBX::Extensions()->checkUsage($number);
	if ($used) {
		stop("$number is already used by " . implode(', ', array_keys($used)));
	}
	$answer = $core->processQuickCreate('pjsip', $number, [
		'name' => $name, 'outboundcid' => '', 'secret' => bin2hex(random_bytes(16)), 'max_contacts' => 3,
		// Encrypts the voice for phones that can, and still takes the others.
		'media_encryption' => 'sdes', 'media_encryption_optimistic' => 'yes',
		'vm' => 'yes', 'vmpwd' => (string) random_int(100000, 999999), 'email' => '',
	]);
	$answer['status'] ?: stop($answer['message'] ?? 'FreePBX refused it');
}

function encrypt(string $number): void {
	$device = \FreePBX::Core()->getDevice($number);
	if (($device['tech'] ?? '') !== 'pjsip') {
		stop("$number is not a PJSIP extension");
	}
	if (($device['media_encryption'] ?? 'no') !== 'no') {
		stop("$number has encryption set up already and was left alone");
	}
	$change = \FreePBX::Database()->prepare('REPLACE INTO sip (id, keyword, data, flags) VALUES (?, ?, ?, ?)');
	foreach (['media_encryption' => 'sdes', 'media_encryption_optimistic' => 'yes'] as $name => $value) {
		$flags = \FreePBX::Database()->prepare('SELECT flags FROM sip WHERE id = ? AND keyword = ?');
		$flags->execute([$number, $name]);
		$change->execute([$number, $name, $value, (int) $flags->fetchColumn()]);
	}
	needreload();
}

function enableTls(string $name): void {
	$settings = \FreePBX::Sipsettings();
	$binds = $settings->getConfig('binds') ?: [];
	if (in_array('on', $binds['tls'] ?? [], true)) {
		stop('TLS is on already and was left alone');
	}
	$found = null;
	foreach (\FreePBX::Certman()->getAllManagedCertificates() as $certificate) {
		if (in_array($name, [$certificate['basename'], (string) $certificate['cid']], true)) {
			$found = $certificate;
		}
	}
	$found ?: stop("no certificate \"$name\"; see: fwconsole certificates --list");
	$binds['tls']['0.0.0.0'] = 'on';
	$settings->setConfig('binds', $binds);
	if (!$settings->getConfig('tlsport-0.0.0.0')) {
		$settings->setConfig('tlsport-0.0.0.0', '5061');
	}
	$settings->setConfig('pjsipcertid', $found['cid']);
	// "Default" means TLS 1.0 to Asterisk, which phones of today refuse.
	$settings->setConfig('method', 'tlsv1_2');
	// Phones have no certificate of their own to show.
	$settings->setConfig('verify_client', 'no');
	needreload();
}

function setNat(string $address, array $networks): void {
	filter_var($address, FILTER_VALIDATE_IP) ?: stop('the public address is not an IP address');
	$list = [];
	foreach ($networks as $network) {
		if (!preg_match('~^([\d.]+)/(\d{1,2})$~', $network, $part) || !ip2long($part[1]) || $part[2] > 32) {
			stop("not a network: $network");
		}
		$list[] = ['net' => $part[1], 'mask' => $part[2]];
	}
	$list ?: stop('needs at least one network, such as 192.168.1.0/24');
	$settings = \FreePBX::Sipsettings();
	$now = $settings->getConfig('externip');
	if ($now && $now !== $address) {
		stop("the public address is set to $now already and was left alone");
	}
	if (array_filter(array_column($settings->getConfig('localnets') ?: [], 'net'))) {
		stop('local networks are set already and were left alone');
	}
	$settings->setConfig('externip', $address);
	$settings->setConfig('localnets', $list);
	needreload();
}

[, $command, $first, $second] = $argv + ['', '', '', ''];
if (!in_array($command, ['extension', 'encrypt', 'tls', 'nat'], true) && !\FreePBX::Modules()->checkStatus('meowersip')) {
	stop('the Meower SIP module is not installed');
}
match ($command) {
	'status' => null,
	'host' => page('host', ['host' => $first]),
	'directory' => page('directory', ['on' => isOn($first)]),
	'ask' => page('askButton', ['on' => isOn($first)]),
	'list' => page('list', ['ext' => $first, 'on' => isOn($second)]),
	'live' => page('live', ['ext' => $first, 'on' => isOn($second)]),
	'extension' => addExtension($first, $second),
	'encrypt' => encrypt($first),
	'tls' => enableTls($first),
	'nat' => setNat($first, array_slice($argv, 3)),
	default => stop('unknown command; the first lines of this file list them'),
};
if ($command === 'status') {
	$state = page('state')['state'];
	foreach ($state['extensions'] as &$extension) {
		// The address of an alert is as good as a key.
		$extension['alert'] = $extension['alert']['url'] === '' ? '' : 'set';
	}
	unset($extension);
	echo json_encode(
		['state' => $state, 'checks' => page('check')['checks']],
		JSON_PRETTY_PRINT | JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES,
	), "\n";
} else {
	echo "ok\n";
}
if (check_reload_needed()) {
	fwrite(STDERR, "note: not active yet, run: fwconsole reload\n");
}
