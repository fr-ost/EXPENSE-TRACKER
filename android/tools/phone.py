"""A phone in a person's hands: taps, typing, looking at the screen, SMS arriving,
Android's own questions, pictures and films. For the emulated phones in CI
(start-phone.sh); walkthrough.py uses Hisab with it.
"""

import datetime
import re
import subprocess
import time
import xml.etree.ElementTree as ElementTree
from dataclasses import dataclass
from pathlib import Path

PACKAGE = "io.github.fr_ost.hisab"
DHAKA = datetime.timezone(datetime.timedelta(hours=6))


# ---- SMS ---------------------------------------------------------------------

GSM = "@£$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞ\x1bÆæßÉ !\"#¤%&'()*+,-./0123456789:;<=>?¡ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§¿abcdefghijklmnopqrstuvwxyzäöñüà"


def packed(septets: list[int]) -> bytes:
    """Seven-bit letters pressed into bytes, as SMS carries them."""
    out, held, bits = bytearray(), 0, 0
    for septet in septets:
        held |= septet << bits
        bits += 7
        while bits >= 8:
            out.append(held & 0xFF)
            held >>= 8
            bits -= 8
    if bits:
        out.append(held & 0xFF)
    return bytes(out)


def pdus(sender: str, text: str, when: datetime.datetime) -> list[str]:
    """A message as a phone receives it from the network, in as many parts as it takes. The sender may be a name ("bKash").
    Its class is 1, the only one Android takes from SmsIn.java."""
    if re.fullmatch(r"\+?\d+", sender):
        digits = sender.lstrip("+")
        padded = digits + "F" * (len(digits) % 2)
        address = bytes([len(digits), 0x91 if sender.startswith("+") else 0x81]) + bytes(int(padded[i + 1] + padded[i], 16) for i in range(0, len(padded), 2))
    else:
        address = bytes([(len(sender) * 7 + 3) // 4, 0xD0]) + packed([GSM.index(letter) for letter in sender])
    offset = int(when.utcoffset().total_seconds() // 900) if when.utcoffset() else 0
    stamp = bytes(int(f"{value:02d}"[::-1], 16) for value in (when.year % 100, when.month, when.day, when.hour, when.minute, when.second, abs(offset)))
    if offset < 0:
        stamp = stamp[:-1] + bytes([stamp[-1] | 0x08])
    encoded = text.encode("utf-16-be")
    parts = [encoded] if len(encoded) <= 140 else [encoded[i : i + 134] for i in range(0, len(encoded), 134)]
    reference = sum(encoded) & 0xFF
    messages = []
    for number, part in enumerate(parts, 1):
        header = bytes([5, 0, 3, reference, len(parts), number]) if len(parts) > 1 else b""
        body = header + part
        messages.append((bytes([0, 0x44 if header else 0x04]) + address + bytes([0, 0x19]) + stamp + bytes([len(body)]) + body).hex().upper())
    return messages


# ---- The phone ---------------------------------------------------------------


@dataclass
class Node:
    text: str
    says: str
    id: str
    kind: str
    app: str
    box: tuple[int, int, int, int]
    enabled: bool
    checked: bool

    @property
    def middle(self) -> tuple[int, int]:
        return (self.box[0] + self.box[2]) // 2, (self.box[1] + self.box[3]) // 2

    def has(self, wanted: str, exact: bool) -> bool:
        return any(wanted == own if exact else wanted.lower() in own.lower() for own in (self.text, self.says) if own)


class Problem(Exception):
    pass


class Phone:
    def __init__(self, shots: Path):
        self.shots = shots
        shots.mkdir(parents=True, exist_ok=True)
        self.api = int(self.shell("getprop ro.build.version.sdk"))
        self.errors: list[str] = []
        self.measure()

    def measure(self) -> None:
        size = re.search(r"(\d+)x(\d+)", self.shell("wm size").splitlines()[-1])
        self.width, self.height = int(size[1]), int(size[2])

    def adb(self, *args: str, check: bool = True, timeout: int = 120) -> bytes:
        result = subprocess.run(["adb", *args], capture_output=True, timeout=timeout)
        if check and result.returncode != 0:
            raise Problem(f"adb {' '.join(args)[:200]}: {(result.stderr or result.stdout).decode(errors='replace').strip()[:600]}")
        return result.stdout

    def shell(self, command: str, check: bool = True, timeout: int = 120) -> str:
        return self.adb("shell", command, check=check, timeout=timeout).decode(errors="replace").replace("\r", "").strip()

    # -- Looking ---------------------------------------------------------------

    def nodes(self) -> list[Node]:
        for _ in range(12):
            raw = self.adb("exec-out", "uiautomator dump /dev/tty 2>/dev/null", check=False).decode(errors="replace")
            end = raw.find("</hierarchy>")
            if end > 0:
                root = ElementTree.fromstring(raw[raw.index("<hierarchy") : end + len("</hierarchy>")])
                nodes = [
                    Node(
                        n.get("text", ""), n.get("content-desc", ""), n.get("resource-id", ""), n.get("class", "").rsplit(".", 1)[-1], n.get("package", ""),
                        tuple(int(x) for x in re.findall(r"-?\d+", n.get("bounds", "[0,0][0,0]")))[:4], n.get("enabled") == "true", n.get("checked") == "true",
                    )
                    for n in root.iter("node")
                ]
                if not self.shut_error(nodes):
                    return nodes
            time.sleep(0.7)
        raise Problem("The screen can't be read.")

    def shut_error(self, nodes: list[Node]) -> bool:
        """Android's box that an app stopped or doesn't answer. Hisab's is what this is all looking for; another app's
        (on a slow machine the phone's own parts give up) is shut, with a line in the log about why it stopped."""
        buttons = {n.id.rsplit("/", 1)[-1]: n for n in nodes if "/aerr_" in n.id}
        button = buttons.get("aerr_wait") or buttons.get("aerr_close") or buttons.get("aerr_restart")
        if not button:
            return False
        said = " | ".join(n.text for n in nodes if n.text and n is not button)
        if "Hisab" in said:
            raise Problem(f"Android says: {said}\n{self.crashes()}")
        print(f"    (Android says: {said})", flush=True)
        if said not in self.errors:
            self.errors.append(said)
            print("    " + self.adb("logcat", "-d", "-b", "crash", check=False).decode(errors="replace")[-3500:].replace("\n", "\n    "), flush=True)
        self.shell(f"input tap {button.middle[0]} {button.middle[1]}")
        return True

    def seen(self, wanted: str, exact: bool = False, among: list[Node] | None = None) -> list[Node]:
        nodes = self.nodes() if among is None else among
        return [n for n in nodes if (n.id.endswith(wanted[3:]) if wanted.startswith("id:") else n.has(wanted, exact)) and n.box[2] > n.box[0] and n.box[3] > n.box[1]]

    def wait(self, *wanted: str, exact: bool = False, seconds: float = 20) -> Node:
        """The last thing on the screen that says one of these (what lies on top comes last)."""
        until = time.time() + seconds
        while True:
            for one in wanted:
                found = self.seen(one, exact)
                if found:
                    return found[-1]
            if time.time() > until:
                raise Problem(f"Not on the screen after {seconds:g} s: {' / '.join(wanted)}. There is: {self.words()}")
            time.sleep(0.4)

    def gone(self, wanted: str, exact: bool = False, seconds: float = 15) -> None:
        until = time.time() + seconds
        while self.seen(wanted, exact):
            if time.time() > until:
                raise Problem(f"Still on the screen: {wanted}")
            time.sleep(0.4)

    def shows(self, wanted: str, exact: bool = False) -> bool:
        return bool(self.seen(wanted, exact))

    def words(self) -> str:
        return " | ".join(dict.fromkeys(n.text or n.says for n in self.nodes() if n.text or n.says))[:900]

    def shoot(self, name: str) -> None:
        time.sleep(0.5)
        (self.shots / f"{name}.png").write_bytes(self.adb("exec-out", "screencap", "-p"))
        print(f"    picture: {name}", flush=True)

    # -- Doing -----------------------------------------------------------------

    def tap(self, *wanted: str, exact: bool = False, seconds: float = 20) -> None:
        node = self.wait(*wanted, exact=exact, seconds=seconds)
        if node.middle[1] > self.height * 0.45 and node.middle[1] >= self.keyboard():
            # Under the phone's keyboard: put that away first, as a person would.
            self.back()
            node = self.wait(*wanted, exact=exact, seconds=seconds)
        self.tap_at(*node.middle)

    def keyboard(self) -> int:
        """How far down the phone's keyboard begins (the whole screen while it is closed)."""
        if "mInputShown=true" not in self.shell("dumpsys input_method", check=False):
            return self.height
        windows = self.shell("dumpsys window", check=False)
        for where in (r"type=(?:ITYPE_IME|ime)\b[^\n]*?frame=\[-?\d+,(\d+)\]", r"mCurrent=\(\d+,\d+\)-\(\d+,(\d+)\)"):
            tops = [int(top) for top in re.findall(where, windows) if 0 < int(top) < self.height]
            if tops:
                return tops[-1]
        return int(self.height * 0.58)

    def tap_at(self, x: int, y: int) -> None:
        self.shell(f"input tap {x} {y}")
        time.sleep(0.6)

    def hold(self, *wanted: str, exact: bool = False) -> None:
        """A long press."""
        x, y = self.reach(*wanted, exact=exact).middle
        self.shell(f"input swipe {x} {y} {x} {y} 900")
        time.sleep(0.6)

    def reach(self, *wanted: str, exact: bool = False, down: bool = True, swipes: int = 16) -> Node:
        """Scroll until it is on the screen, clear of the bars at the top and the bottom: to the end of the page, then the other way."""
        for way in (0.36, -0.36) if down else (-0.36, 0.36):
            before = None
            for _ in range(swipes):
                nodes = self.nodes()
                for one in wanted:
                    for node in reversed(self.seen(one, exact, nodes)):
                        if self.height * 0.1 < node.middle[1] < self.height * 0.84:
                            return node
                now = [(n.text, n.says, n.box) for n in nodes]
                if now == before:
                    break
                before = now
                self.swipe(way)
        raise Problem(f"Not found by scrolling: {' / '.join(wanted)}. There is: {self.words()}")

    def swipe(self, part: float) -> None:
        # Above the middle: on a small phone the bar for the ticked transactions reaches up to two thirds.
        x, middle, half = self.width // 2, int(self.height * 0.43), int(self.height * part / 2)
        self.shell(f"input swipe {x} {middle + half} {x} {middle - half} 350")
        time.sleep(0.7)

    def swipe_aside(self) -> None:
        """To the next page of the home screen, or of the quick settings."""
        y = self.height * 7 // 20
        self.shell(f"input swipe {self.width * 17 // 20} {y} {self.width * 3 // 20} {y} 250")
        time.sleep(1.2)

    def lift(self, wanted: str, to: float) -> None:
        """Scroll slowly, so that nothing flies on, until this is that part of the screen from the top."""
        for _ in range(5):
            apart = self.wait(wanted).box[1] - int(self.height * to)
            if abs(apart) < self.height * 0.03:
                return
            # Android takes the first bit of a stroke for a tap that slipped.
            step = max(-self.height // 2, min(self.height // 2, apart + (22 if apart > 0 else -22)))
            x, y = self.width // 2, self.height * 3 // 4 if step > 0 else self.height // 4
            self.shell(f"input swipe {x} {y} {x} {y - step} 1500")
            time.sleep(0.8)
        raise Problem(f"“{wanted}” doesn't come to its place")

    def drag(self, node: Node, part: float) -> None:
        """Pull something down (or up) by a part of the screen's height."""
        x, y = node.middle
        self.shell(f"input swipe {x} {y} {x} {y + int(self.height * part)} 400")
        time.sleep(0.7)

    def type(self, text: str) -> None:
        self.shell("input text '" + text.replace("'", "'\\''").replace(" ", "%s") + "'")
        time.sleep(0.4)

    def key(self, name: str) -> None:
        self.shell(f"input keyevent KEYCODE_{name}")
        time.sleep(0.5)

    def back(self) -> None:
        self.key("BACK")

    def keyboard_away(self) -> None:
        if self.keyboard() < self.height:
            self.back()

    def press(self, *wanted: str, exact: bool = False, down: bool = True) -> None:
        """Scroll to it, and tap it."""
        self.keyboard_away()
        self.tap_at(*self.reach(*wanted, exact=exact, down=down).middle)

    def turn(self, sideways: bool) -> None:
        """Turn the phone on its side, or upright again."""
        self.shell(f"settings put system accelerometer_rotation 0; settings put system user_rotation {1 if sideways else 0}")
        if sideways != (self.width > self.height):
            self.width, self.height = self.height, self.width
        time.sleep(2.5)

    def shade(self, open: bool = True) -> None:
        """The list of notifications, pulled down over whatever is on the screen."""
        self.shell("cmd statusbar expand-notifications" if open else "cmd statusbar collapse")
        time.sleep(1.5)

    def home(self) -> None:
        self.key("HOME")
        time.sleep(0.8)

    def sms(self, sender: str, text: str) -> None:
        """An SMS arrives, from a number or a name, the way one from the network does (SmsIn.java)."""
        parts = pdus(sender, text, datetime.datetime.now(DHAKA))
        said = self.shell(f"CLASSPATH=/data/local/tmp/smsin.dex app_process / SmsIn {' '.join(parts)} 2>&1", check=False)
        if said.count("handed in") != len(parts):
            raise Problem(f"The phone didn't take the SMS: {said[-600:]}")
        until = time.time() + 30
        while text not in self.inbox():
            if time.time() > until:
                raise Problem(f"The SMS didn't arrive. The inbox: {self.inbox()}")
            time.sleep(0.5)

    def inbox(self) -> str:
        """The SMS Android has kept."""
        return self.shell("content query --uri content://sms/inbox --projection address:body:date", check=False)

    def empty_inbox(self) -> None:
        """Every SMS on the phone goes, so a story only meets its own."""
        said = self.shell("content delete --uri content://sms 2>&1", check=False)
        if "Row:" in self.inbox():
            # Some phones let only the messages app delete: straight from where Android keeps them, then.
            self.root()
            for place in ("user", "user_de"):
                said += self.shell(f"sqlite3 /data/{place}/0/com.android.providers.telephony/databases/mmssms.db 'DELETE FROM sms' 2>&1", check=False)
        left = self.inbox()
        if "Row:" in left:
            raise Problem(f"The phone's SMS can't be deleted: {said} {left[:400]}")

    def root(self) -> None:
        """Commands run as the phone's root from here on, which the emulated phones let them."""
        until = time.time() + 60
        while self.shell("id -u", check=False) != "0":
            if time.time() > until:
                raise Problem("This phone gives no root.")
            self.adb("root", check=False)
            time.sleep(1.5)
            self.adb("wait-for-device")

    def set_clock(self, to: float) -> str:
        """The phone's clock put forward or back, as root. What it says then."""
        self.shell("settings put global auto_time 0")
        self.shell(f"cmd alarm set-time {int(to * 1000)}", check=False)
        if abs(int(self.shell("date +%s")) - to) > 60:
            # Android 8's takes the seconds for a time of the phone's own zone, unless it is told that they aren't.
            self.shell(f"date -u @{int(to)}", check=False)
        if abs(int(self.shell("date +%s")) - to) > 60:
            raise Problem(f"The phone's clock can't be set. It says {self.shell('date')}")
        return self.shell("date")

    def do_job(self, number: int) -> str:
        """Android does this job of Hisab's now, instead of when it suits the phone. What it says to that."""
        return self.shell(f"cmd jobscheduler run -f {PACKAGE} {number} 2>&1", check=False)

    def notifications(self) -> str:
        """What the notifications of Hisab say."""
        dump = self.shell("dumpsys notification --noredact", check=False)
        ours = [block for block in dump.split("NotificationRecord(") if f"pkg={PACKAGE}" in block[:400]]
        return "\n".join(line.strip() for block in ours for line in block.splitlines() if re.search(r"android\.(title|text|bigText|subText)=", line))

    def pop_ups(self, shown: bool) -> None:
        """Whether a new SMS also drops in over the top of the screen, where it takes the taps meant for Hisab."""
        self.shell(f"settings put global heads_up_notifications_enabled {int(shown)}")

    def wait_for_notification(self, wanted: str, seconds: float = 40) -> str:
        until = time.time() + seconds
        while True:
            said = self.notifications()
            if wanted.lower() in said.lower():
                return said
            if time.time() > until:
                raise Problem(f"No notification says “{wanted}” after {seconds:g} s. They say: {said or 'nothing'}")
            time.sleep(1)

    def tidy_bar(self) -> None:
        """The status bar as in a picture for a shop: full signal, nothing waiting. Its clock stands still (`bar_clock`)."""
        self.shell("settings put global sysui_demo_allowed 1")
        for command in ("enter", "network -e wifi show -e level 4 -e fully true", "network -e mobile hide",
                        "battery -e level 100 -e plugged false", "notifications -e visible false"):
            self.shell(f"am broadcast -a com.android.systemui.demo -e command {command}", check=False)
        self.bar_clock()
        time.sleep(1)

    def bar_clock(self) -> None:
        """The clock of a tidy bar, put to what the phone's own says now: no message in the picture is from later."""
        self.shell("am broadcast -a com.android.systemui.demo -e command clock -e hhmm $(date +%H%M)", check=False)

    # -- Android's own screens (in any language: by their ids, not their words) --

    def allow(self, seconds: float = 20) -> None:
        """Android asks for a permission: allow it."""
        self.wait("id:permission_allow_button", "id:permission_allow_foreground_only_button", seconds=seconds)
        self.tap("id:permission_allow_button", "id:permission_allow_foreground_only_button")

    def agree(self, seconds: float = 20) -> None:
        """The home screen asks whether it should: yes, the last of its buttons."""
        until = time.time() + seconds
        while True:
            buttons = [node for node in self.nodes() if node.kind == "Button" and node.enabled and node.app != PACKAGE]
            if buttons:
                lowest = max(node.middle[1] for node in buttons)
                self.tap_at(*max((node for node in buttons if node.middle[1] > lowest - 20), key=lambda node: node.middle[0]).middle)
                time.sleep(1.5)
                return
            if time.time() > until:
                raise Problem(f"Nothing was asked. There is: {self.words()}")
            time.sleep(0.5)

    def files_open(self, seconds: float = 30) -> None:
        """Until Android's app for files is on the screen."""
        until = time.time() + seconds
        while not any("documentsui" in node.app for node in self.nodes()):
            if time.time() > until:
                raise Problem(f"Android's files didn't open. There is: {self.words()}")
            time.sleep(0.5)
        time.sleep(1.5)

    def downloads(self) -> None:
        """In Android's app for files: from wherever it opened to Downloads."""
        self.tap("Show roots", "রুটগুলি দেখান")
        time.sleep(1)
        self.tap("Downloads", "ডাউনলোড")
        time.sleep(1)

    def save_file(self) -> str:
        """Android asks where to keep a file: in Downloads, under the name offered. Gives that name."""
        self.files_open()
        button = self.wait("id:button1")
        if not button.enabled:
            # Opened on "Recent", where nothing can be saved.
            self.downloads()
        name = next((node.text for node in self.nodes() if node.id == "android:id/title" and node.kind == "EditText"), "")
        self.tap("id:button1")
        return name

    def pick_file(self, name: str) -> None:
        """Android asks which file: the one with this name, in Downloads."""
        self.files_open()
        if not self.shows(name):
            self.downloads()
        self.tap(name)

    def files(self, pattern: str) -> list[str]:
        """Files in Downloads, the newest first."""
        return [line for line in self.shell(f"ls -t /sdcard/Download/{pattern} 2>/dev/null", check=False).splitlines() if line]

    def fetch(self, path: str) -> bytes:
        return self.adb("exec-out", f"cat '{path}'")

    # -- Hisab -----------------------------------------------------------------

    def install(self, apk: str, fresh: bool = True) -> None:
        if fresh:
            self.adb("uninstall", PACKAGE, check=False)
        self.adb("install", "-r", apk, timeout=240)

    def open(self) -> int:
        """Open Hisab. How long that took until it showed something, in milliseconds."""
        said = self.shell(f"am start -W -n {PACKAGE}/.MainActivity", timeout=90)
        time.sleep(1)
        took = re.search(r"TotalTime: (\d+)", said)
        return int(took.group(1)) if took else 0

    def close(self) -> None:
        """Android takes the app's process away, as it does with one nobody has used for a while."""
        self.home()
        # Not while it is still on its way out of sight, or finishing something.
        until = time.time() + 20
        while self.running() and time.time() < until:
            self.shell(f"am kill {PACKAGE}")
            time.sleep(1)
        if self.running():
            # Android holds on to it, and says why. Taken as when the phone runs out of memory, then.
            held = self.shell(f"dumpsys activity processes {PACKAGE}", check=False)
            print("    (Android kept Hisab: " + " ".join(re.findall(r"(?:oom: |curProcState=|adjType=|adjSource=|executingServices|foregroundActivities=|ActivityRecord)[^\n]*", held))[:900] + ")", flush=True)
            self.root()
            self.shell(f"kill -9 $(pidof {PACKAGE})", check=False)
            time.sleep(2)

    def running(self) -> bool:
        return bool(self.shell(f"pidof {PACKAGE}", check=False))

    def restart(self) -> None:
        """The phone is switched off and on, and unlocked."""
        self.adb("reboot")
        time.sleep(6)
        self.adb("wait-for-device", timeout=240)
        until = time.time() + 300
        while self.shell("getprop sys.boot_completed", check=False) != "1":
            if time.time() > until:
                raise Problem("The phone didn't come back.")
            time.sleep(1)
        self.root()
        self.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard", check=False)
        time.sleep(6)

    def crashes(self) -> str:
        log = self.adb("logcat", "-d", "-b", "crash", check=False).decode(errors="replace")
        told = self.adb("logcat", "-d", "-s", "ActivityManager:E", check=False).decode(errors="replace")
        ours = [log[at : at + 3500] for at in (m.start() for m in re.finditer(rf"FATAL EXCEPTION.*\n.*Process: {re.escape(PACKAGE)}\b", log))]
        return "\n".join(ours + [line for line in told.splitlines() if f"ANR in {PACKAGE}" in line])


class Film:
    """What happens on the screen as a video, with a line at the bottom saying what one sees."""

    def __init__(self, phone: Phone, name: str):
        self.phone, self.name, self.lines = phone, name, []

    def __enter__(self) -> "Film":
        self.phone.shell("rm -f /sdcard/film.mp4", check=False)
        self.recorder = subprocess.Popen(["adb", "shell", "screenrecord --time-limit 180 --bit-rate 6000000 /sdcard/film.mp4"])
        time.sleep(1.5)
        self.began = time.time()
        return self

    def say(self, line: str, hold: float = 0) -> None:
        self.lines.append((time.time() - self.began, line))
        time.sleep(hold)

    def __exit__(self, kind, *_) -> None:
        ended = time.time() - self.began
        self.phone.shell("pkill -INT screenrecord", check=False)
        self.recorder.wait(30)
        time.sleep(2)
        raw = self.phone.shots / f"{self.name}-raw.mp4"
        self.phone.adb("pull", "/sdcard/film.mp4", str(raw))
        stamp = lambda t: f"{int(t // 3600):02d}:{int(t // 60) % 60:02d}:{int(t) % 60:02d},{int(t * 1000) % 1000:03d}"
        ends = [t for t, _ in self.lines[1:]] + [ended]
        (self.phone.shots / f"{self.name}.srt").write_text(
            "\n".join(f"{n}\n{stamp(t)} --> {stamp(end)}\n{line}\n" for n, ((t, line), end) in enumerate(zip(self.lines, ends), 1)), encoding="utf-8"
        )
        # The lines stand in a strip of their own below the phone's screen, so they hide nothing
        # (sizes are in 288ths of the height, as in subtitle files).
        style = "FontName=DejaVu Sans,FontSize=5.4,PrimaryColour=&H00FFFFFF,BorderStyle=1,Outline=0,Shadow=0,Alignment=2,MarginV=5,MarginL=14,MarginR=14"
        subprocess.run(
            # The recorder only writes when the screen changes: its last picture stands until the end.
            ["ffmpeg", "-y", "-loglevel", "error", "-i", raw.name, "-t", f"{ended:.2f}",
             "-vf", f"tpad=stop=-1:stop_mode=clone,fps=20,scale=720:-2,pad=720:ih+150:0:0:0x0e0e12,subtitles={self.name}.srt:force_style='{style}'",
             "-c:v", "libx264", "-preset", "slow", "-crf", "28", "-pix_fmt", "yuv420p", "-movflags", "+faststart", f"{self.name}.mp4"],
            cwd=self.phone.shots, check=True,
        )
        raw.unlink()
