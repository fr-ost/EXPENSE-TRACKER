import datetime, importlib.util, subprocess, sys, time
spec = importlib.util.spec_from_file_location("phone", "android/tools/phone.py")
m = importlib.util.module_from_spec(spec); sys.modules["phone"] = m; spec.loader.exec_module(m)
def sh(c, t=60):
    r = subprocess.run(["adb", "shell", c], capture_output=True, timeout=t); return (r.stdout + r.stderr).decode(errors="replace").replace("\r", "").strip()
zone = datetime.timezone(datetime.timedelta(hours=6))
def look(tag):
    time.sleep(6)
    print(f"--- {tag}")
    print("inbox:", sh("content query --uri content://sms/inbox --projection address:body:date"))
    print("raw:", sh("content query --uri content://sms/raw")[:600])
    log = sh("logcat -d -v brief | grep -iE 'sms|Messaging|RILJ.*SMS' | grep -viE 'smsc|Finsky|chatty' | tail -45")
    print(log[:7000]); sh("logcat -c"); sys.stdout.flush()
print("default SMS app:", sh("cmd role get-role-holders android.app.role.SMS; settings get secure sms_default_application"))
print("telephony:", sh("getprop gsm.sim.state; getprop gsm.operator.alpha; getprop gsm.version.baseband; getprop ro.build.fingerprint; getprop ro.debuggable; id"))
sh("logcat -c")
text = "You have received Tk 500.00 from 01712345678. Fee Tk 0.00. Balance Tk 1,500.00. TrxID CIR7K2M9Q%d at 22/12/2026 14:05"
for pdu in m.pdus("bKash", text % 1, datetime.datetime.now(zone)): print(subprocess.run(["adb", "emu", "sms", "pdu", pdu], capture_output=True).stdout)
look("emu sms pdu, name")
print(subprocess.run(["adb", "emu", "sms", "send", "16247", text % 2], capture_output=True).stdout)
look("emu sms send, 16247")
for pdu in m.pdus("16247", text % 3, datetime.datetime.now(zone)): print(subprocess.run(["adb", "emu", "sms", "pdu", pdu], capture_output=True).stdout)
look("emu sms pdu, 16247")
# Class 1 is what telephony lets others hand in.
classed = []
for pdu in m.pdus("bKash", text % 4, datetime.datetime.now(zone)):
    raw = bytearray.fromhex(pdu); at = 2; length = raw[at]; at += 2 + (length + 1) // 2 + 1
    print("DCS was", hex(raw[at])); raw[at] = 0x19; classed.append(raw.hex().upper())
print(sh("CLASSPATH=/data/local/tmp/smsin.dex app_process / SmsIn " + " ".join(classed)))
look("handed in by telephony, name")
time.sleep(20)
look("later")

# ---- Android's own file screens, the shade, films and a restart ----
from pathlib import Path
p = m.Phone(Path("shots"))
def step(name, act):
    began = time.time()
    try:
        print(f"* {name}: {act()} ({time.time() - began:.0f} s)")
    except Exception as e:
        print(f"* {name} FAILED ({time.time() - began:.0f} s): {type(e).__name__} {e}")
        for n in p.nodes(): print("     ", n)
    p.shoot(re_name(name)); sys.stdout.flush()
re_name = lambda s: s.replace(" ", "-")
def create():
    sh("am start -a android.intent.action.CREATE_DOCUMENT -c android.intent.category.OPENABLE -t application/json --es android.intent.extra.TITLE hisab-backup.json")
    time.sleep(3); p.shoot("create-open"); p.save_file(); time.sleep(2)
    return p.files("hisab*")
step("save a file", create)
def pick():
    sh("echo '{}' > /sdcard/Download/hisab-old.json")
    sh("am start -a android.intent.action.OPEN_DOCUMENT -c android.intent.category.OPENABLE -t '*/*'")
    time.sleep(3); p.shoot("pick-open"); p.pick_file("hisab-backup.json"); time.sleep(2)
    return p.words()[:200]
step("pick a file", pick)
def tree():
    sh("am start -a android.intent.action.OPEN_DOCUMENT_TREE"); time.sleep(3)
    return p.words()
step("pick a folder", tree)
p.home()
def shade():
    sh("cmd statusbar expand-notifications"); time.sleep(2); return p.words()[:300]
step("the shade", shade)
sh("cmd statusbar collapse")
step("tidy bar", lambda: p.tidy_bar())
def film():
    with m.Film(p, "film") as f:
        f.say("One", 2); p.home(); f.say("Two", 3)
    return (p.shots / "film.mp4").stat().st_size
step("a film", film)
def restart():
    subprocess.run(["adb", "reboot"]); time.sleep(5)
    subprocess.run(["adb", "wait-for-device"], timeout=120)
    until = time.time() + 240
    while sh("getprop sys.boot_completed") != "1":
        if time.time() > until: raise Exception("not up")
        time.sleep(1)
    return sh("getprop persist.sys.timezone; date; settings get system system_locales")
step("a restart", restart)
