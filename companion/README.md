# Server files

What goes on the FreePBX server. Setup and copy-paste prompts are in the
[main README](../README.md#set-up-your-phone-system).

| File | What it is |
|---|---|
| `freepbx/` | The Meower SIP page: a FreePBX module that installs and switches everything below |
| `meower-directory.php` | Company directory |
| `meower-voicemail.php` | Voicemail list |
| `wake/meower-wake.conf` | Ringing when the iPhone app is closed |
| `live-voicemail/meower-live.conf` | Live Voicemail |
| `screening/meower-screen.conf` | Ask Reason for Calling |

`freepbx/build.sh <folder>` packs the module as `meowersip.tgz`.

Licence: AGPL-3.0, see [LICENSE](LICENSE).
