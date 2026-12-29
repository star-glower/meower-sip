# Meower SIP: implementation and release plan

## Context

You want a free, open-source iPhone phone app built only for FreePBX, published for iOS first and Android later. You supplied a planning brief (written with ChatGPT). This plan answers it and replaces the shorter `PLAN.md`.

**Status:** approved plan. Progress is listed in `README.md`; where code and plan differ, the code is what exists.

**Assumptions:** you have a paid Apple Developer membership and an iPhone, but no Mac. Your server runs FreePBX 17. All builds happen in GitHub Actions.

**Source labels:** ✅ I read the page or source file. 🔎 search result or community report only. ❓ my design proposal or unverified, to be tested.

### Change list: screening and Live Voicemail addendum

- Added **Ask Reason for Calling** and **Live Voicemail**, both optional, off by default, and outside the basic IPA. Full design in **section 13**.
- Screening ships first as audio-only "hear the reason, then press a key", then as text in the app.
- Live Voicemail keeps Asterisk's normal voicemail in charge and listens alongside it.
- Updated sections 0, 2, 5, 7, 8, 9, 10, 11 and 12.
- New limit: the reason **cannot** be shown on the system incoming-call screen.

---

## 0. One-page recommendation

| Decision | Recommendation |
|---|---|
| Minimum iOS | 26.0, for native Liquid Glass ✅[glass APIs](https://developer.apple.com/documentation/swiftui/applying-liquid-glass-to-custom-views). Uploads already require the iOS 26 SDK ✅[Apple](https://developer.apple.com/news/upcoming-requirements/). No earlier baseline: it would need a second UI. |
| PBX reference | FreePBX 17, Asterisk 22, PJSIP 🔎[versions](https://sangomakb.atlassian.net/wiki/spaces/FP/pages/653197359) |
| SIP engine | **baresip + libre** (BSD), replacing my earlier Linphone suggestion |
| App licence | **Apache-2.0**. Companion server parts: AGPL-3.0 |
| Call screen | CallKit first, behind an interface. Trial LiveCommunicationKit before 1.0 |
| Directory | Small FreePBX module, read-only, per-device tokens |
| Push | A SIP push proxy in front of Asterisk, proven by a short trial before building |
| Project files | XcodeGen (`project.yml`), so nothing needs Xcode's editor |
| Screening, Live Voicemail | Optional server features (section 13). Server-side speech recognition; audio works without it |
| Languages | English, German, Russian, Romanian (with a Moldova choice) from day one |

**Three changes from the earlier plan, and why**

1. **Engine and licence.** Linphone is AGPL ✅[licence](https://github.com/BelledonneCommunications/linphone-sdk) and PJSIP is GPL 🔎[licence](https://docs.pjsip.org/en/2.17/overview/license_pjsip.html). App Store terms have conflicted with GPL-family code before, and only the copyright holder can grant an exception. baresip is BSD ✅[licence](https://github.com/baresip/baresip/blob/main/LICENSE), and it also runs on Android. The cost: we build and integrate it ourselves.
2. **Don't run the ChatGPT server prompt from `PLAN.md`.** It sends the SIP password to a web address. The module below uses revocable tokens instead. If you already ran it, remove that endpoint.
3. **Push is harder than I said.** FreePBX's pre-dial hook may not run for an offline phone 🔎 (a community forum report that I couldn't tie to one thread, so it needs a test).

### Smallest useful IPA (Core 0.1)

- Add one FreePBX extension by hand, with a connection check
- Make calls; receive calls **while the app is open**
- Mute, speaker/Bluetooth, hold, keypad tones, blind transfer
- Keypad with 3CX-style suggestions (manual list first, server directory in 0.2)
- Recents, favourites, four languages, demo mode, redacted diagnostics
- A clear banner: "Calls only ring while Meower is open"

---

## 1. Product boundaries, users and journeys

**In:** FreePBX extensions, directory, feature codes, ring groups, queues, IVRs, voicemail, parking, follow-me. Internal-only systems with no outside number work fully.
**Out:** carrier presets, consumer calling, other PBX products, ads, tracking, subscriptions, mandatory accounts or relays, iPad-specific UI, watch, desktop, web wrappers. **Android** comes later: the server API, profile and QR formats stay platform-neutral.

**Users:** extension user, receptionist, supervisor, PBX administrator, contributor.

| Journey | Success |
|---|---|
| 1. First setup (manual or QR) | Registered and a test call heard in both directions |
| 2. Call a colleague | Favourite: launch, one tap. Unknown: type `1`, pick from suggestions |
| 3. Receive a call | Rings in the states promised in section 8, and nowhere else is it claimed to |
| 4. Hand a caller over | Blind or attended transfer, with a way back if it fails |
| 5. Catch up | Voicemail badge, listen, call back |

---

## 2. Feature matrix

**P0** first usable release · **P1** next · **P2** advanced. Sizes: S, M, L, XL (relative). "Paid" = paid Apple membership.

### Setup and accounts
| Feature | P | Client API | PBX needs | Permission / signing | Fallback | Size | Passes when |
|---|---|---|---|---|---|---|---|
| Manual setup | 0 | SwiftUI, Keychain | PJSIP extension | Local network | — | M | Registers on LAN and remote lab |
| Connection checklist | 0 | Network, engine events | none | Local network, mic | Raw SIP code shown | M | Each fault in test 1 names its cause |
| DNS SRV discovery | 1 | engine resolver | SRV records | — | Manual port | S | Finds lab server from domain |
| QR enrolment + typed token | 1 | AVFoundation | companion | Camera | Typed token, manual | M | Expired or reused code rejected |
| Several servers/extensions, switcher, default line | 1 | SwiftData | — | — | One account | M | No data crosses accounts |
| Profile import/export without secrets, branding | 1 | Codable | — | — | Manual | S | Export contains no secret |
| Full account removal | 0 | Keychain, store | revoke token (P1) | — | Local wipe | S | Nothing left after removal |

### Calling
| Feature | P | Client API | PBX needs | Permission / signing | Fallback | Size | Passes when |
|---|---|---|---|---|---|---|---|
| Register, call, answer, early media | 0 | engine | extension | Mic | — | L | Two-way audio, IVR prompts heard |
| System call UI | 0 | CallKit | — | background modes | In-app screen | L | Answer/end from Lock Screen |
| Mute, routes, interruptions, proximity | 0 | AVAudioSession | — | Mic, Bluetooth via system | Receiver | M | AirPods swap and GSM interruption recover |
| Hold, keypad tones (RFC 4733; SIP INFO P1) | 0 | engine | — | — | — | S | IVR accepts digits |
| G.711 A/µ, G.722; Opus | 0; 1 | libg722, Opus | allowed codecs | — | G.711 | M | Negotiated codec shown |
| TLS, SRTP | 0 | OpenSSL | TLS transport | — | UDP/TCP only if admin allows, labelled unprotected | M | Inspector matches packet capture |
| Recovery after network change | 0 | NWPathMonitor | — | — | End with reason | L | Re-registers within 10 s ❓ |
| NAT, IPv6 (ICE/STUN) | 1 | engine | STUN optional | — | VPN | M | IPv6-only lab works |
| Blind transfer | 0 | REFER | — | — | `##` code | S | Failed transfer returns caller |
| Attended transfer | 1 | REFER + Replaces | — | — | `*2` code | M | Both outcomes tested |
| Call waiting, swap, second call | 1 | CallKit groups | call waiting on | — | Decline second | L | No stuck calls after 20 swaps |
| Merge/conference, conference rooms | 2 | local mix or ConfBridge | ConfBridge | — | Dial room number | L | Three-way audio |
| Park and retrieve | 1 | feature codes | Parking module | — | Dial slot | M | Slot announced and retrieved |
| Directed and group pickup | 1 | feature codes | pickup codes | — | Hidden | S | Ringing colleague picked up |
| Callback when free | 2 | companion | camp-on | notifications | Manual | M | One notification, rate limited |
| Music on hold | 0 | none (server) | MOH | — | — | S | Held party hears music |
| Speed dial, long-press keys | 1 | local | — | — | Favourites | S | Survives relaunch |
| Click-to-call, `sip:` links | 1 | URL scheme | — | — | Paste | S | Always asks before dialling |
| SIP messaging | 2 | MESSAGE | dialplan | notifications | Hidden | L | Delivery state honest |
| Video (audio first; feasibility only) | 2 | — | — | Camera | — | XL | Written study |
| Move call to another device | 2 | attended transfer | multi-contact | — | Transfer | M | Never labelled "handoff" |
| Connection inspector, redacted export | 0 basic, 1 full | engine stats | — | — | Text log | M | Loss, jitter, codec, expiry shown |
| Echo and keypad test buttons | 1 | — | admin test extensions | — | Hidden | S | Configured numbers only |

### People, presence, PBX controls
| Feature | P | Client API | PBX needs | Permission / signing | Fallback | Size | Passes when |
|---|---|---|---|---|---|---|---|
| Favourites, recents, keypad suggestions | 0 | SwiftData | — | — | Manual list | M | See rules in section 4 |
| Company directory | 0 (0.2) | HTTPS | companion | — | Local contacts | M | Offline cache works |
| Teams, roles, avatars, labels, ringtones | 1 | companion | User Management | — | Name, number | M | Missing data looks fine |
| Personal contacts, iOS Contacts | 1 | Contacts, limited access | — | Contacts | App-only contacts | M | Nothing uploaded |
| BLF / presence | 1 | SUBSCRIBE/NOTIFY | hints | — | "Unknown" | L | Tests 5 |
| Custom status with expiry, visibility | 2 | companion | presence state | — | DND only | M | Expires server-side |
| DND, forwarding (all/busy/no answer), follow-me | 1 | feature codes; companion confirms | those modules | — | "Sent, not confirmed" | M | State read back |
| Ring groups, queue login/pause | 1 | codes, companion | Ring Groups, Queues | role | Hidden | M | Matches Asterisk state |
| Switchboard shortcut, test numbers | 1 | profile | — | — | Hidden | S | Admin values only |
| Visual IVR | 2 | profile menu + DTMF | menu definition | — | Keypad | M | Never guesses options |
| Caller waiting status / queue position | 2 | companion | Queues | — | "Connected to server" | L | Shown only with server data |
| "Extension is free" notification | 2 | companion, APNs | events | notifications, paid | None | M | Opt-in, rate limited |

### Voicemail and history
| Feature | P | Client API | PBX needs | Permission / signing | Fallback | Size | Passes when |
|---|---|---|---|---|---|---|---|
| Badge (MWI, solicited and unsolicited) and access code | 1 | engine `mwi` | Voicemail | — | Dial code | S | Count matches server |
| Visual inbox, shared mailboxes, waveform, speed, callback | 2 | AVFoundation | companion | — | Count only | L | Test 6 |
| Mark read, delete with confirmation | 2 | companion | AMI voicemail actions 🔎[docs](https://docs.asterisk.org/Latest_API/API_Documentation/AMI_Actions/VoicemailBoxSummary/) | mailbox permission | Dial code | M | Syncs across devices |
| Greetings, PIN change | 2 | mic, companion | — | re-authentication | Phone menu | M | PIN never stored as SIP password |
| On-device transcription | 2 | Speech (on-device only) | — | Speech | Audio only | M | No audio leaves phone |
| Cross-device history, answered elsewhere | 1 local, 2 synced | companion | CDR | — | Local history | L | No false missed calls |
| System Recents privacy switch | 0 | CallKit config | — | — | Off | S | Off keeps calls out of Phone app |

### Screening and Live Voicemail (section 13)
| Feature | P | Client API | PBX needs | Permission / signing | Fallback | Size | Passes when |
|---|---|---|---|---|---|---|---|
| Ask Reason: audio, keypad decision | 1 | settings only | module dialplan | none | Normal ringing | M | Tests 11, 12 |
| Ask Reason: text and clip in app | 2 | HTTPS, WebSocket | companion (ARI) | push for closed app | Audio version | L | Tests 11, 13 |
| Live Voicemail: listen and pick up | 2 | AVAudioEngine playback, call | companion (ARI, AMI) | notification when closed: paid | Normal voicemail | XL | Tests 14–17 |
| Live transcript | 2 | text view | speech engine | none | Audio only | L | Test 18 |

### Surfaces and safety
| Feature | P | Client API | PBX needs | Permission / signing | Fallback | Size | Passes when |
|---|---|---|---|---|---|---|---|
| Incoming push | 1 | PushKit | push service | paid, `aps-environment` | Open app | XL | Section 8 table passes on device |
| Live Activities | 1 | ActivityKit | companion for live data | widget target | In-app pill | M | Test 8 |
| Widgets | 2 | WidgetKit | companion for counts | App Group | — | M | Shows last-updated time |
| Shortcuts, Siri, Action Button, Control Center | 2 | App Intents | — | widget target for controls | In app | M | DND needs confirmed result |
| Biometric lock | 2 | LocalAuthentication | — | Face ID string | Off | S | Calls still answerable |
| Demo mode | 0 | mock services | none | none | — | M | Every screen reachable offline |

---

## 3. Versions, capabilities, signing and distribution

**Compatibility:** supported and tested: FreePBX 17 + Asterisk 22 (security fixes until 2028 🔎). FreePBX 16: best effort, community-tested only. FreePBX 18: add when released. Unsupported: `chan_sip`, WSS/WebRTC-only endpoints (later option). Version detection: the companion reports it; without it the app shows "unknown".
**Optional PBX modules:** Voicemail, Parking, Ring Groups, Queues, Follow Me, Do-Not-Disturb, Call Forward, Conferences.

### Builds

| Build | Contains | Signing |
|---|---|---|
| Core | one app target | ordinary; no APNs, App Groups, iCloud or special approval |
| Live | Core + embedded widget extension | two App IDs; App Group only if widgets share data |
| Push | Live + `aps-environment` | paid team, APNs key on your server |

Core's project spec simply does not list the extension, so it is absent from the IPA. CI checks that.

### Capabilities: what goes where

| Capability (API) | Build / target | Info.plist and usage text | Background mode | Entitlement / portal |
|---|---|---|---|---|
| CallKit | Core / app | none | `voip`, `audio` | none |
| Audio (AVAudioSession) | Core / app | `NSMicrophoneUsageDescription` | `audio` | none |
| QR scanner (AVFoundation) | Core P1 / app | `NSCameraUsageDescription` | — | none |
| Contacts | Core P1 / app | `NSContactsUsageDescription` | — | none |
| Local network | Core / app | `NSLocalNetworkUsageDescription` | — | none |
| Bonjour, multicast | not used | — | — | — |
| Keychain | Core / app | — | — | default access group |
| Notifications (UserNotifications) | P2 / app | — | — | local: none; remote: `aps-environment` |
| PushKit | Push / app | — | `voip` | `aps-environment`; Push Notifications on App ID |
| WidgetKit | Live / extension | extension point | — | none |
| ActivityKit | Live / app + extension | `NSSupportsLiveActivities` | — | none for local activities |
| App Intents | Live / app | — | — | none |
| App Groups | Live, only for widgets | — | — | `application-groups`; register group |
| Face ID | P2 / app | `NSFaceIDUsageDescription` | — | none |

| Capability | Min iOS | Runtime permission | Server need | Fallback | Verify by |
|---|---|---|---|---|---|
| CallKit | 26 (app floor) | none | — | in-app UI | device |
| Microphone | 26 | prompt at first call | — | block call, open Settings | device |
| Camera / Contacts | 26 | prompt on use | companion for QR | typed input | device |
| Local network | 26 | system prompt | LAN server | VPN or remote address | device only |
| PushKit | 26; `mustReport` 26.4 ✅[doc](https://developer.apple.com/documentation/pushkit/pkvoippushmetadata/mustreport) | none | push service | foreground calls | device only |
| Live Activities | 26 | user can disable | optional | in-app | device |
| Widgets, Intents | 26 | user adds | optional | in-app | simulator + device |

### Signing routes

| Route | Works | Doesn't | Status |
|---|---|---|---|
| Unsigned IPA from CI | Core file for re-signing | cannot install as is | ❓ |
| Free Personal Team | Core; profile lasts 7 days 🔎[Apple](https://developer.apple.com/support/compare-memberships) | push 🔎; App Groups ❓ | test |
| Paid team (yours) | all builds, TestFlight (90 days per build 🔎) | — | device test |
| Re-signing tools (AltStore, Sideloadly) | Core | never promise APNs; extensions and App Groups may break ❓ | test |

- **Re-signing** changes team and possibly bundle ID. Old Keychain items become unreadable, so the app must detect this and ask for the password again. Nested extension IDs and App Group names derive from one variable.
- **Expired profile:** the app stops launching and cannot ring. Reinstall; keeping the same team and bundle ID keeps data.
- **CI inspects** every IPA: bundle IDs, extensions, frameworks, profiles, entitlements, Info.plist, privacy manifest.

**Distribution:** (1) unsigned Core IPA on GitHub Releases, (2) your TestFlight build, (3) App Store once push, demo mode and a reviewer test extension exist, (4) forks build with their own team. Exclude mainland China: CallKit is reportedly unavailable there 🔎. App Store extras to check: privacy policy, export-compliance answers for encryption, EU trader declaration, no wording that implies Sangoma endorsement ❓.

---

## 4. Design

**Tabs:** Calls · People · Keypad · Voicemail · Settings. **Favourites sit at the top of Calls**, so launch plus one tap makes a call. The app opens on Calls.

**Glass rules:** system `TabView` that minimises on scroll, system toolbars and sheets, `tabViewBottomAccessory` for the active call ✅[doc](https://developer.apple.com/documentation/swiftui/view/tabviewbottomaccessory(content:)), one `GlassEffectContainer` each for the keypad and call controls. Content stays flat and readable. No fake blur, stacked glass cards or effects behind text.

**Identity:** ginger accent, custom paw mark (no emoji as icons), SF Symbols, system type. Dynamic Type, VoiceOver, Reduce Motion and Transparency, Increase Contrast, 44 pt targets, main actions in thumb reach. Status is always text or shape plus colour.

### Wireframes

```
 KEYPAD                         ACTIVE CALL                     CALLS
┌──────────────────────┐       ┌──────────────────────┐       ┌──────────────────────┐
│ [Office ▾]     ● Ready│ (1)  │ Office · Encrypted   │ (1)   │ ⚠ Rings only while   │
│ 110 Anna Müller  Idle│ (2)   │ Anna Müller          │       │   Meower is open     │
│ 111 Ion Rusu     Busy│       │ 110 · 02:14 Connected│ (2)   │ Favourites           │
│          1_          │ (3)   │                      │       │ (Anna)(Ion)(Desk)    │
│    (1)  (2)  (3)     │ (4)   │ (Mute)(Keypad)(Audio)│ (3)   │ Recent               │
│    (4)  (5)  (6)     │       │ (Hold)(Add)(Transfer)│       │ ↙ 111 Ion    Missed  │
│    (7)  (8)  (9)     │       │       (Park)         │       │ ↗ *97        0:40    │
│    (*)  (0)  (#)     │       │                      │ (4)   │┌ Anna · 02:14 ──────┐│
│        (Call)   (⌫)  │       │      ( End )         │       │└────────────────────┘│
└──────────────────────┘       └──────────────────────┘       └──────────────────────┘
(1) account, state (2) suggestions   (1) account, security (2) identity, phase
(3) editable, pasteable (4) glass    (3) controls (4) End kept apart

 FIRST LAUNCH            MANUAL SETUP              CONNECTION CHECK
 Meower SIP              Server  pbx.example.org   ✓ Name found
 (Scan setup code)       Extension  110            ✓ Server reachable
 (Enter manually)        Password  ••••            ✓ Certificate trusted
 (Try the demo)          Advanced ▸                ✕ Password rejected → Edit
```

| Screen | Content | States to design |
|---|---|---|
| QR scanner | camera, "type code instead", preview before confirm | permission denied, expired, used, untrusted host |
| Favourites | grid, reorder, presence | empty, unknown presence |
| People / directory | search, teams, personal section | loading, offline, stale "Updated 09:12", no companion |
| Contact detail | numbers, call, pickup, ringtone, notify when free | no name, no permission |
| Recents | filter missed, account label | empty, answered elsewhere |
| Transfer sheet | search/keypad → blind or consult first | failed: "Return to caller" stays on top |
| Second call | hold and answer, end and answer, decline | swap, one side drops |
| Conference | participants, leave, end | member fails to merge |
| Parking | slot shown large, retrieve | unknown slot, timeout callback |
| Voicemail | badge only → inbox with companion | no companion, revoked, offline |
| Account switcher | state per account, default | one account failing |
| Privacy | system Recents, history retention, lock-screen detail | — |
| Diagnostics | registered / reachable / background-capable / in call, export | no data yet |

**Keypad rules:** input is a string, so leading zeros and `*`/`#` survive. No phone-number formatting for extensions. Paste and edit. Suggestions: exact match, then prefix, ordered by recent use then number; names searchable; unnamed shows the number. During a call the keypad sends DTMF and never suggests.

**Localisation:** String Catalog with plural rules (Russian needs several forms), long-label checks in German, accessibility labels translated, dark-mode and small-screen screenshots produced by CI.

---

## 5. Surfaces outside the app

CallKit already puts the current call in the Dynamic Island. **Recommendation: no call Live Activity** (it would duplicate the timer).

| Surface | Verdict |
|---|---|
| Parked call | Yes, first one (local start, slot + timer) |
| Queue wait, callback request | Only with server-confirmed data |
| Someone leaving a message | Yes, status and timer only (section 13) |
| Voicemail count, favourites widgets | P2, show "Updated 09:12" |
| Control Center / Action Button | Open keypad, call favourite (opens app), DND (authenticated, confirmed) |

```
Compact:   [P]───( island )───[ 02:14 ]
Minimal:   [P]
Expanded:  Office            Parked
           Slot 71            02:14
           [ Retrieve in Meower ]
Lock:      Parked call · slot 71 · 02:14   (caller name hidden by default)
```
Priority: slot or queue state, elapsed time, account, action. Queue layout swaps the symbol and shows position only if known.

```swift
struct WaitAttributes: ActivityAttributes {
  let kind: Kind               // parked, queue, callback
  let accountLabel: String
  struct ContentState: Codable, Hashable {
    let phase: Phase; let slot: String?; let position: Int?; let since: Date
  }
}
```

- **Start:** from the foreground on your own action. Background starts need a `LiveActivityIntent`, a scheduled start or ActivityKit push ✅[doc](https://developer.apple.com/documentation/activitykit/displaying-live-data-with-live-activities).
- **Updates:** events only; timers drawn by the system; `staleDate` set (parking timeout). The extension has no network. Active up to 8 h, payload 4 KB ✅.
- **Cleanup:** end on answer, retrieve, cancel, transfer, failure, logout; reconcile at relaunch.
- **Honest limit:** a suspended app cannot learn that someone else retrieved the call without ActivityKit push. The activity then says "may be out of date".
- **No Dynamic Island, disabled activities, Core build:** the in-app pill and lists do the same job. Always-On and Lock Screen show no names unless you opt in. CallKit's own screen cannot take custom controls.
- ActivityKit push (remote updates) and VoIP push (incoming calls) are separate channels and tokens.

---

## 6. Setup and provisioning

**A. Existing FreePBX:** host, extension, password. Advanced: auth username, domain, outbound proxy, transport, port, SRTP, STUN, private CA. The app never scans ports and never assumes a SIP login grants admin access.
**B. Administrator-assisted (P1):** the module shows a QR code that expires in 10 minutes ❓, single use. App previews server, organisation and extension, then redeems it over HTTPS for a device token and the SIP credential, stored only in Keychain. Typed short code as fallback. Revoke, rotate, re-enrol from the admin page. **Limit:** a FreePBX extension normally has one SIP secret shared by its devices, so revoking a token stops app services, not a copied SIP password; rotating the secret does that.

**The administrator supplies:** address, extension, secret, transports, certificate, feature codes. **Discoverable:** SRV ports, offered codecs, certificate, companion capabilities.
**Certificates:** public CA recommended. A private CA must be installed or pinned by explicit fingerprint confirmation; never silently skip checks. Explain split DNS, VPN-only servers, the local-network prompt and "unreachable".

```json
{
  "profileVersion": 1,
  "organisation": "Example Org",
  "sip": {"domain": "pbx.example.org", "transports": [{"type": "tls", "port": 5061}],
          "srtp": "required", "codecs": ["opus","g722","pcma","pcmu"], "dtmf": "rfc4733"},
  "dialPlan": {"extensionPattern": "[0-9]{2,6}", "externalPrefix": null},
  "featureCodes": {"voicemail": "*97", "dndOn": "*78", "dndOff": "*79"},
  "contacts": {"switchboard": "100", "echoTest": "*43"},
  "sharedMailboxes": ["100"],
  "branding": {"name": "Example Org", "accent": "#E8833A"},
  "policy": {"allowInsecureTransport": false},
  "actions": ["park", "pickup"],
  "companion": {"url": "https://pbx.example.org/meower/v1"}
}
```
`policy` is trusted only from enrolment or your explicit confirmation; names and branding are display data. All values above are examples.

---

## 7. SIP engine and architecture

### Engine choice

| | Liblinphone | PJSIP / PJSUA2 | **baresip + libre** |
|---|---|---|---|
| Licence | AGPL or paid | GPL or paid | **BSD** |
| App Store risk | high without paid licence | high without paid licence | low |
| iOS binary | prebuilt package | build yourself | build yourself |
| Swift interop | Swift wrapper | C/C++ bridge | C bridge |
| CallKit / push | built in | documented guide 🔎[guide](https://docs.pjsip.org/en/latest/specific-guides/other/ios_push_notifications.html) | we write it |
| TLS, SRTP, transfer, MWI | yes | yes | yes ✅[README](https://github.com/baresip/baresip) |
| Testable on Linux CI | harder | yes | yes |
| Android later | yes | yes | yes |

Binary size is unmeasured. **To evaluate:** baresip 4.14.0 ✅[changelog](https://github.com/baresip/baresip/blob/main/CHANGELOG.md) with matching libre, OpenSSL 3.5 LTS, Opus 1.5.2, libg722. Use baresip's `libg722` module, not `g722`, which pulls in spandsp ✅. Commits pinned in `engine/versions.lock`; CI builds static XCFrameworks from source. Upstream's iOS CI builds libre **without** OpenSSL ✅, so TLS on iOS is ours to prove: that is ticket 2.
**Exit ramp:** if the trial fails (M0.5), use PJSIP and publish under GPL with the App Store question reviewed, or buy a licence.

### Layers

```
SwiftUI features ── CallStore / AccountStore (@MainActor, @Observable)
        │                    ▲ AsyncStream of events
        ▼                    │
 CallCoordinator (actor) ── SystemCallUI (CallKit | LiveCommunicationKit)
        │            └──── AudioController
        ▼
 SIPEngine protocol ── BaresipEngine (C bridge, one engine thread) │ MockEngine
 CompanionClient │ MockCompanion      PushRegistrar      Persistence (SwiftData, Keychain)
```
Native callbacks copy data and post to one queue; only `CallCoordinator` changes call state. Each call gets one UUID at first sight, keyed also by SIP Call-ID; late or duplicate events are dropped by state. After a crash the app re-registers and reconciles the system call list.

### State machines

```
Registration: off → resolving → registering → registered → refreshing
              → retrying(backoff + jitter) | authFailed (stop, no retry storm) | unreachable
Call out:     new → dialing → proceeding → earlyMedia → connected ⇄ held → ending → ended(reason)
Call in:      offered → ringing → answering → connected … | cancelled | answeredElsewhere | declined
Media:        idle → negotiating → waitingForAudioSession → flowing ⇄ interrupted → stopped
Subscription: off → subscribing → active(initial NOTIFY) → refreshing | expired(stale) | denied
```

**SIP scope:** REGISTER with digest, INVITE/ACK/CANCEL/BYE, OPTIONS, 180/183, re-INVITE, UPDATE where supported, REFER with Replaces, SUBSCRIBE/NOTIFY. WSS is a separate later option. Signalling encryption and media encryption are reported separately, as negotiated.

**CallKit ownership:** `CallCoordinator` fulfils or fails every action once. Answer is fulfilled only when the dialog exists and 200 is sent; hold only after the re-INVITE succeeds; end immediately. Timeouts fail the action and tear down.
**Audio ownership:** the system call framework activates the session; the engine starts audio only after activation and never calls `setActive`; Apple's voice-processing unit does echo cancellation, noise reduction and gain (no second canceller); the engine does the adaptive jitter buffer. Offer the codecs the server allows first, to avoid needless transcoding. Reports of missed activation callbacks 🔎[Apple forum](https://developer.apple.com/forums/thread/783870) need a watchdog and tests.
**Reliability:** bounded backoff, respect `max_contacts`, remove own stale contact. No promise of seamless mid-call network switching until shown.
**"Answered" is not "talking":** an IVR answers at once, so the app says "Connected", and shows queue position or human pickup only from server data.

**CallKit vs LiveCommunicationKit:** Apple now recommends moving to LiveCommunicationKit (iOS 17.4+) ✅[WWDC26](https://developer.apple.com/videos/play/wwdc2026/226/); I found no CallKit deprecation. Start with CallKit, trial the other in M4, switch if incoming, hold, audio and push all pass on your iPhone.

### Proposed file tree

```
project.yml   config/{Core,Live,Push}.yml   config/Signing.xcconfig.example
App/{Features/{Onboarding,Calls,People,Keypad,Voicemail,Settings,InCall},DesignSystem,Resources/Localizable.xcstrings,PrivacyInfo.xcprivacy}
Widgets/
Packages/MeowerCore/     models, dial rules, suggestions, profile, state machines (pure Swift)
Packages/MeowerSIP/      engine protocol, baresip bridge
Packages/MeowerSystem/   call UI, audio, push, Keychain
Packages/MeowerCompanion/ API client, mock
engine/{build-xcframeworks.sh,versions.lock}
companion/{freepbx-module/meowercompanion,eventd,push,screening,livevm,stt}
lab/        Asterisk 22 container, FreePBX lab notes, fictitious extensions
docs/       .github/workflows/{ci,release,testflight}.yml
```

**Data models:** `Account(id, serverID, extension, label, transportPolicy, isDefault)` · `ServerProfile` · `Contact(accountID, extension, name?, team?, role?)` · `CallRecord(uuid, sipCallID, accountID, direction, peer, start, duration, outcome)` · `Presence(reachability, callState, userStatus, routing, updatedAt, stale)` · `Mailbox(id, unread, total)` · `Capabilities`. Secrets live only in Keychain, referenced by account ID.

---

## 8. FreePBX capabilities, companion and push

### What works without the companion

| Function | Without | With | PBX module |
|---|---|---|---|
| Calls, hold, transfer, DTMF | yes | same | Core |
| Directory | manual list | synced | companion |
| BLF | if subscriptions permitted | plus event feed | Core hints |
| Voicemail | badge, dial in | inbox | Voicemail |
| DND, forwarding, follow-me | feature code, unconfirmed | confirmed state | DND, Call Forward, Follow Me |
| Park, pickup, conference | feature codes | slot and room lists | Parking, Conferences |
| Ring groups, queues | dial, codes | login, pause, waiting | Ring Groups, Queues |
| Push | only via the separate push service | token management | push service |

Capability discovery: `GET /capabilities`. Missing capability means the control is hidden or explains the setup. Feature codes are per server: the app can offer "FreePBX defaults" for you to confirm against *Admin → Feature Codes*, and never assumes them.

| Action | Common default ❓ | Action | Common default ❓ |
|---|---|---|---|
| Voicemail | `*97` | DND on/off | `*78` / `*79` |
| Forward all on/off | `*72` / `*73` | Follow-me toggle | `*21` |
| Blind / attended transfer | `##` / `*2` | Pickup directed / group | `**ext` / `*8` |
| Park / slots | `70` / `71–78` | Queue toggle | `*45` |

### Companion design

A thin **FreePBX module** (`meowercompanion`) using FreePBX's own PHP interfaces for directory, enrolment and settings, plus an optional **event daemon** (from M7) reading AMI/ARI for presence, voicemail and calls. Chosen over a standalone sidecar because it avoids touching the database schema, and over GraphQL because no admin API credentials are needed. No edits to generated files; clean uninstall; calls keep working if it is down. A third-party module shows as unsigned in FreePBX ❓.

**Never sent to the app:** AMI/ARI/admin/database credentials, push keys, raw events, internal addresses, arbitrary dialplan or origination.
**Auth:** enrolment code → short access token + rotating refresh token, bound to one server and extension. Roles: member, receptionist, supervisor, administrator. Quotas and rate limits.

| API (`/meower/v1`) | Purpose |
|---|---|
| `POST /enrol`, `POST /token`, `DELETE /devices/{id}` | pair, renew, revoke |
| `GET /capabilities`, `/directory`, `/presence` | discovery and data (ETag) |
| `GET /mailboxes`, `/messages/{id}/audio`, `PATCH`, `DELETE` | voicemail |
| `PUT /me/dnd`, `/me/forwarding`, `/me/queues/{id}` | settings, returns confirmed state |
| `PUT /devices/{id}/push-token` | token registration |
| `WS /events?cursor=` | ordered events, resumable |
| `GET /sessions`, `POST /sessions/{id}/actions`, `GET /sessions/{id}/clip`, `WS /sessions/{id}/audio` | screening and Live Voicemail (section 13) |

```json
{"capabilities": {"api": 1, "freepbx": "17", "features": ["directory","dnd","voicemail"]}}
{"presence": {"ext": "110", "reachability": "push", "call": "idle", "user": "available",
              "routing": "direct", "at": "2026-01-01T09:00:00Z", "stale": false}}
{"mailbox": {"id": "100", "unread": 1, "messages": [{"id": "m1", "from": "111", "seconds": 34}]}}
{"event": {"seq": 4812, "id": "evt_1", "type": "call.ringing", "call": "c_9", "ext": "110"}}
{"error": {"code": "mailbox_forbidden", "message": "Ask your administrator for access"}}
```
Events are numbered and idempotent; a gap triggers a full refresh; offline data is cached and marked stale. AMI candidates: ContactStatus, ExtensionStatus, DeviceStateChange, PresenceStateChange, DialBegin/End, BridgeEnter, Hangup, MessageWaiting 🔎[AMI](https://docs.asterisk.org/Asterisk_22_Documentation/API_Documentation/AMI_Events/). Admin guide covers install, upgrade, backup, rollback.

### Presence: four separate facts

Reachability (registered contacts, push) · call state · user status · routing.

**Label precedence:** expired data → DND → in call → ringing → user status → routing → reachable → unknown.

| Case | Shown |
|---|---|
| One device offline, one idle | Available |
| In a call, call waiting on | In a call, can still ring |
| Registered + DND | Do not disturb |
| Unregistered, push token valid | May be reachable |
| Subscription expired | Unknown (last seen time, if permitted) |
| Offline but server says "available" | "Set available" with "no device online" |

Registration alone never means a person is available. Subscribe only to visible favourites; switch to the event feed for large directories. Queue views, device names and "last seen" are permission-controlled.

### Push: how it should work

An AMI listener sees a call too late. FreePBX has a pre-dial hook ✅[source](https://github.com/FreePBX/core/blob/release/17.0/etc/extensions.conf), but it may not run when the extension is offline 🔎, and ring groups and queues take other paths.

| | SIP push proxy (**lead candidate**) | Dialplan hook |
|---|---|---|
| How | Proxy stays registered to Asterisk for the phone; on INVITE it pushes, waits for REGISTER, forwards | Push, then wait for a contact before Dial |
| Ring groups, queues, follow-me | unchanged | each path needs handling |
| Cost | extra service; TLS/NAT/SRTP setup | fragile across updates |

Candidate proxy: Flexisip (AGPL, has push support ✅[README](https://github.com/BelledonneCommunications/flexisip); push-gateway mode 🔎[Linphone](https://www.linphone.org/en/flexisip-sip-server/)) using [RFC 8599](https://www.rfc-editor.org/rfc/rfc8599) parameters; Kamailio with `tsilo` as the alternative 🔎. Whether baresip can add those parameters unchanged is ❓; if not, a small upstream patch. **Trial M5.0 decides**, on a lab PBX: direct call, ring group, queue, follow-me, offline phone.

```
Suspended:  caller → PBX → proxy ──push──> APNs → phone
            phone: report call to CallKit, then REGISTER → proxy: held INVITE → ring → answer
App awake:  proxy → INVITE on live registration (a push for the same call is matched, not duplicated)
Delayed:    proxy waits N s, then 480 → PBX applies the extension's no-answer rule
After cancel: phone reports call → finds no INVITE / CANCEL → ends it "remote ended"
Duplicate:  same call ID → same UUID → one call
Two answers: first 200 wins; other gets CANCEL "answered elsewhere" → not a missed call
Caller gives up: CANCEL downstream, pending wake discarded, resources freed
Offline phone: push expires → 480 → voicemail or fallback
Busy:       486 from phone, or PBX call-waiting rule
Queue:      PBX keeps caller in queue; each member ring is a normal INVITE, attempts limited
Proxy/gateway down: phone registration fails visibly; admin alert; desk phones unaffected
```
Rules: every VoIP push is reported to CallKit (when `mustReport` says so) before completing ✅[Apple](https://developer.apple.com/documentation/pushkit/responding-to-voip-notifications-from-pushkit); placeholder name if the payload has none, updated later; short expiry; dead tokens deleted; limited wake attempts; VoIP pushes only for real calls. No silent audio, polling or private APIs.

**Unanswered calls follow the administrator.** Acceptance scenario: switchboard 100 holds indefinitely with music, retries members, no voicemail; direct calls go to a shared mailbox; a member who declines is not rung again for that call. That is PBX configuration (queue settings); the app only shows what the server reports.

### Who can sign push

APNs keys, bundle ID, topic (`<bundle>.voip`), token and environment must all match. **The key stays on the server, and a maintainer never hands it out.**
- **You:** your key on your server. Straightforward.
- **Self-builders:** their team, bundle ID and key.
- **Public App Store build on strangers' servers:** they cannot send pushes to it unless you run an optional relay that holds your key (sees token, time and caller ID hash). Decide before M8.

### When can the phone ring?

| State | Core / Live | Push (expected ❓ until device-tested) |
|---|---|---|
| Foreground | yes | yes |
| Locked or suspended | no promise | yes |
| Ended by iOS | no | yes |
| Force-quit by you | no | expected, verify |
| Rebooted, not yet unlocked | no | call may show but cannot connect |
| Offline / push blocked / token expired | no | no, show warning on next open |
| Signing expired | no | no |

---

## 9. Security, privacy, licensing, maintenance

- Keychain, `AfterFirstUnlockThisDeviceOnly`; iOS Data Protection for history and cache; accounts isolated by ID.
- TLS verification always on; insecure transport only by explicit admin policy, labelled.
- Logs redact Authorization headers, tokens, numbers (keep last 2 digits), voicemail data. Export is previewed before sharing.
- Deep links never dial or enrol without confirmation. No call recording. No telemetry. Privacy manifest and third-party SDK review each release.
- **No emergency-calling claim.** The app says so at setup.
- Screening and Live Voicemail add recording and monitoring: administrator opt-in, caller notice, separate permissions, short retention (section 13).
- **Licences:** app Apache-2.0 (MPL-2.0 is the alternative), module and daemon AGPL-3.0. Keep an inventory (baresip, libre BSD; OpenSSL Apache-2.0; Opus BSD; libg722 to verify). G.729 and H.264 excluded. **Legal review:** App Store terms, FreePBX module licence interplay, trademarks, codec patents, encryption export.
- **Repository:** README, first-run guide, administrator guide, sample profiles, screenshots, CONTRIBUTING, SECURITY, accessibility checklist, licence inventory, CHANGELOG, semantic versioning. Monthly dependency check; security fixes out of cycle.

| Failure | Mitigation |
|---|---|
| Missed incoming call | Honest reachability indicator, test-call tool |
| One-way audio | Watchdog, inspector, documented NAT fixes |
| Account lockout / fail2ban | Stop on 401/403, backoff |
| Lost or stolen phone | Revoke token, rotate SIP secret |
| FreePBX update breaks module | Public interfaces only, lab upgrade test |
| Secrets leaked from CI | Protected environment, no secrets on forks or PRs |

---

## 10. Milestones and tickets

Each milestone ends with a build you can install. Your effort: a short iPhone test session per milestone (two or three for M2, M5).

| M | Delivers | Ships without | Done when |
|---|---|---|---|
| M0 | Repo, CI, unsigned + TestFlight empty app | APNs, companion | It opens on your iPhone |
| M0.5 | Engine trial | APNs, companion | TLS call with audio on device |
| M1 | All screens in demo mode, 4 languages | everything server-side | CI screenshots approved by you |
| M2 | **Core 0.1** calling | APNs, companion, extensions | Tests 1, 3 pass |
| M3 | **0.2** companion v0, directory | APNs, extensions | Suggestions from your server |
| M4 | 0.3 multi-call, attended transfer, park, BLF, QR, MWI | APNs | Tests 2, 4, 5 |
| M5 | **0.4 Push** | advanced signing beyond APNs | Test 7 and push table |
| M6 | 0.5 Live Activities, widgets, intents | — | Test 8 |
| M7 | 0.6 event daemon, shared voicemail, queues, history | — | Test 6 |
| M8 | **1.0 App Store** | — | All release gates |
| M9 | Screening, audio only (server work can start after M3) | app changes beyond settings | Tests 11, 12 |
| M10 | Live Voicemail trial, then listen and pick up | transcription | Tests 14–17 |
| M11 | In-app screening text, live transcript | — | Tests 13, 18 |
| M12+ | Other P2 items, then Android plan | — | per item |

| Ticket | Size | Needs |
|---|---|---|
| T1 XcodeGen skeleton, CI, unsigned IPA | M | — |
| T2 Build libre/baresip/OpenSSL XCFrameworks | L | T1 |
| T3 TestFlight signing with App Store Connect API key | M | T1, your key |
| T4 Lab Asterisk 22 + Linux engine tests | M | — |
| T5 `MeowerCore`: models, suggestions, state machines + tests | M | — |
| T6 Design system, tabs, keypad, demo mode | L | T5 |
| T7 Localisation and accessibility | M | T6 |
| T8 Engine bridge: register, call | XL | T2, T4 |
| T9 CallKit + audio controller | L | T8 |
| T10 Setup, Keychain, connection check, diagnostics | L | T6, T8 |
| T11 Companion module v0 + client | L | T5 |
| T12 Calls: transfer, park, multi-call, BLF, MWI | XL | T9, T11 |
| T13 Push trial, then push service and registrar | XL | T9, T11 |
| T14 Widget target, activities, intents | L | T12 |
| T15 Event daemon, voicemail, queues | XL | T11 |
| T16 App Store assets, privacy, review test extension | M | T13 |
| T17 Audio screening prototype: record, private playback, press 1/2/3, ring-group safe | M | T4, T11 |
| T18 Takeover trial: caller in VoiceMail, two claimants, delivery, isolation | L | T4 |
| T19 Session service: states, claims, events, permissions + tests | L | T11, T15, T18 |
| T20 Receive-only audio stream and listening screen | L | T19 |
| T21 Pick Up flow, partial-message cleanup, crash recovery | L | T19, T20 |
| T22 In-app screening screens, notifications, activity | L | T13, T14, T19 |
| T23 Speech recognition benchmark, then live transcript | L | T19 |

---

## 11. Test plan, CI and release gates

**Levels:** unit (Linux/macOS CI), simulator UI tests with screenshots (CI), engine integration against Asterisk 22 in a container (CI), FreePBX lab VM with fictitious extensions and no trunk (manual), physical iPhone (you). Simulator cannot prove: audio routes, CallKit, push, local-network prompt, Dynamic Island hardware behaviour, battery.

| # | Scenario | Where | Pass (targets are proposals) |
|---|---|---|---|
| 1 | Fresh install, manual/QR, wrong password, expired token, bad certificate, local network denied | lab + device | each names cause and recovers |
| 2 | Two servers with the same extensions | lab | nothing crosses over |
| 3 | In/out audio, DTMF, IVR, shared prefixes, early media, transfer failure, hold, park, conference | lab + device | two-way audio in 20/20 calls |
| 4 | Two registrations, one busy one offline, ring all, answered elsewhere | lab + 2 devices | no false missed call |
| 5 | BLF denied, expiry, server restart, DND vs away, out of order | container | correct or "unknown", never wrong |
| 6 | Shared mailbox, two extensions, remote changes, revoked | lab | one badge, access cut |
| 7 | Push and no-push on Wi-Fi, mobile, VPN, switching; killed app; early cancel | device | ring within 5 s in 19/20 ❓ |
| 8 | Activity lifecycle, with and without Island, privacy, disabled, multiple calls | device | no orphaned activity |
| 9 | 1-hour call, interruptions, Bluetooth, battery, heat, relaunch, accessibility, languages | device | no drop, no truncation |
| 10 | Stranger builds Core without secrets; another team builds Live/Push | CI fork | limits match docs |

**Screening and Live Voicemail** (disposable FreePBX lab + your iPhone; a desk phone or desktop softphone is the second recipient):

| # | Scenario | Pass |
|---|---|---|
| 11 | Each policy mode; internal, listed and unknown callers; spoofed caller ID; emergency callback; transfer and IVR re-entry | correct eligibility; screened once |
| 12 | Silence, noise, keypad 0, refusal, hang-up at each step; group and queue | caller always reaches a route; one decline affects one device |
| 13 | Answer from system screen and app; decision timer; companion stopped | waiting music ends on answer; ordinary routing if down |
| 14 | Listen Live with taps, speech and alerts near the phone; capture the caller's audio | nothing from the recipient reaches the caller before pickup |
| 15 | Two claims at once, stale tap, duplicate request, revoked right | one winner; others get `already_claimed`; playback stops |
| 16 | Pickup, failed pickup, no pickup, caller hangs up, companion killed mid-way | never lose the message; one inbox entry and badge; no forbidden-route voicemail |
| 17 | After takeover | no monitor channel, no recording of the conversation |
| 18 | en, de, ru, ro; engine off or overloaded; Core, Live, Push, re-signed | audio still works; unsupported features hidden |

Hardware you lack (a second iPhone, non-Island model) is marked **untested** or given to community testers. Fixtures: lab extensions 110, 111, 205; logs: redacted export per run; a failed gate blocks the tag.

**CI:** pinned actions, Xcode and dependencies on `macos-26` ✅[images](https://github.com/actions/runner-images). Pull requests: build, tests, no secrets. Tags: device archive, unsigned IPA, inspection, checksums, release notes. TestFlight: protected environment, API key. Build inputs are pinned; bit-for-bit reproducibility is not promised.

**Release checklist:** tests green · IPA inspected (Core has no extension) · entitlements match section 3 · licences and privacy manifest updated · translations complete · push table re-run · upgrade from previous version keeps accounts · checksums and notes published.

**Verifying the builds without a Mac:** install Core (TestFlight), check one app target; install Live, check the extension appears and Core's features still work; CI prints both inspections.

---

## 12. First ten tasks, risks, decisions, assumptions

**First ten:** (1) XcodeGen skeleton + licences · (2) CI building an unsigned IPA · (3) engine XCFramework with TLS · (4) TestFlight pipeline · (5) Asterisk 22 test container · (6) trial app: register and call on your iPhone · (7) `MeowerCore` with suggestion tests · (8) glass shell, keypad, demo mode · (9) four-language catalog + screenshot job · (10) CallKit + audio controller.

**Top risks**
1. baresip on iOS needs more integration than expected (trial first; exit ramp).
2. CallKit and audio activation bugs.
3. Push proxy trial fails or is too heavy for your server.
4. No Mac: slow debugging, no interactive simulator. Mitigation: strong logging, TestFlight crash reports, CI screenshots.
5. Public push distribution (who holds the key) limits App Store usefulness.
6. Live takeover may not behave on your FreePBX as the source suggests (trial T18 before any promise).

**Decisions for you** (none blocks M0, except 1)
1. Is your membership the **paid** Apple Developer Program? Which iPhone model and iOS version?
2. OK to switch to baresip and Apache-2.0?
3. Bundle ID and public name: keep "Meower SIP"?
4. For public users, run an optional push relay later, or self-build only?
5. Can you host a test FreePBX VM, or should early testing use your real server with test extensions?

**Assumptions to verify:** FreePBX 17 and module versions; TLS transport and a trusted certificate on your server; how the server is reached from outside; `max_contacts`; your dev account can create APNs and App Store Connect keys.

6. Do the laws that apply to you allow recording and live listening with a spoken notice? Please check before enabling.
7. Can a second machine run speech recognition, or must it share the PBX?

---

## 13. Ask Reason for Calling and Live Voicemail

Both are **per account, optional, off by default**. The basic IPA ships without them.

### 13.1 Feasibility

| Feature | Public iPhone API | PBX work | Minimum signing | Limits | Fallback | Source |
|---|---|---|---|---|---|---|
| Apple-style screening for our calls | none found | — | — | Apple's feature is documented for phone calls | build on PBX | 🔎[Apple](https://support.apple.com/en-ca/111106) |
| Screening, audio decision | CallKit (normal call) | custom dialplan from our module | Core; push for locked phone | recipient answers a private leg first | normal ringing | ❓ |
| Screening, text before answer | none on system screen; our own views | ARI app | Core while open; Push when closed | must unlock and open the app | audio version | ✅[LCK](https://developer.apple.com/documentation/livecommunicationkit/initiating-voip-conversations-with-livecommunicationkit) lists no such feature |
| Listen Live | `AVAudioEngine` playback | ARI snoop + external media | Core while open | app must be opened | wait for message | 🔎[snoop outside Stasis](https://community.asterisk.org/t/ari-to-snoop-on-call/102512) |
| Pick Up | outgoing CallKit call | AMI Redirect + bridge | Core while open | needs trial | message stays | ❓ |
| Alert when app closed | UserNotifications, ActivityKit push | push service | paid, `aps-environment` | timing not guaranteed | see on next open | ✅[ActivityKit](https://developer.apple.com/documentation/activitykit/displaying-live-data-with-live-activities) |
| On-device transcript | `SpeechTranscriber` (iOS 26), `DictationTranscriber` | none | Core | not while suspended; languages vary | server engine | ✅[Speech](https://developer.apple.com/documentation/speech/speechtranscriber) |
| FreePBX built-in screening | — | extension option "Screen Caller" | none | records a name, not a reason; no app view | use as reference | ✅[source](https://github.com/FreePBX/core/blob/release/17.0/functions.inc.php) |

Being the default calling app is not assumed to add carrier voicemail, transcripts or system-screen controls. CallKit versus LiveCommunicationKit is decided as in section 7.

**Transcription choice:** server-side and self-hosted. A suspended iPhone cannot transcribe. Live partial text: benchmark sherpa-onnx or Vosk (Russian and German streaming models exist 🔎; I found no Romanian streaming model). Clip transcripts, including Romanian: whisper.cpp (about 390 MB memory for `base`, 850 MB for `small` ✅[table](https://github.com/ggml-org/whisper.cpp#memory-usage)). Check each model's licence. Telephone audio is 8 kHz, so measure accuracy per language before promising it. Community reports say Apple covers Russian and Romanian only through `DictationTranscriber` 🔎, so check on device. No cloud service.

### 13.2 Ask Reason for Calling

**Setting:** Off (default) · Unknown callers · External callers · All eligible calls.

| Caller class (decided on the PBX) | Shown as | Screened? |
|---|---|---|
| Authenticated internal extension | "Extension 204" | only under "All" unless trusted |
| Admin bypass: emergency callbacks, priority routes | "Priority" | never |
| In PBX directory or Contact Manager | "In company directory, ID not verified" | not as "unknown" |
| On your server allowlist | "On your list, ID not verified" | bypass |
| Anything else | "Unverified number" | yes |

- A matching number is **convenience, not proof**.
- iPhone Contacts stay on the phone, so they cannot affect server screening. You can add chosen contacts to your allowlist one by one; nothing is uploaded silently.
- Favourites and groups bypass only if you sync them to the server.
- After you dial an emergency number, screening pauses for 24 hours.
- A call is screened once: an inherited channel marker plus session ID covers transfers, group retries and IVR re-entry. Loss of the marker is a test case.
- External calls hook in through a Custom Destination on the inbound route. Internal-only systems need dialplan generated by our module for enrolled extensions; no hand edits to generated files. That hook is a trial item.

**Stage 1, audio only (P1).** PBX answers → notice and prompt → records up to 12 s (adjustable), one retry on silence → "One moment" and music → rings destinations. Each destination leg is separate: on answering it privately hears the clip, then **1** accept, **2** voicemail, **3** decline. Only an accept stops the other legs. The phone **has answered** that private leg, and call history may show it.

**Stage 2, in the app (P2).** The companion's ARI application owns the caller channel: answer, record, holding bridge with music, then a real invitation to each recipient. The VoIP push is reported to CallKit at once; the reason is fetched afterwards. It never goes in the caller-name field.

**Never reject for technical reasons.** Silence after retry, noise, unsupported language or failed transcription → ring normally with "Reason unavailable". Keypad **0** skips recording (the non-recording route); an admin may offer categories (1 appointment, 2 delivery) for people who cannot speak. Hang-up cancels recording, ringing, notifications and activity.

**Trunk effects:** the PBX answering starts any billing before a person answers. Store `pbxAnsweredAt` and `humanAnsweredAt` separately; a call nobody accepted is still "missed".

**Prompts** (administrator may replace with recordings; native speakers must review; add "and transcribed" when that is on):

- EN: "Hello. Your answer will be recorded and shown or played to the person you're calling. Please say your name and why you're calling. I'll pass that on. Or press 0 to ring without recording."
- DE: "Hallo. Ihre Antwort wird aufgezeichnet und der angerufenen Person angezeigt oder vorgespielt. Bitte nennen Sie Ihren Namen und den Grund Ihres Anrufs. Ich gebe das weiter. Oder drücken Sie die 0, um ohne Aufnahme durchzuklingeln."
- RU: «Здравствуйте. Ваш ответ будет записан и передан тому, кому вы звоните. Назовите своё имя и причину звонка. Или нажмите 0, чтобы позвонить без записи.»
- RO: „Bună ziua. Răspunsul dumneavoastră va fi înregistrat și transmis persoanei pe care o sunați. Spuneți numele și motivul apelului. Sau apăsați 0 pentru a suna fără înregistrare.”

**Actions**

| Action | One recipient | Ring group | Queue |
|---|---|---|---|
| Answer | bridge | first claim wins | agent claims the offer |
| Send to Voicemail | their mailbox | removes my legs; group destination once all pass | pass to next agent |
| Decline | admin's busy/unavailable route | removes my legs only | counts as my pass |
| Ask for more | one extra prompt and clip | first asker holds a 20 s lock | not offered |

Voicemail actions are hidden where the route forbids voicemail. Decision timer 30 s ❓, then the normal no-answer route. An indefinite-wait switchboard stays indefinite.

**Whisper fallback versus live text:** whisper works on any phone, locked or not, with no app screens, but means answering first. Live text decides before answering, but needs the companion, and on a locked iPhone needs unlock and open. Modules: Custom Destinations, Ring Groups and Queues are stock; recording, per-leg confirmation and policy are our dialplan.

### 13.3 Live Voicemail

Visual voicemail stays for finished messages. A live session starts **only when a call actually enters voicemail**, after the greeting plus notice: "You're reaching voicemail. Someone may listen as you speak and pick up."

**Choice: stock VoiceMail keeps the caller.** Greeting, mailbox, folders and message-waiting stay native. The companion listens alongside with an ARI snoop channel (caller's audio only, whisper off) feeding external media. If the companion, speech engine or network fails, voicemail simply continues.
**Rejected unless this fails:** ARI owning the call and recording it itself. I know of no supported way to place such a recording into a native mailbox ❓.

- **Listen Live:** opt-in; the server streams audio **to** the app over encrypted WebSocket. There is no uplink, so no microphone sound, clicks or tones can reach the caller. Earpiece or headphones by default, speaker off. Stops when the phone locks.
- **Pick Up:** (1) claim atomically; (2) the app calls a one-time number and waits, connected to the PBX but not the caller; (3) stop snoop and stream; (4) redirect the caller out of VoiceMail; (5) bridge; then "Connected". Until then, "Connecting".
- **Partial message:** the source suggests redirecting saves what was said, if longer than the minimum ✅[app_voicemail](https://github.com/asterisk/asterisk/blob/22/apps/app_voicemail.c). After a **confirmed** bridge, delete exactly that message (AMI `VoicemailRemove`) and suppress its badge; a brief message-waiting flash is possible. If the bridge fails, keep it.
- **Failure:** before step 4, nothing changed for the caller. After it, the dialplan returns the caller to voicemail (possibly two messages, none lost).
- **Nobody picks up:** one ordinary voicemail with normal mailbox, time, duration and message-waiting.
- **Rights, separate for shared mailboxes:** read saved · see live text · listen · take over. Reading saved messages grants none of the others. Logout or permission change closes streams at once.
- **Scope:** only channels inside a designated voicemail session. No general call monitoring API.

### 13.4 State and sequence diagrams

**Screening.** Owner: module dialplan (stage 1) or companion (stage 2).

```
ineligible → ordinary routing
eligible → announcing → capturing ⇄ retry(1) → waiting → ringing → claimed → bridged
              │ key 0 / capture failed ──────────────→ ringing (no reason)
ringing → voicemail | declined | timedOut → route's own destination
any state → cancelled (caller hung up)        companion down → ordinary routing
```

**Live Voicemail.** Owners: VoiceMail owns recording until redirect; companion owns the session; dialplan owns the fallback.

```
greeting → recording+session(live) → finished → saved → ended
recording → claimed → recipientReady → detached → bridging → connected → ended
claimed/recipientReady fails → recording (claim released)
bridging fails → back to voicemail → saved
```

```
Screened, answered:   Caller → PBX: call → policy → prompt, clip → music
                      PBX → phone: invitation/push → phone: ring → App: fetch reason
                      Phone: Answer → PBX: claim, stop music, bridge
Screened, voicemail:  Phone: Send to Voicemail → companion → PBX: caller → VoiceMail
Live pickup:          Caller → VoiceMail; companion → apps: voicemail.started
                      App: listen ← audio (one way)
                      App → companion: pickup(requestId) → claimed
                      App → PBX: call pickup number → ready
                      companion: stop snoop → redirect caller → bridge → connected
                      companion → others: claimed_elsewhere (playback stops)
No pickup:            Caller finishes → VoiceMail saves → MWI → session.ended
Race:                 A pickup, B pickup → A 200 claimed; B 409 already_claimed
Caller cancels:       hang-up → companion: cancel legs, stream, timers → session.ended
                      late tap → 410 session_ended
```

### 13.5 Screens, privacy defaults and accessibility

**What you can see before answering**

| State | Visible |
|---|---|
| App open | line, caller, verification, reason text, private clip playback, actions |
| Another app, ringing | system banner: name or number only; open the app for the reason |
| Locked, ringing | system call screen: name or number only (audio stage plays the reason after answering) |
| Suspended or force-quit, Push build | same as locked |
| Closed, Core/Live or re-signed without APNs | nothing; no alert |
| Offline, or notifications denied | calls follow push rules; no message alerts if denied |

```
SYSTEM CALL (locked)          IN APP: screening             IN APP: live voicemail
┌────────────────────┐        ┌────────────────────┐        ┌────────────────────┐
│ Alex               │        │ Alex · Extension 204│       │ Leaving a message  │
│ Meower SIP         │        │ Internal, verified │        │ Office mailbox 0:14│
│                    │        │ Caller says:       │        │ Unverified number  │
│ (Decline) (Answer) │        │ "I'm calling about │        │ "Hi, it's about…"  │
│  no reason shown   │        │  tomorrow's shift."│        │  grey = may change │
└────────────────────┘        │ Automatic text  ▶  │        │ (Listen Live)      │
                              │ (Answer)(Voicemail)│        │ (Pick Up)          │
LOCK SCREEN activity          │ (More info)(Decline)│       │ Let them finish ·  │
┌────────────────────┐        └────────────────────┘        │ Hide               │
│ Leaving a message  │                                      └────────────────────┘
│ 0:14 · Open Meower │
└────────────────────┘
Compact:  [✉]──( island )──[0:14]     Minimal: [✉]
Expanded: Leaving a message · 0:14 · [Open Meower]
No Island: Lock Screen card, notification banner, in-app pill
```

**Private by default:** no reason, transcript, audio or number on the Lock Screen or in the Island; you can opt in to showing the name. Pick Up from a lock surface opens the app and requires unlock. During a CallKit call we start no second call activity. **Hide** only hides on this device; the caller is unaffected.

**Accessibility:** VoiceOver reads caller, then verification, then reason; announces final sentences only, never every partial word; transcript grows downward without jumping; Dynamic Type; Reduce Motion removes the typing animation; buttons at least 44 pt, Answer/Pick Up large and apart from Decline; audio state shown as text.

**Privacy:** administrator enables each feature, then each user. Notice before any capture. Screening clips deleted when the call ends (maximum 24 h ❓); live audio is never stored apart from the voicemail itself; partial transcripts stay in memory. Encrypted transport and storage, redacted logs, delete on request. Notifications carry only a session ID and type. No analytics.

### 13.6 Capabilities by build

| | Core | Live | Push |
|---|---|---|---|
| Audio screening | yes (foreground calls) | yes | yes, also locked |
| Text screening, Listen Live, Pick Up | while app open | while app open; local activity | plus alerts when closed |
| Info.plist | `voip`, `audio` | + `NSSupportsLiveActivities` | same |
| Entitlements | none | none | `aps-environment`; optional `com.apple.developer.usernotifications.time-sensitive` ❓ |
| Signing | any | widget App ID | paid; APNs key on server |
| Fallback | normal voicemail | in-app pill | see on next open |

Four separate channels: local ActivityKit updates · remote Live Activity pushes (own token; start needs iOS 17.2+ ❓) · ordinary notifications · VoIP pushes, **only for real calls**. Real-time text on the Lock Screen is not promised.

### 13.7 Event and action contract (v1)

```json
{"v":1,"type":"screening.ready","session":"scr_7f3a","seq":3,
 "at":"2026-01-01T09:00:00Z","expiresAt":"2026-01-01T09:00:30Z","line":"201",
 "caller":{"name":"Alex","number":"204","verification":"internal"},
 "clip":{"available":true,"seconds":7},
 "transcript":{"status":"final","automatic":true,"lang":"en",
               "text":"I'm calling about tomorrow's shift."},
 "actions":["answer","voicemail","decline","more_info"]}

{"v":1,"type":"voicemail.transcript","session":"vm_91c2","seq":7,
 "segment":2,"final":false,"text":"please call me"}

POST /meower/v1/sessions/vm_91c2/actions
{"action":"pickup","requestId":"2b1e9c3a-0000-4000-8000-000000000001","seenSeq":7}

200 {"result":"claimed","dial":"*990001","claimExpiresAt":"2026-01-01T09:00:40Z"}
409 {"error":{"code":"already_claimed","message":"Answered elsewhere"}}
410 {"error":{"code":"session_ended","message":"The caller has gone"}}
403 {"error":{"code":"not_permitted","message":"You can't take over this mailbox"}}

{"ack":{"session":"vm_91c2","seq":7}}
```

Sequence numbers are per session; a gap means refetch `GET /sessions/{id}`. The same `requestId` returns the same result. Every action checks token, account, the specific right and that the call is live. Sessions and claims expire. The example numbers are fictitious. A client also ignores duplicated events and re-reads state after reconnecting. Delayed pushes are checked against the session before anything is shown.

### 13.8 Order of work

1. **T17** audio screening prototype (no app work).
2. **T18** two-claimant takeover trial on a lab PBX. Must prove: mailbox delivery, microphone isolation, one winner, no lost message. **Nothing about Live Voicemail is promised until this passes.**
3. **T19–T21** sessions, Listen Live, Pick Up.
4. **T22–T23** in-app screening, then transcription.

Removal: uninstalling the module removes its generated dialplan; VoiceMail and routes return to stock. References to verify during T18: [ARI recording](https://docs.asterisk.org/Configuration/Interfaces/Asterisk-REST-Interface-ARI/Introduction-to-ARI-and-Media-Manipulation/ARI-and-Media-Part-1-Recording/), [bridges](https://docs.asterisk.org/Fundamentals/Key-Concepts/Bridges/), [Live Voicemail](https://support.apple.com/en-euro/guide/iphone/iph3c99490e/ios). ARI credentials never leave the server.
