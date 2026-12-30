#!/usr/bin/env python3
"""Tries the app on an emulated device: photographs the demo, then makes real calls.

  android/device-test/run.py <phone|tablet> <MeowerSIP.apk> <output folder>

Needs a running emulator (adb). The calls also need asterisk; they go to a throwaway
one on this machine, which the emulator reaches as 10.0.2.2.
"""

import re
import shutil
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
from pathlib import Path
from urllib.parse import quote

APP = "io.github.starglower.meowersip"
SECRET = 'test;pass">word'
kind, apk, out = sys.argv[1], sys.argv[2], Path(sys.argv[3])
out.mkdir(parents=True, exist_ok=True)
log = open(out / "log.txt", "w")
problems = []


def say(text):
    print(text, flush=True)
    log.write(text + "\n")
    log.flush()


def adb(*args, check=False):
    try:
        done = subprocess.run(["adb", *args], capture_output=True, timeout=90)
    except subprocess.TimeoutExpired:
        say(f"adb took too long: {args}")
        return b""
    if check and done.returncode:
        say(f"adb {args}: {(done.stdout + done.stderr).decode(errors='replace')}")
    return done.stdout


def shell(command):
    return adb("shell", command).decode(errors="replace")


def picture(name):
    (out / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p"))
    say(f"picture {name}")


def check(what, passed, detail=""):
    say(f"{'ok  ' if passed else 'FAIL'} {what} {detail}".rstrip())
    if not passed:
        problems.append(what)
        picture("problem-" + re.sub(r"\W+", "-", what))


def wait(condition, seconds=15):
    end = time.time() + seconds
    while time.time() < end:
        result = condition()
        if result:
            return result
        time.sleep(0.5)
    return None


def nodes(windows=False):
    """What is on screen; with "windows" also what the system shows above the app in front."""
    shell(f"uiautomator dump {'--windows' if windows else ''} /sdcard/ui.xml")
    try:
        return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/ui.xml")).iter("node"))
    except ET.ParseError:
        return []


def find(text, windows=False):
    for node in nodes(windows):
        if text in (node.get("text"), node.get("content-desc")):
            left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
            return (left + right) // 2, (top + bottom) // 2
    return None


def tap(text, seconds=15, windows=False):
    # Android's question whether to wait can also appear late, and covers the button.
    place = wait(lambda: find(text, windows) or (not patient() and None), seconds)
    if place:
        shell(f"input tap {place[0]} {place[1]}")
        time.sleep(1)
    else:
        seen = [n.get("text") or n.get("content-desc") for n in nodes()]
        check(f"button {text}", False, f"on screen: {[s for s in seen if s]}")
    return bool(place)


def is_drawn():
    """The app's background is a gradient; before it there is one plain colour."""
    pixels = adb("exec-out", "screencap")[16:]
    return len({pixels[i:i + 3] for i in range(0, len(pixels) - 4, 4 * 4999)}) > 12


def start(extras="", stop=True):
    if stop:
        shell(f"am force-stop {APP}")
    begin = time.time()
    shell(f"am start -W -n {APP}/.ui.MainActivity {extras}")
    # The emulator draws without a graphics card, so the glass takes a while.
    if not wait(is_drawn, 6):
        # Writes down what every thread is doing, see save_traces.
        shell(f"kill -3 $(pidof {APP})")
    drawn = wait(is_drawn, 40)
    say(f"     {'drawn' if drawn else 'NOT drawn'} after {time.time() - begin:.1f} s")
    # Without a graphics card the first picture may take longer than the 5 s Android allows.
    if not patient():
        say("     Android had asked whether to wait")


def patient():
    """Presses "Wait" if Android asks; true when it did not have to."""
    place = find("Wait")
    if place:
        shell(f"input tap {place[0]} {place[1]}")
        time.sleep(2)
    return not place


def save_traces():
    """What the app was doing when it was too slow, for the first few times."""
    adb("root")
    adb("wait-for-device")
    for number, name in enumerate(shell("ls -tr /data/anr").split()[:4]):
        text = shell(f"cat /data/anr/{name}")
        if APP in text:
            (out / f"slow-{number}.txt").write_text(text[:400_000])


def crashed():
    text = adb("logcat", "-d", "-b", "crash").decode(errors="replace")
    return text if APP in text else ""


def demo():
    start()
    time.sleep(2)
    picture("setup")
    for tab in ["calls", "people", "keypad", "voicemail", "settings"]:
        if tab == "keypad" and kind == "tablet":
            continue
        start(f"--ez demo true --es tab {tab} {'--es number 11' if tab == 'keypad' else ''}")
        time.sleep(4)
        picture(tab)
        if tab == "voicemail":
            tap("Ion Rusu")
            time.sleep(1)
            picture("voicemail-open")
        if tab == "settings":
            for _ in range(3):
                shell("input swipe 500 1500 500 400 300")
            tap("About Meower SIP")
            time.sleep(2)
            picture("about")
    start("--ez demo true --es call incoming")
    time.sleep(4)
    picture("incoming")
    start("--ez demo true --es call screening")
    time.sleep(6)
    picture("screening")
    start("--ez demo true --es call outgoing")
    time.sleep(7)
    picture("call")
    tap("Transfer")
    time.sleep(1)
    picture("transfer")
    shell("cmd uimode night yes")
    shell(f"cmd locale set-app-locales {APP} --locales de")
    for tab in ["calls", "settings"]:
        start(f"--ez demo true --es tab {tab}")
        time.sleep(4)
        picture(f"{tab}-dark-de")
    shell("cmd uimode night no")
    shell(f"cmd locale set-app-locales {APP} --locales ''")
    if kind == "tablet":
        shell("settings put system accelerometer_rotation 0; settings put system user_rotation 1")
        start("--ez demo true --es tab calls")
        time.sleep(5)
        picture("calls-turned")
        shell("settings put system user_rotation 0")
    text = crashed()
    check("the demo does not crash", not text, text[:3000])


class Asterisk:
    def __init__(self):
        self.home = Path(tempfile.mkdtemp())
        for name in ["etc", "run", "log", "db", "spool"]:
            (self.home / name).mkdir()
        self.write("asterisk.conf", f"""[directories]
astetcdir => {self.home}/etc
astrundir => {self.home}/run
astlogdir => {self.home}/log
astdbdir => {self.home}/db
astspooldir => {self.home}/spool
astdatadir => /usr/share/asterisk
astvarlibdir => /var/lib/asterisk
""")
        self.write("modules.conf", "[modules]\nautoload=yes\nnoload => chan_sip.so\nnoload => app_voicemail_imap.so\nnoload => app_voicemail_odbc.so\n")
        self.write("rtp.conf", "[general]\nrtpstart=16000\nrtpend=16100\n")
        self.write("logger.conf", "[general]\n[logfiles]\nconsole => warning,error\nsip.log => verbose\n")
        self.write("pjsip.conf", """[udp]
type=transport
protocol=udp
bind=127.0.0.1:15060
external_media_address=10.0.2.2
external_signaling_address=10.0.2.2
[110]
type=endpoint
context=test
disallow=all
allow=opus,g722,alaw
auth=110
aors=110
rewrite_contact=yes
rtp_symmetric=yes
force_rport=yes
[110]
type=auth
auth_type=userpass
username=110
password=test\\;pass">word
[110]
type=aor
max_contacts=1
remove_existing=yes
""")
        self.write("extensions.conf", """[test]
exten => 600,1,Answer()
 same => n,Echo()
""")
        server = open(out / "asterisk.txt", "w")
        self.process = subprocess.Popen(
            ["asterisk", "-C", str(self.home / "etc/asterisk.conf"), "-f"], stdout=server, stderr=server)

    def write(self, name, text):
        (self.home / "etc" / name).write_text(text)

    def ask(self, command):
        return subprocess.run(
            ["asterisk", "-C", str(self.home / "etc/asterisk.conf"), "-rx", command], capture_output=True, text=True, timeout=20).stdout

    def hears(self):
        """Voice packets that arrived from the app in the current call."""
        lines = [l for l in self.ask("pjsip show channelstats").splitlines() if re.search(r"\b110-", l)]
        numbers = re.findall(r"\d+", lines[0].split("110-", 1)[1]) if lines else []
        say(f"     {lines}")
        return bool(lines) and max(map(int, numbers[1:] or ["0"])) > 60

    def calls(self):
        return "PJSIP/110-" in self.ask("core show channels concise")

    def stop(self):
        self.process.terminate()
        self.process.wait(10)
        shutil.rmtree(self.home)


def ring(asterisk):
    asterisk.ask("channel originate PJSIP/110 application Echo")


def calls():
    asterisk = Asterisk()
    try:
        wait(lambda: "110" in asterisk.ask("pjsip show endpoints"), 30)
        link = f"meower://setup?v=1&server=10.0.2.2&port=15060&transport=udp&extension=110&secret={quote(SECRET, safe='')}"
        start(f"-a android.intent.action.VIEW -d '{link}'")
        time.sleep(4)
        picture("real-account")
        tap("Connect")
        check("registers with the server", bool(wait(lambda: "110/sip:" in asterisk.ask("pjsip show contacts"), 20)))
        time.sleep(1)
        picture("real-connected")
        tap("Done")
        time.sleep(2)
        picture("real-calls")

        # A number from another app is filled in, never dialled.
        start("-a android.intent.action.VIEW -d tel:600", stop=False)
        time.sleep(3)
        check("a link does not dial by itself", not asterisk.calls())
        tap("Call")
        check("calls out", bool(wait(asterisk.calls)))
        time.sleep(5)
        check("the server hears the app", asterisk.hears())
        picture("real-call")
        tap("Hold")
        time.sleep(2)
        picture("real-hold")
        tap("End")
        check("hangs up", bool(wait(lambda: not asterisk.calls())))

        time.sleep(3)
        ring(asterisk)
        check("rings while open", bool(wait(lambda: find("Answer"))))
        picture("real-incoming")
        tap("Answer")
        time.sleep(4)
        check("answers", asterisk.hears())
        tap("End")
        wait(lambda: not asterisk.calls())

        # What matters most: another app in front, the screen off, the device asleep.
        shell("input keyevent KEYCODE_HOME")
        time.sleep(5)
        ring(asterisk)
        check("rings in the background", bool(wait(lambda: find("Answer", windows=True))))
        picture("background-incoming")
        tap("Answer", windows=True)
        time.sleep(8)
        check("answers from the banner", asterisk.hears())
        picture("background-answered")
        asterisk.ask("channel request hangup all")
        wait(lambda: not asterisk.calls())
        time.sleep(2)
        shell("input keyevent KEYCODE_HOME")
        time.sleep(1)
        shell("input keyevent KEYCODE_SLEEP; dumpsys battery unplug; dumpsys deviceidle force-idle")
        time.sleep(15)
        ring(asterisk)
        check("rings while asleep", bool(wait(lambda: "state=RINGING" in shell("dumpsys telecom") or "RINGING" in shell("dumpsys telecom | grep -i 'state'"), 20)))
        time.sleep(3)
        picture("asleep-incoming")
        asterisk.ask("channel request hangup all")
        shell("dumpsys deviceidle unforce; dumpsys battery reset; input keyevent KEYCODE_WAKEUP")
        text = crashed()
        check("calls do not crash", not text, text[:3000])
        say(asterisk.ask("pjsip show contacts"))
    finally:
        asterisk.stop()


adb("install", "-r", "-g", apk, check=True)
shell(f"dumpsys deviceidle whitelist +{APP}")
shell("settings put global window_animation_scale 0")
# Right after its first start the system is still busy with itself.
wait(lambda: float(shell("cat /proc/loadavg").split()[0] or 9) < 3, 90)
say(shell("uptime").strip())
demo()
if kind == "phone":
    calls()
(out / "logcat.txt").write_bytes(adb("logcat", "-d", "-v", "time", "-t", "20000"))
save_traces()
for problem in problems:
    print(f"::error::Android {kind}: {problem}")
sys.exit(1 if problems else 0)
