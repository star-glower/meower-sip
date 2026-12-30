# A new FreePBX server, ready for Meower

From an empty machine to a phone that rings. Read all of it first, then work from top to bottom.

**Stop and use [existing-server.md](existing-server.md) if this machine already has a phone system,
a website or anything else on it.** The FreePBX installer takes over the whole machine.

## 1. Look, and ask once

```sh
. /etc/os-release; echo "$PRETTY_NAME"; uname -m; nproc; free -h; df -h /
hostname -f; timedatectl | grep zone; ip -br address; ip route
curl -4s https://api.ipify.org; echo      # the public address
ls /etc/asterisk /var/www/html /var/lib/mysql 2>/dev/null; ss -ltnup
```

It must be **Debian 12 on a 64-bit Intel or AMD machine** (`x86_64`), freshly installed, and you
must be root. The installer supports nothing else: no Ubuntu, no Raspberry Pi, no Debian 13. If it
is something else, say so and stop; do not try to upgrade or convert it.

Then ask everything that is still open in **one** message:

- the name phones will use, and whether it already leads to the public address (`getent hosts NAME`);
- extensions: number and name of each person;
- where the phones are: only in this building, also outside, or outside over a VPN;
- the network or address from which the person will open the FreePBX page;
- the phone line provider, if calls to the outside are wanted, and which countries may be called;
- which Meower features they want.

Explain the one real choice, **phones outside**: a VPN such as WireGuard or Tailscale on the phones
means nothing has to be opened. Without one, three things face the internet: encrypted SIP, the
voice ports, and the web port for the app's own files. Recommend the VPN if they are unsure.

## 2. Before installing

- Offer to take a snapshot of the machine if the hoster has that.
- **Close the web page first.** Until someone creates the first login, whoever opens FreePBX owns
  it. In the hoster's firewall, or the router, let nobody but the person's own address reach ports
  80 and 443. A machine at home behind a router without port forwarding is fine as it is.
- The machine needs a full name, or the installer stops:

```sh
hostnamectl set-hostname pbx.example.org
grep -q pbx.example.org /etc/hosts || echo "127.0.1.1 pbx.example.org pbx" >> /etc/hosts
hostname -f                                  # must print the full name
timedatectl set-timezone Europe/Berlin       # voicemail tells the time
```

## 3. Install FreePBX

The official script takes a while. Run it so that a lost connection does not end it:

```sh
apt-get update && apt-get install -y wget tmux git
wget https://github.com/FreePBX/sng_freepbx_debian_install/raw/master/sng_freepbx_debian_install.sh -O /root/install-freepbx.sh
tmux new-session -d -s freepbx 'bash /root/install-freepbx.sh 2>&1 | tee /root/install-freepbx.out'
tail -f /var/log/pbx/freepbx17-install.log   # "FreePBX 17 Installation finished successfully"
```

`--opensourceonly` leaves out Sangoma's commercial modules, and with them the FreePBX firewall.
Use it only if the person asks for that.

```sh
fwconsole -V && asterisk -V && fwconsole ma list | grep -c Enabled
fail2ban-client status
```

## 4. Hide the FreePBX page, and create the login

The app needs a few files under `/meower/`. Everything else stays private. Put the person's own
networks into the `Require` line (at home `192.168.1.0/24`, a VPN's network, or one address):

```sh
cat > /etc/apache2/conf-available/meower-private.conf <<'CONF'
# Only the phone app's files are for everyone; the FreePBX pages are for these networks.
<LocationMatch "^/(?!meower/|\.well-known/|\.freepbx-known/)">
    Require ip 127.0.0.1 ::1 192.168.1.0/24
</LocationMatch>
CONF
a2enconf meower-private && apache2ctl configtest && systemctl reload apache2
```

Check it from both sides: the page opens for the person, and `http://NAME/admin/` says "Forbidden"
from elsewhere, for example a phone on mobile data.

If the person's address changes often, leave only `127.0.0.1 ::1` and have them open the page
through SSH: `ssh -L 8080:127.0.0.1:80 root@SERVER`, then `http://127.0.0.1:8080/admin`.

**Now the person does this part:** open the page, create the administrator with a long password,
and go through the first questions. When FreePBX offers its **firewall**, accept, and have it trust
the network they are in. Do not ask for the password. Wait until they say it is done.

Afterwards make sure you can still open a *second* SSH connection before closing the first one. If
the firewall locked somebody out: `fwconsole firewall stop` from the hoster's console.

## 5. The Meower page and the extensions

```sh
git clone --depth 1 https://github.com/star-glower/meower-sip /root/meower-sip
cd /root/meower-sip/companion/freepbx
fwconsole ma downloadinstall https://github.com/star-glower/meower-sip/releases/latest/download/meowersip.tgz
fwconsole reload

php setup.php host pbx.example.org
php setup.php extension 110 "Anna Weber"      # once for each person
php setup.php extension 111 "Ion Rusu"
fwconsole reload
```

`setup.php` presses the same switches as the page and never touches an extension that exists. New
extensions get voicemail, a random password, encrypted voice and room for three phones.

Then only the features the person chose:

```sh
php setup.php directory on
php setup.php ask on                          # or off; it is on after installing
php setup.php list 110 on
php setup.php live 110 on
fwconsole reload
```

"Rings when closed" for an iPhone comes last: [alerts.md](alerts.md).

## 6. Encryption

It needs a certificate that phones trust, for the exact name they use. For a public name whose
port 80 can be reached from the internet:

```sh
fwconsole certificates --generate --type=le --hostname=pbx.example.org --country-code=DE --state=Berlin --email=THEIR_ADDRESS
fwconsole certificates --list
fwconsole certificates --default=pbx.example.org
```

Ask before opening port 80 for this. It must stay reachable, because the certificate is renewed
every few weeks; the rule from step 4 keeps the FreePBX page out of it. A name that only exists at
home cannot get such a certificate: use one the person already has (`--import`), or stay without
encryption **inside the building or a VPN only**, and choose UDP in step 7.

Switch encrypted calls on, and tell Asterisk its address if it sits behind a router:

```sh
php setup.php tls pbx.example.org
php setup.php nat 203.0.113.5 192.168.1.0/24  # public address, then every inside or VPN network
fwconsole restart
asterisk -rx "pjsip show transports"          # a line with tls and 5061
echo | openssl s_client -connect pbx.example.org:5061 2>/dev/null | grep -E "subject|Verify"
```

A machine with the public address on its own network card does not need `nat`. Without a fixed
public address, set a dynamic name under Settings → Asterisk SIP Settings instead.

The web page needs the certificate too, for the directory and the voicemail list:

```sh
echo | openssl s_client -connect 127.0.0.1:443 -servername pbx.example.org 2>/dev/null | openssl x509 -noout -subject
```

If that shows another name, set these three lines in `/etc/apache2/sites-available/default-ssl.conf`
(keep a copy), run `apache2ctl configtest`, then `systemctl reload apache2`:

```
SSLCertificateFile      /etc/asterisk/keys/integration/webserver.crt
SSLCertificateKeyFile   /etc/asterisk/keys/integration/webserver.key
SSLCertificateChainFile /etc/asterisk/keys/integration/ca-bundle.crt
```

Tell the person that Apache and Asterisk read a renewed certificate when they restart, so a restart
at a quiet hour every month is a good habit. Offer to schedule it.

## 7. Ports, only for phones outside without a VPN

Ask before each one, and open it in the router or the hoster's firewall *and* in the FreePBX one:

| Port | For |
|---|---|
| 5061 TCP | encrypted calls |
| 10000–20000 UDP (see `rtpstart` and `rtpend` in `survey.sh`) | voice |
| 443 TCP | directory and voicemail list |
| 80 TCP | renewing the certificate |

Never open 5060, 5038, 3306 or the FreePBX page. `fail2ban-client status` must list a jail for
Asterisk.

## 8. Calls to and from the outside

Skip this if only inside calls are wanted. The provider's password belongs to the person, so they
type it. Look up the provider's settings for FreePBX (PJSIP) and give exact values for each field:

1. **Connectivity → Trunks → Add → PJSIP:** name, user name, server, and the caller ID number.
2. **Connectivity → Outbound Routes:** only the countries they named. Calls to expensive countries
   are what attackers are after. Ask the provider for a spending limit too.
3. **Connectivity → Inbound Routes:** their number, and where it rings. For several phones make a
   ring group first (Applications → Ring Groups).
4. **Apply Config**, then `asterisk -rx "pjsip show registrations"` must say *Registered*.

Say plainly that Meower is not made for emergency calls.

## 9. Prove it, then hand over

1. `php setup.php status`: every check says `ok`, or you can explain why not.
2. The person opens **Connectivity → Meower SIP → Set up phone** and scans the code. For a second
   extension, a second phone, or a free softphone.
3. Test calls, one after the other: `*43` (echo test: you hear yourself), 110 to 111 and back, a
   voicemail, a call from a mobile phone and to one. On mobile data as well if phones are used
   outside. One-way or no sound means the voice ports or step 6's `nat` are wrong.
4. Set up a backup: Admin → Backup & Restore, daily, to a place outside this machine.
5. `./survey.sh > /root/meower-survey.txt`, so that the next person sees how it was handed over.

The report also names: every open port and why, where the backup goes, the certificate's end date,
and how updates work (`fwconsole ma upgradeall`, `apt upgrade`; never to Debian 13).
