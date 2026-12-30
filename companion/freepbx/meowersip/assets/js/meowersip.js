// SPDX-License-Identifier: AGPL-3.0-only
// Draws the Meower SIP page from the server's state and sends every change straight away.
(function () {
	'use strict';

	var root, state, words;
	var filter = '';
	var checks = null;
	var guide = 'https://github.com/star-glower/meower-sip/blob/main/skills/meower-sip-setup/references/alerts.md';

	/** A text in the page's language, with {0}, {1}... filled in. */
	function t(key) {
		var text = words[key] || window.MeowerStrings.en[key] || key;
		var values = Array.prototype.slice.call(arguments, 1);
		return text.replace(/\{(\d)\}/g, function (_, index) { return values[index]; });
	}

	/** h('div', {class: 'x', onclick: f}, child, ...). Text is always inserted as text, never as HTML. */
	function h(tag, attributes) {
		var node = document.createElement(tag);
		Object.keys(attributes || {}).forEach(function (name) {
			var value = attributes[name];
			if (name.slice(0, 2) === 'on') { node.addEventListener(name.slice(2), value); }
			else if (name in node && typeof value === 'boolean') { node[name] = value; }
			else if (value !== null && value !== undefined && value !== false) { node.setAttribute(name, value); }
		});
		for (var i = 2; i < arguments.length; i++) {
			[].concat(arguments[i]).forEach(function (child) {
				if (child !== null && child !== undefined && child !== false) { node.append(child); }
			});
		}
		return node;
	}

	function toast(message, level) {
		if (window.fpbxToast) { window.fpbxToast(message, '', level || 'success'); }
	}

	function request(command, data) {
		var options = { credentials: 'same-origin' };
		if (data) {
			options.method = 'POST';
			options.body = new URLSearchParams({ data: JSON.stringify(data) });
		}
		return fetch('ajax.php?module=meowersip&command=' + command, options)
			.then(function (response) { return response.json(); })
			.then(function (answer) {
				if (!answer.ok) { throw new Error(typeof answer.error === 'string' ? answer.error : 'Error'); }
				if (answer.state) { take(answer.state); }
				return answer;
			});
	}

	function take(next) {
		state = next;
		if (window.toggle_reload_button) { window.toggle_reload_button(state.reload ? 'show' : 'hide'); }
	}

	/** Sends a change, then redraws. A refused change puts the old state back on screen. */
	function change(command, data, confirm) {
		return request(command, data).then(function (answer) {
			if (confirm) { toast(t('saved')); }
			draw();
			return answer;
		}, function (error) {
			toast(error.message, 'error');
			draw();
			throw error;
		});
	}

	function ignore() {}

	function toggle(label, on, attributes, changed) {
		var input = h('input', Object.assign({
			type: 'checkbox', role: 'switch', checked: on, 'aria-label': label,
			onchange: function () { input.disabled = true; changed(input.checked, input); },
		}, attributes));
		return h('label', { class: 'mw-switch', title: attributes.title }, input, h('span', {}));
	}

	function paw() {
		var span = h('span', { class: 'mw-paw', 'aria-hidden': 'true' });
		// A constant drawing, no outside data.
		span.innerHTML = '<svg viewBox="0 0 64 64"><ellipse cx="12.5" cy="29" rx="6" ry="8.4" transform="rotate(-20 12.5 29)"/>'
			+ '<ellipse cx="25" cy="15.5" rx="6.4" ry="9" transform="rotate(-6 25 15.5)"/><ellipse cx="39" cy="15.5" rx="6.4" ry="9" transform="rotate(6 39 15.5)"/>'
			+ '<ellipse cx="51.5" cy="29" rx="6" ry="8.4" transform="rotate(20 51.5 29)"/>'
			+ '<path d="M32 29c-8 0-17 10.5-17 18.5 0 5.5 4 8 8.2 8 3.5 0 5.600-1.700 8.800-1.700s5.300 1.700 8.800 1.700c4.200 0 8.200-2.500 8.200-8C49 39.500 40 29 32 29z"/></svg>';
		return span;
	}

	// ---- Sections ----

	function header() {
		var field = h('input', {
			id: 'mw-host', type: 'text', class: 'form-control', value: state.host, placeholder: 'pbx.example.org',
			autocomplete: 'off', spellcheck: 'false', 'aria-describedby': 'mw-host-hint',
		});
		return h('header', { class: 'mw-head' },
			paw(),
			h('div', { class: 'mw-title' }, h('h1', {}, 'Meower SIP'), h('p', {}, t('intro'))),
			h('form', {
				class: 'mw-host' + (state.host ? '' : ' mw-missing'),
				onsubmit: function (event) {
					event.preventDefault();
					change('host', { host: field.value }, true).catch(ignore);
				},
			},
			h('label', { for: 'mw-host' }, t('host')),
			h('div', { class: 'mw-row' }, field, h('button', { type: 'submit', class: 'btn btn-default' }, t('save'))),
			h('small', { id: 'mw-host-hint' }, t('hostHint'))));
	}

	function phones() {
		var section = h('section', {}, h('div', { class: 'mw-section' }, h('h2', {}, t('phones')),
			state.extensions.length > 8 && h('input', {
				type: 'search', class: 'form-control mw-find', placeholder: t('find'), 'aria-label': t('find'), value: filter,
				oninput: function (event) {
					filter = event.target.value;
					section.querySelector('tbody').replaceWith(rows());
				},
			})));
		if (!state.extensions.length) {
			section.append(h('p', { class: 'mw-empty' }, t('none')));
			return section;
		}
		function column(name) {
			return h('th', { scope: 'col' }, t(name), h('small', {}, t(name + 'Hint')));
		}
		section.append(h('div', { class: 'mw-scroll' }, h('table', { class: 'mw-phones' },
			h('thead', {}, h('tr', {}, h('th', { scope: 'col' }), column('list'), column('live'), column('alerts'), h('th', {}))),
			rows())));
		return section;
	}

	function rows() {
		var wanted = filter.trim().toLowerCase();
		return h('tbody', {}, state.extensions.filter(function (extension) {
			return !wanted || (extension.ext + ' ' + extension.name).toLowerCase().indexOf(wanted) >= 0;
		}).map(row));
	}

	function row(extension) {
		var who = extension.ext + ' ' + extension.name;
		function feature(command) {
			var locked = !extension.hasVoicemail && !extension[command];
			return toggle(t(command) + ', ' + who, extension[command], {
				disabled: locked, title: locked ? t('noVoicemail') : null,
			}, function (on) { change(command, { ext: extension.ext, on: on }).catch(ignore); });
		}
		return h('tr', {},
			h('th', { scope: 'row' }, h('div', { class: 'mw-who' },
				h('span', { class: 'mw-dot' + (extension.connected ? ' mw-on' : ''), title: t(extension.connected ? 'connected' : 'offline') }),
				h('b', {}, extension.ext), h('span', {}, extension.name),
				h('span', { class: 'sr-only' }, t(extension.connected ? 'connected' : 'offline')))),
			h('td', { 'data-label': t('list') }, feature('list')),
			h('td', { 'data-label': t('live') }, feature('live')),
			h('td', { 'data-label': t('alerts') }, h('div', { class: 'mw-row' },
				toggle(t('alerts') + ', ' + who, extension.alerts, {}, function (on, input) {
					if (on) {
						input.checked = false;
						input.disabled = false;
						alerts(extension);
					} else {
						change('alerts', { ext: extension.ext, on: false }).catch(ignore);
					}
				}),
				extension.alerts && h('button', { type: 'button', class: 'mw-link', onclick: function () { alerts(extension); } }, t('edit')))),
			h('td', { class: 'mw-action' }, h('button', {
				type: 'button', class: 'btn mw-primary', onclick: function () { setup(extension); },
			}, t('setUp'))));
	}

	function setting(name, on, more) {
		return h('div', { class: 'mw-setting' },
			h('div', { class: 'mw-text' }, h('b', {}, t(name)), h('small', {}, t(name + 'Hint')), more),
			toggle(t(name), on, {}, function (value) {
				change(name === 'ask' ? 'askButton' : name, { on: value }).catch(ignore);
			}));
	}

	function everyone() {
		var known = state.recordings.some(function (recording) { return recording.file === state.prompt; });
		var select = h('select', {
			id: 'mw-question', class: 'form-control',
			onchange: function () { change('prompt', { file: select.value }).catch(ignore); },
		},
		h('option', { value: '' }, t('questionDefault')),
		state.prompt && !known && h('option', { value: state.prompt }, state.prompt),
		state.recordings.map(function (recording) { return h('option', { value: recording.file }, recording.name); }));
		select.value = state.prompt;
		return h('section', {}, h('div', { class: 'mw-section' }, h('h2', {}, t('everyone'))),
			setting('directory', state.directory),
			setting('ask', state.askButton, h('div', { class: 'mw-field' },
				h('label', { for: 'mw-question' }, t('question')), select, h('small', {}, t('questionHint')))));
	}

	function lines() {
		var numbers = h('textarea', { id: 'mw-allowed', class: 'form-control', rows: '3', spellcheck: 'false' }, state.allowed.join('\n'));
		return h('section', {}, h('div', { class: 'mw-section' }, h('h2', {}, t('lines')), h('p', {}, t('linesHint'))),
			state.routes.length ? state.routes.map(function (route) {
				var title = route.name || route.did || t('anyNumber');
				var numbersOf = [route.did || t('anyNumber'), route.cid && t('from', route.cid)].filter(Boolean).join(' ');
				var select = h('select', {
					class: 'form-control', 'aria-label': title,
					onchange: function () { change('route', { did: route.did, cid: route.cid, ext: select.value }).catch(ignore); },
				}, h('option', { value: '' }, t('asBefore')), state.extensions.map(function (extension) {
					return h('option', { value: extension.ext }, t('askThen', extension.ext + ' ' + extension.name));
				}));
				select.value = route.asks;
				return h('div', { class: 'mw-setting' },
					h('div', { class: 'mw-text' }, h('b', {}, title), title !== numbersOf && h('small', {}, numbersOf)), select);
			}) : h('p', { class: 'mw-empty' }, t('noLines')),
			state.routes.length > 0 && h('form', {
				class: 'mw-field mw-allowed',
				onsubmit: function (event) {
					event.preventDefault();
					change('allowed', { numbers: numbers.value.split('\n') }, true).catch(ignore);
				},
			}, h('label', { for: 'mw-allowed' }, t('allowed')), numbers, h('small', {}, t('allowedHint')),
			h('button', { type: 'submit', class: 'btn btn-default' }, t('save'))));
	}

	function checking() {
		var button = h('button', { type: 'button', class: 'btn btn-default', onclick: function () {
			button.disabled = true;
			button.textContent = t('checking');
			request('check').then(function (answer) { checks = answer.checks; }, function (error) { toast(error.message, 'error'); })
				.then(draw);
		} }, t('checkRun'));
		return h('section', {}, h('div', { class: 'mw-section' }, h('h2', {}, t('check')), button),
			checks && h('ul', { class: 'mw-checks', 'aria-live': 'polite' }, checks.map(function (check) {
				return h('li', { class: 'mw-' + check.result }, t('check.' + check.id + '.' + check.result, check.detail));
			})));
	}

	// ---- Dialogs ----

	function dialog(title, content, buttons) {
		var box = h('dialog', { class: 'mw-dialog', 'aria-label': title, onclose: function () { box.remove(); } },
			h('h3', {}, title), content, h('div', { class: 'mw-buttons' }, buttons));
		root.append(box);
		box.showModal();
		return box;
	}

	function setup(extension) {
		request('setup', { ext: extension.ext }).then(function (answer) {
			draw();
			var info = answer.setup;
			var code = window.qrcode(0, 'M');
			code.addData(info.link);
			code.make();
			var picture = h('div', { class: 'mw-code', role: 'img', 'aria-label': 'QR' });
			// The library returns an SVG of squares; the link itself is not part of it.
			picture.innerHTML = code.createSvgTag({ scalable: true, margin: 4 });
			var copy = h('button', { type: 'button', class: 'btn btn-default', onclick: function () {
				copyText(info.link, box).then(function () { copy.textContent = t('copied'); }, ignore);
			} }, t('setupCopy'));
			var box = dialog(t('setupTitle', extension.ext + ' ' + extension.name), [
				h('p', {}, t('setupHint')), picture,
				h('p', { class: 'mw-route' }, info.host + ' · ' + t('setupRoute', info.transport.toUpperCase(), info.port,
					t(info.transport === 'tls' ? 'encrypted' : 'clear'))),
				h('p', { class: 'mw-note' }, t('setupSecret')),
			], [copy, h('button', { type: 'button', class: 'btn mw-primary', onclick: function () { box.close(); } }, t('close'))]);
			// It holds a password, so it does not stay on an unattended screen.
			setTimeout(function () { box.close(); }, 120000);
		}, function (error) {
			toast(error.message, 'error');
			if (!state.host) { document.getElementById('mw-host').focus(); }
		});
	}

	/** The clipboard API needs HTTPS, which not every FreePBX page has. */
	function copyText(text, near) {
		if (navigator.clipboard) { return navigator.clipboard.writeText(text); }
		var field = h('textarea', {}, text);
		near.append(field);
		field.select();
		var done = document.execCommand('copy');
		field.remove();
		return done ? Promise.resolve() : Promise.reject(new Error());
	}

	function alerts(extension) {
		var values = extension.alert;
		function field(name, placeholder, type) {
			var input = h('input', {
				id: 'mw-alert-' + name, type: type || 'text', class: 'form-control', value: values[name], placeholder: placeholder, autocomplete: 'off',
			});
			return [input, h('div', { class: 'mw-field' }, h('label', { for: input.id }, t({
				url: 'alertUrl', text: 'alertText', missed: 'alertMissed', live: 'alertLive',
			}[name])), input)];
		}
		var url = field('url', 'https://pbx.example.org:8090/AbCdEf123', 'url');
		var text = field('text', 'Tap to answer');
		var missed = field('missed', 'Missed call');
		var live = field('live', 'Leaving a voicemail now');
		var loud = h('input', { type: 'checkbox', checked: values.level === 'critical' });
		var message = h('p', { class: 'mw-message', role: 'status' });
		var level = function () { return loud.checked ? 'critical' : ''; };
		function failed(error) { message.className = 'mw-message mw-bad'; message.textContent = error.message; }

		var box = dialog(t('alertTitle', extension.ext + ' ' + extension.name), [
			h('p', {}, t('alertHint') + ' ', h('a', { href: guide, target: '_blank', rel: 'noopener' }, t('alertGuide'))),
			url[1], h('label', { class: 'mw-tick' }, loud, ' ', t('alertLoud')), text[1], missed[1], live[1], message,
		], [
			h('button', { type: 'button', class: 'btn btn-default', onclick: function () {
				message.className = 'mw-message';
				message.textContent = '…';
				request('testAlert', { url: url[0].value.trim(), level: level() })
					.then(function () { message.textContent = t('alertSent'); }, failed);
			} }, t('alertTest')),
			h('span', { class: 'mw-space' }),
			h('button', { type: 'button', class: 'btn btn-default', onclick: function () { box.close(); } }, t('cancel')),
			h('button', { type: 'button', class: 'btn mw-primary', onclick: function () {
				request('alerts', {
					ext: extension.ext, on: true, url: url[0].value.trim(), level: level(),
					text: text[0].value, missed: missed[0].value, live: live[0].value,
				}).then(function () { box.close(); draw(); }, failed);
			} }, t(extension.alerts ? 'save' : 'switchOn')),
		]);
	}

	function draw() {
		root.replaceChildren(header(),
			state.reload ? h('p', { class: 'mw-apply', role: 'status' }, t('apply')) : '',
			phones(), everyone(), lines(), checking());
	}

	document.addEventListener('DOMContentLoaded', function () {
		root = document.getElementById('meowersip');
		if (!root) { return; }
		words = window.MeowerStrings[root.dataset.lang] || window.MeowerStrings.en;
		root.lang = root.dataset.lang;
		root.textContent = t('loading');
		request('state').then(draw, function (error) { root.textContent = error.message; });
	});
})();
