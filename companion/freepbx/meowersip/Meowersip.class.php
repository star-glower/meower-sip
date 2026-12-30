<?php
// SPDX-License-Identifier: AGPL-3.0-only
namespace FreePBX\modules;

/**
 * The Meower SIP page: every server feature of the app as a switch.
 *
 * The features themselves are the dialplan files in dialplan/ and the two scripts in web/.
 * What is switched on is read from where it takes effect (the Asterisk database, the
 * extension, the route, the key files), so features set up by hand show up here as well.
 */
class Meowersip extends \FreePBX_Helpers implements \BMO {
	private const BEGIN = '; Meower SIP: begin. Managed by the Meower SIP module, do not edit.';
	private const END = '; Meower SIP: end.';
	private const FILES = ['meower-wake.conf', 'meower-live.conf', 'meower-screen.conf'];
	private const SCRIPTS = ['meower-directory.php', 'meower-voicemail.php'];
	/** Per-extension alert settings and the Asterisk database family each one lives in. */
	private const ALERT = [
		'url' => 'meower-push', 'level' => 'meower-push-level', 'text' => 'meower-push-text',
		'missed' => 'meower-push-missed', 'live' => 'meower-live-text',
	];
	private const FAMILIES = [
		'meower-push', 'meower-push-level', 'meower-push-text', 'meower-push-missed',
		'meower-live', 'meower-live-text', 'meower-screen-allow', 'meower-screen-prompt', 'meower-call',
	];

	private $freepbx;
	private $db;
	private $astman;

	public function __construct($freepbx = null) {
		parent::__construct($freepbx);
		$this->freepbx = $freepbx ?: \FreePBX::create();
		$this->db = $this->freepbx->Database;
		$this->astman = $this->freepbx->astman;
	}

	// ---- Install and remove ----

	public function install() {
		$known = $this->getConfig('askButton');
		$this->installFiles($known === false || (bool) $known);
		if ($known === false) {
			$this->setConfig('askButton', 1);
		}
		needreload();
	}

	/** Puts everything back the way it was before the module. */
	public function uninstall() {
		foreach ($this->extensions() as $extension) {
			$ext = $extension['ext'];
			if ($extension['alerts']) {
				$this->setAlerts($ext, false);
			}
			if ($extension['live']) {
				$this->setLive($ext, false);
			}
		}
		foreach ($this->routes() as $route) {
			if ($route['asks'] !== '') {
				$this->setRoute($route['did'], $route['cid'], '');
			}
		}
		$this->writeInclude(null);
		$etc = $this->etc();
		foreach (self::FILES as $file) {
			@unlink("$etc/meower/$file");
		}
		@rmdir("$etc/meower");
		foreach (self::SCRIPTS as $file) {
			@unlink($this->web() . "/$file");
		}
		@rmdir($this->web());
		@unlink($this->directoryKeyFile());
		@unlink($this->voicemailKeyFile());
		foreach (self::FAMILIES as $family) {
			$this->astman->database_deltree($family);
		}
		needreload();
	}

	public function backup() {}
	public function restore($backup) {}
	public function doConfigPageInit($page) {}

	private function installFiles(bool $askButton): void {
		$etc = $this->etc();
		$this->folder("$etc/meower");
		foreach (self::FILES as $file) {
			$this->write("$etc/meower/$file", (string) file_get_contents(__DIR__ . "/dialplan/$file"));
		}
		$this->folder($this->web());
		foreach (self::SCRIPTS as $file) {
			$this->write($this->web() . "/$file", (string) file_get_contents(__DIR__ . "/web/$file"));
		}
		$this->writeInclude($askButton);
	}

	/** Our lines in extensions_custom.conf, replacing those of an earlier set-up by hand. null removes them. */
	private function writeInclude(?bool $askButton): void {
		$file = $this->etc() . '/extensions_custom.conf';
		$text = is_file($file) ? file_get_contents($file) : '';
		if ($text === false) {
			throw new \Exception(sprintf(_('Cannot read %s'), $file));
		}
		$block = '/^' . preg_quote(self::BEGIN, '/') . '$.*?^' . preg_quote(self::END, '/') . '$\R?/ms';
		$text = preg_replace([
			$block,
			'/^#include meower\/meower-(wake|live|screen)\.conf[ \t]*(\R|\z)/m',
			'/^include[ \t]*=>[ \t]*meower-ask[ \t]*(\R|\z)/m',
		], '', $text);
		if ($askButton !== null) {
			// Each included file starts its own section, so nothing above or below is affected.
			$lines = [self::BEGIN];
			foreach (self::FILES as $name) {
				$lines[] = "#include meower/$name";
			}
			if ($askButton) {
				$lines[] = '[from-internal-custom]';
				$lines[] = 'include => meower-ask';
			}
			$lines[] = self::END;
			$text = ($text === '' ? '' : rtrim($text, "\r\n") . "\n") . implode("\n", $lines) . "\n";
		}
		$this->write($file, $text);
	}

	private function folder(string $path): void {
		if (!is_dir($path) && !@mkdir($path, 0755, true)) {
			throw new \Exception(sprintf(_('Cannot create %s'), $path));
		}
		$this->own($path);
	}

	/** Replaces a file in one step, so Asterisk and Apache never read half of it. */
	private function write(string $path, string $contents, int $mode = 0644): void {
		$new = $path . '.meower-new';
		@unlink($new);
		if (@file_put_contents($new, '') === false) {
			throw new \Exception(sprintf(_('Cannot write %s. Run "fwconsole chown" and try again.'), $path));
		}
		chmod($new, $mode);
		if (@file_put_contents($new, $contents) !== strlen($contents) || !$this->own($new) || !@rename($new, $path)) {
			@unlink($new);
			throw new \Exception(sprintf(_('Cannot write %s. Run "fwconsole chown" and try again.'), $path));
		}
	}

	/** Installing from the command line runs as root; the web page and Asterisk do not. */
	private function own(string $path): bool {
		if (posix_geteuid() !== 0) {
			return true;
		}
		return chown($path, $this->freepbx->Config->get('AMPASTERISKWEBUSER'))
			&& chgrp($path, $this->freepbx->Config->get('AMPASTERISKWEBGROUP'));
	}

	private function etc(): string { return rtrim($this->freepbx->Config->get('ASTETCDIR'), '/'); }
	private function web(): string { return rtrim($this->freepbx->Config->get('AMPWEBROOT'), '/') . '/meower'; }
	private function directoryKeyFile(): string { return $this->etc() . '/meower-directory.key'; }
	private function voicemailKeyFile(): string { return $this->etc() . '/meower-voicemail.keys'; }

	// ---- Keys ----

	private function directoryKey(): string {
		$file = $this->directoryKeyFile();
		$key = is_readable($file) ? trim((string) file_get_contents($file)) : '';
		return strlen($key) >= 32 ? $key : '';
	}

	/** @return array<string, string> mailbox => key */
	private function voicemailKeys(): array {
		$file = $this->voicemailKeyFile();
		$keys = [];
		foreach (is_readable($file) ? file($file, FILE_IGNORE_NEW_LINES | FILE_SKIP_EMPTY_LINES) : [] as $line) {
			[$box, $key] = array_pad(explode(':', trim($line), 2), 2, '');
			if (strlen($key) >= 32 && !isset($keys[$box])) {
				$keys[$box] = $key;
			}
		}
		return $keys;
	}

	private function newKey(): string { return bin2hex(random_bytes(24)); }

	private function setDirectory(bool $on): void {
		if ($on) {
			$this->write($this->directoryKeyFile(), $this->newKey() . "\n", 0600);
		} else {
			@unlink($this->directoryKeyFile());
		}
	}

	private function setVoicemailList(string $ext, bool $on): void {
		$keys = $this->voicemailKeys();
		unset($keys[$ext]);
		if ($on) {
			$keys[$ext] = $this->newKey();
		}
		$lines = '';
		foreach ($keys as $box => $key) {
			$lines .= "$box:$key\n";
		}
		$this->write($this->voicemailKeyFile(), $lines, 0600);
	}

	// ---- What is switched on ----

	/** @return array<string, string> key without the family => value */
	private function family(string $family): array {
		$found = [];
		foreach ($this->astman->database_show($family) ?: [] as $key => $value) {
			$found[substr($key, strlen($family) + 2)] = $value;
		}
		return $found;
	}

	public function extensions(): array {
		$devices = [];
		foreach ($this->db->query('SELECT id, tech, dial FROM devices')->fetchAll(\PDO::FETCH_ASSOC) as $device) {
			$devices[$device['id']] = $device;
		}
		$alerts = [];
		foreach (self::ALERT as $name => $family) {
			$alerts[$name] = $this->family($family);
		}
		$prompts = $this->family('meower-screen-prompt');
		$keys = $this->voicemailKeys();
		$connected = $this->connected();

		$list = [];
		$users = $this->db->query('SELECT extension, name, voicemail, noanswer_dest, chanunavail_dest FROM users')
			->fetchAll(\PDO::FETCH_ASSOC);
		foreach ($users as $user) {
			$ext = (string) $user['extension'];
			// The app speaks PJSIP, and the dialplan and scripts expect plain numbers.
			if (!ctype_digit($ext) || strtolower($devices[$ext]['tech'] ?? '') !== 'pjsip') {
				continue;
			}
			$hasVoicemail = !in_array($user['voicemail'], ['', 'novm', 'disabled', null], true);
			$alert = [];
			foreach (self::ALERT as $name => $family) {
				$alert[$name] = $alerts[$name][$ext] ?? '';
			}
			$list[] = [
				'ext' => $ext,
				'name' => (string) $user['name'],
				'connected' => $connected[$ext] ?? 0,
				'hasVoicemail' => $hasVoicemail,
				'list' => isset($keys[$ext]),
				'live' => $user['noanswer_dest'] === "meower-live,$ext,1",
				'alerts' => $devices[$ext]['dial'] === "Local/$ext@meower-wake",
				'alert' => $alert,
				'prompt' => $prompts[$ext] ?? '',
			];
		}
		usort($list, fn($a, $b) => strnatcmp($a['ext'], $b['ext']));
		return $list;
	}

	/** @return array<string, int> extension => number of phones signed in */
	private function connected(): array {
		$count = [];
		foreach ($this->family('registrar/contact') as $contact) {
			$endpoint = json_decode($contact, true)['endpoint'] ?? '';
			if ($endpoint !== '') {
				$count[$endpoint] = ($count[$endpoint] ?? 0) + 1;
			}
		}
		return $count;
	}

	private function routes(): array {
		$routes = [];
		foreach ($this->freepbx->Core->getAllDIDs() as $route) {
			$routes[] = [
				'did' => (string) $route['extension'],
				'cid' => (string) $route['cidnum'],
				'name' => (string) $route['description'],
				'asks' => preg_match('/^meower-screen,(\d+),1$/', (string) $route['destination'], $match) ? $match[1] : '',
			];
		}
		return $routes;
	}

	public function destinations(): array {
		$list = [];
		foreach ($this->extensions() as $extension) {
			$who = trim($extension['ext'] . ' ' . $extension['name']);
			$list["meower-screen,{$extension['ext']},1"] = sprintf(_('Ask reason, then ring %s'), $who);
			if ($extension['hasVoicemail']) {
				$list["meower-live,{$extension['ext']},1"] = sprintf(_('Live Voicemail of %s'), $who);
			}
		}
		return $list;
	}

	/** How phones reach this server, encrypted first. */
	private function transports(): array {
		$found = [];
		foreach ($this->freepbx->Sipsettings->getBinds(true)['pjsip'] ?? [] as $ports) {
			foreach (is_array($ports) ? $ports : [] as $protocol => $port) {
				if (in_array($protocol, ['tls', 'tcp', 'udp'], true)) {
					$found[$protocol] = (int) $port;
				}
			}
		}
		return array_filter([
			'tls' => $found['tls'] ?? 0, 'udp' => $found['udp'] ?? 0, 'tcp' => $found['tcp'] ?? 0,
		]);
	}

	private function recordings(): array {
		if (!$this->freepbx->Modules->checkStatus('recordings')) {
			return [];
		}
		$list = [];
		foreach ($this->freepbx->Recordings->getAllRecordings(false) ?: [] as $recording) {
			$list[] = ['file' => $recording['filename'], 'name' => $recording['displayname']];
		}
		return $list;
	}

	private function state(): array {
		$allowed = array_map('strval', array_keys($this->family('meower-screen-allow')));
		return [
			'host' => (string) $this->getConfig('host'),
			'transports' => $this->transports(),
			'extensions' => $this->extensions(),
			'directory' => $this->directoryKey() !== '',
			'askButton' => (bool) $this->getConfig('askButton'),
			'prompt' => $this->family('meower-screen-prompt')['all'] ?? '',
			'recordings' => $this->recordings(),
			'routes' => $this->routes(),
			'allowed' => $allowed,
			'reload' => (bool) check_reload_needed(),
		];
	}

	// ---- Switching ----

	/** Sends calls for a phone that is not connected through its alert first. */
	private function setAlerts(string $ext, bool $on): void {
		$row = $this->one('SELECT dial, hint_override FROM devices WHERE id = ?', [$ext]);
		$ours = "Local/$ext@meower-wake";
		if ($on && $row['dial'] !== $ours) {
			$this->setConfig('dial', $row, "ext-$ext");
			// The busy lamps of other phones keep following the real phone.
			$dial = $ours;
			$hint = $row['hint_override'] ?: $row['dial'];
		} elseif (!$on && $row['dial'] === $ours) {
			$before = $this->getConfig('dial', "ext-$ext");
			$dial = $before['dial'] ?? "PJSIP/$ext";
			$hint = is_array($before) ? $before['hint_override'] : null;
			$this->setConfig('dial', false, "ext-$ext");
		} else {
			return;
		}
		$this->run('UPDATE devices SET dial = ?, hint_override = ? WHERE id = ?', [$dial, $hint, $ext]);
		$this->astman->database_put('DEVICE', "$ext/dial", $dial);
		needreload();
	}

	/** Sends unanswered calls to Live Voicemail, and remembers where they went before. */
	private function setLive(string $ext, bool $on): void {
		$row = $this->one('SELECT noanswer_dest, chanunavail_dest FROM users WHERE extension = ?', [$ext]);
		$ours = "meower-live,$ext,1";
		if ($on) {
			if ($row['noanswer_dest'] === $ours && $row['chanunavail_dest'] === $ours) {
				return;
			}
			$this->setConfig('destinations', array_map(fn($d) => $d === $ours ? '' : (string) $d, $row), "ext-$ext");
			$new = [$ours, $ours];
			$this->astman->database_put('meower-live', $ext, '1');
		} else {
			$before = $this->getConfig('destinations', "ext-$ext");
			$new = [];
			foreach (['noanswer_dest', 'chanunavail_dest'] as $field) {
				$new[] = $row[$field] === $ours ? ($before[$field] ?? '') : $row[$field];
			}
			$this->setConfig('destinations', false, "ext-$ext");
			$this->astman->database_del('meower-live', $ext);
		}
		$this->run('UPDATE users SET noanswer_dest = ?, chanunavail_dest = ? WHERE extension = ?', [...$new, $ext]);
		needreload();
	}

	/** Asks every caller on an outside line. An empty extension gives the route its old destination back. */
	private function setRoute(string $did, string $cid, string $ext): void {
		$route = $this->freepbx->Core->getDID($did, $cid);
		if (!$route) {
			throw new \Exception(_('This inbound route no longer exists. Reload the page.'));
		}
		$id = 'route-' . md5("$did/$cid");
		$isOurs = str_starts_with((string) $route['destination'], 'meower-screen,');
		if ($ext !== '') {
			if (!$isOurs) {
				$this->setConfig('destination', $route['destination'], $id);
			}
			$new = "meower-screen,$ext,1";
		} elseif ($isOurs) {
			$before = $this->getConfig('destination', $id);
			$ringing = explode(',', $route['destination'])[1];
			// Set up by hand, so the old destination is unknown: ring the same phone directly.
			$new = $before ?: "from-did-direct,$ringing,1";
			$this->setConfig('destination', false, $id);
		} else {
			return;
		}
		$this->run('UPDATE incoming SET destination = ? WHERE extension = ? AND cidnum = ?', [$new, $did, $cid]);
		needreload();
	}

	private function one(string $sql, array $values): array {
		$row = $this->run($sql, $values)->fetch(\PDO::FETCH_ASSOC);
		if (!$row) {
			throw new \Exception(_('This extension no longer exists. Reload the page.'));
		}
		return $row;
	}

	private function run(string $sql, array $values): \PDOStatement {
		$statement = $this->db->prepare($sql);
		$statement->execute($values);
		return $statement;
	}

	// ---- The page ----

	public function showPage() {
		$languages = ['de' => 'de', 'ru' => 'ru', 'ro' => 'ro'];
		$language = $languages[substr((string) ($_COOKIE['lang'] ?? ''), 0, 2)] ?? 'en';
		return '<div class="container-fluid"><div id="meowersip" data-lang="' . $language . '"></div></div>';
	}

	public function ajaxRequest($req, &$setting) {
		$reading = ['state', 'check'];
		$changing = ['host', 'directory', 'list', 'live', 'alerts', 'testAlert', 'askButton', 'prompt', 'route', 'allowed', 'setup'];
		return in_array($req, $reading, true)
			|| (in_array($req, $changing, true) && ($_SERVER['REQUEST_METHOD'] ?? '') === 'POST');
	}

	public function ajaxHandler() {
		try {
			$command = $_REQUEST['command'];
			if ($command === 'state') {
				return ['ok' => true, 'state' => $this->state()];
			}
			if ($command === 'check') {
				return ['ok' => true, 'checks' => $this->checks()];
			}
			$input = json_decode((string) ($_POST['data'] ?? ''), true);
			$extra = $this->change($command, is_array($input) ? $input : []);
			return ['ok' => true, 'state' => $this->state()] + $extra;
		} catch (\Throwable $error) {
			freepbx_log(FPBX_LOG_ERROR, 'meowersip: ' . $error->getMessage());
			return ['ok' => false, 'error' => $error->getMessage()];
		}
	}

	private function change(string $command, array $in): array {
		$on = !empty($in['on']);
		$text = fn(string $name): string => trim((string) (is_scalar($in[$name] ?? '') ? $in[$name] ?? '' : ''));

		switch ($command) {
			case 'host':
				$host = $text('host');
				if ($host !== '' && !$this->isHost($host)) {
					throw new \Exception(_('Enter a server name such as pbx.example.org, or an IP address.'));
				}
				$this->setConfig('host', $host);
				return [];
			case 'directory':
				$this->setDirectory($on);
				return [];
			case 'list':
				$this->setVoicemailList($this->extension($text('ext'), $on), $on);
				return [];
			case 'live':
				$this->setLive($this->extension($text('ext'), $on), $on);
				return [];
			case 'alerts':
				return $this->changeAlerts($this->extension($text('ext')), $on, $text);
			case 'testAlert':
				return ['sent' => $this->sendTest($this->alertAddress($text('url')), $text('level'))];
			case 'askButton':
				$this->setConfig('askButton', $on ? 1 : 0);
				$this->writeInclude($on);
				needreload();
				return [];
			case 'prompt':
				$file = $text('file');
				if ($file === '') {
					$this->astman->database_del('meower-screen-prompt', 'all');
				} elseif (in_array($file, array_column($this->recordings(), 'file'), true)) {
					$this->astman->database_put('meower-screen-prompt', 'all', $file);
				} else {
					throw new \Exception(_('This recording no longer exists. Reload the page.'));
				}
				return [];
			case 'route':
				$ext = $text('ext');
				$this->setRoute($text('did'), $text('cid'), $ext === '' ? '' : $this->extension($ext));
				return [];
			case 'allowed':
				$this->setAllowed((array) ($in['numbers'] ?? []));
				return [];
			case 'setup':
				return ['setup' => $this->setupLink($this->extension($text('ext')))];
		}
		throw new \Exception('Unknown command');
	}

	private function changeAlerts(string $ext, bool $on, callable $text): array {
		if ($on) {
			$values = [
				'url' => $this->alertAddress($text('url')),
				'level' => $text('level') === 'critical' ? 'critical' : '',
				'text' => $this->wording($text('text')),
				'missed' => $this->wording($text('missed')),
				'live' => $this->wording($text('live')),
			];
			foreach (self::ALERT as $name => $family) {
				if ($values[$name] === '') {
					$this->astman->database_del($family, $ext);
				} else {
					$this->astman->database_put($family, $ext, $values[$name]);
				}
			}
		} else {
			$this->astman->database_del('meower-push', $ext);
		}
		$this->setAlerts($ext, $on);
		return [];
	}

	private function setAllowed(array $numbers): void {
		$clean = [];
		foreach ($numbers as $number) {
			$number = is_scalar($number) ? preg_replace('/[\s()\/.-]/', '', (string) $number) : '';
			if ($number === '') {
				continue;
			}
			if (!preg_match('/^\+?[0-9]{2,20}$/D', $number)) {
				throw new \Exception(sprintf(_('"%s" is not a phone number.'), $number));
			}
			$clean[$number] = true;
		}
		$this->astman->database_deltree('meower-screen-allow');
		foreach (array_keys($clean) as $number) {
			$this->astman->database_put('meower-screen-allow', (string) $number, '1');
		}
	}

	/** Only extensions shown on the page. Switching off also works for one that has since lost its mailbox. */
	private function extension(string $ext, bool $needsVoicemail = false): string {
		foreach ($this->extensions() as $known) {
			if ($known['ext'] === $ext) {
				if ($needsVoicemail && !$known['hasVoicemail']) {
					throw new \Exception(sprintf(_('Switch on voicemail for %s first (Applications, Extensions).'), $ext));
				}
				return $ext;
			}
		}
		throw new \Exception(_('This extension no longer exists. Reload the page.'));
	}

	private function isHost(string $host): bool {
		return filter_var($host, FILTER_VALIDATE_IP) !== false
			|| filter_var($host, FILTER_VALIDATE_DOMAIN, FILTER_FLAG_HOSTNAME) !== false;
	}

	/** The address ends up inside a dialplan function, so only harmless characters may pass. */
	private function alertAddress(string $url): string {
		$url = rtrim($url, '/');
		if (!preg_match('~^https?://[A-Za-z0-9.\-\[\]:]+(/[A-Za-z0-9_\-./]*)?/[A-Za-z0-9]{8,64}$~D', $url)) {
			throw new \Exception(_('Copy the address Bark shows, up to and including the key: https://pbx.example.org:8090/AbCdEf123'));
		}
		return $url;
	}

	private function wording(string $text): string {
		return mb_substr(trim(preg_replace('/[\x00-\x1f"\\\\$\[\]{}]/u', '', $text)), 0, 80);
	}

	private function sendTest(string $url, string $level): bool {
		$request = curl_init($url);
		curl_setopt_array($request, [
			CURLOPT_POSTFIELDS => http_build_query([
				'title' => 'Meower SIP', 'body' => _('This is a test alert.'), 'group' => 'Meower',
				'level' => $level === 'critical' ? 'critical' : 'timeSensitive', 'url' => 'meower://wake',
			]),
			CURLOPT_RETURNTRANSFER => true, CURLOPT_CONNECTTIMEOUT => 5, CURLOPT_TIMEOUT => 10,
			CURLOPT_PROTOCOLS => CURLPROTO_HTTP | CURLPROTO_HTTPS,
		]);
		curl_exec($request);
		$status = curl_getinfo($request, CURLINFO_RESPONSE_CODE);
		$error = curl_error($request);
		if ($status !== 200) {
			throw new \Exception(sprintf(_('The alert server did not accept it: %s'), $error ?: "HTTP $status"));
		}
		return true;
	}

	/** Everything the app needs, as a link it opens. It contains the extension's password. */
	private function setupLink(string $ext): array {
		$host = (string) $this->getConfig('host');
		if ($host === '') {
			throw new \Exception(_('Enter the server name first, at the top of the page.'));
		}
		$transports = $this->transports();
		if (!$transports) {
			throw new \Exception(_('No PJSIP transport is switched on (Settings, Asterisk SIP Settings).'));
		}
		$device = $this->freepbx->Core->getDevice($ext);
		if (empty($device['secret'])) {
			throw new \Exception(_('This extension has no secret.'));
		}
		$transport = array_key_first($transports);
		$fields = [
			'v' => 1, 'server' => $host, 'port' => $transports[$transport], 'transport' => $transport,
			'extension' => $ext, 'secret' => $device['secret'],
			'directory' => $this->directoryKey(), 'voicemail' => $this->voicemailKeys()[$ext] ?? '',
		];
		return [
			'link' => 'meower://setup?' . http_build_query(array_filter($fields, fn($v) => $v !== ''), '', '&', PHP_QUERY_RFC3986),
			'host' => $host, 'port' => $transports[$transport], 'transport' => $transport,
		];
	}

	// ---- Checks ----

	private function console(string $command): string {
		$answer = $this->astman->send_request('Command', ['Command' => $command]);
		return (string) ($answer['data'] ?? '');
	}

	/** Each check: what it is about, whether it is fine ("ok", "warn", "bad"), and details for the page to word. */
	private function checks(): array {
		$transports = $this->transports();
		$checks = [['id' => 'transport', 'result' => isset($transports['tls']) ? 'ok' : ($transports ? 'warn' : 'bad'),
			'detail' => implode(', ', array_map(fn($t, $p) => strtoupper($t) . " $p", array_keys($transports), $transports))]];

		$loaded = true;
		foreach (['meower-wake', 'meower-live', 'meower-screen'] as $context) {
			$loaded = $loaded && str_contains($this->console("dialplan show $context"), "'$context'");
		}
		$checks[] = ['id' => 'dialplan', 'result' => $loaded ? 'ok' : 'bad', 'detail' => ''];

		if ($this->getConfig('askButton')) {
			$ready = str_contains($this->console('core show hints'), '*275@')
				&& str_contains($this->console('dialplan show *2751@from-internal'), 'meower-ask');
			$checks[] = ['id' => 'ask', 'result' => $ready ? 'ok' : 'bad', 'detail' => ''];
		}

		$missing = [];
		foreach (['CURL', 'PJSIP_DIAL_CONTACTS', 'STRREPLACE', 'STAT', 'CHANNELS'] as $function) {
			if (!str_contains($this->console("core show function $function"), $function . '(')) {
				$missing[] = $function;
			}
		}
		foreach (['Originate', 'ChanSpy', 'Bridge', 'Record', 'Read', 'VoiceMail'] as $application) {
			if (stripos($this->console("core show application $application"), "'$application'") === false
				&& stripos($this->console("core show application $application"), "$application(") === false) {
				$missing[] = $application;
			}
		}
		$checks[] = ['id' => 'modules', 'result' => $missing ? 'bad' : 'ok', 'detail' => implode(', ', $missing)];

		$host = (string) $this->getConfig('host');
		$key = $this->directoryKey();
		if ($host !== '' && $key !== '') {
			$checks[] = $this->checkWeb($host, $key);
		}
		return $checks;
	}

	/** Reads the directory the way a phone would, certificate included. */
	private function checkWeb(string $host, string $key): array {
		$name = str_contains($host, ':') ? "[$host]" : $host;
		$request = curl_init("https://$name/meower/meower-directory.php");
		curl_setopt_array($request, [
			CURLOPT_HTTPHEADER => ["X-Meower-Token: $key"],
			CURLOPT_RETURNTRANSFER => true, CURLOPT_CONNECTTIMEOUT => 5, CURLOPT_TIMEOUT => 10,
		]);
		$body = (string) curl_exec($request);
		$status = curl_getinfo($request, CURLINFO_RESPONSE_CODE);
		$code = curl_errno($request);
		if ($status === 200 && isset(json_decode($body, true)['users'])) {
			return ['id' => 'web', 'result' => 'ok', 'detail' => ''];
		}
		$isCertificate = in_array($code, [CURLE_SSL_CACERT, CURLE_SSL_PEER_CERTIFICATE, CURLE_SSL_CONNECT_ERROR, 60], true);
		return ['id' => $isCertificate ? 'certificate' : 'web', 'result' => 'bad',
			'detail' => $code ? curl_error($request) : "HTTP $status"];
	}
}
