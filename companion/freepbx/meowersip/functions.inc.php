<?php
// SPDX-License-Identifier: AGPL-3.0-only
if (!defined('FREEPBX_IS_AUTH')) { die('No direct script access allowed'); }

/** Offers Live Voicemail and Ask Reason wherever FreePBX lets you choose a destination. */
function meowersip_destinations() {
	$list = [];
	foreach (\FreePBX::Meowersip()->destinations() as $destination => $description) {
		$list[] = ['destination' => $destination, 'description' => $description, 'category' => 'Meower SIP', 'id' => 'meowersip'];
	}
	return $list ?: null;
}

/** Tells FreePBX that these destinations are real, so it does not report them as broken. */
function meowersip_getdestinfo($dest) {
	$known = \FreePBX::Meowersip()->destinations();
	if (!isset($known[$dest])) {
		return false;
	}
	return ['description' => 'Meower SIP: ' . $known[$dest], 'edit_url' => 'config.php?display=meowersip'];
}
