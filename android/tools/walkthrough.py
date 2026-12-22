"""Uses Hisab on a phone as a person would (phone.py), one story after the
other: the day it is installed, an SMS arriving while it is closed, a backup
brought back, a lock, the phone restarted. Each story goes on from where the
one before it left off, and takes pictures on the way.

    python3 tools/walkthrough.py <hisab.apk> <pictures folder> [story ...]
    python3 tools/walkthrough.py --pictures <pictures folder>

It needs a phone whose data may be thrown away (start-phone.sh): it installs
Hisab afresh. What goes wrong is said with a picture, and the next story is
tried all the same.
"""

import base64
import datetime
import io
import json
import os
import re
import subprocess
import sys
import time
import traceback
import zipfile
from pathlib import Path

from phone import DHAKA, PACKAGE, Film, Phone, Problem

STORIES = {}


def story(told):
    STORIES[told.__name__] = told
    return told


# ---- What the messages say ------------------------------------------------------

# Its number in data/Backups.kt.
BACKUP_JOB = 7

OFFER = "Get 20% cashback up to Tk 100 on payment at SHWAPNO till 31 Dec! Terms apply."
CODE = "Your OTP for the transaction of BDT 500.00 is 482913. Do not share it with anyone."
PERSON = "I sent you Tk 500, please check your bKash"


def day(ago: int = 0) -> datetime.date:
    return (datetime.datetime.now(DHAKA) - datetime.timedelta(days=ago)).date()


def on(ago: int, clock: str) -> str:
    return f"{day(ago):%d/%m/%Y} {clock}"


def history() -> list[tuple[str, str]]:
    """A week of messages, as they lie in the phone's inbox on the day Hisab is installed. bKash ends at 3,763 and the bank at 75,150."""
    return [
        ("bKash", f"You have received Tk 5,000.00 from 01712345678. Fee Tk 0.00. Balance Tk 6,250.00. TrxID CLG7K2M9QA at {on(6, '10:05')}"),
        ("bKash", f"Payment Tk 450.00 to SHWAPNO successful. Balance Tk 5,800.00. TrxID CLH3N8P2VB at {on(5, '18:22')}"),
        ("CITYBANK", f"Dear Customer, BDT 52,000.00 has been credited to your A/C **4567 on {day(4):%d-%m-%Y} as Salary. Available Balance BDT 78,350.00. City Bank"),
        ("CITYBANK", f"BDT 3,200.00 debited from your A/C **4567 at DARAZ on {day(2):%d-%m-%Y}. Available Balance BDT 75,150.00. City Bank"),
        ("bKash", f"Cash Out Tk 2,000.00 to 01912345678 successful. Fee Tk 37.00. Balance Tk 3,763.00. TrxID CLK5R1T7WC at {on(1, '20:41')}"),
        ("bKash", OFFER),
        ("CITYBANK", CODE),
        ("+8801712345678", PERSON),
    ]


def payment(to: str, amount: str, balance: str, reference: str) -> str:
    return f"Payment Tk {amount} to {to} successful. Balance Tk {balance}. TrxID {reference} at {on(0, f'{datetime.datetime.now(DHAKA):%H:%M}')}"


# ---- Getting around in Hisab ------------------------------------------------------


def tab(phone: Phone, name: str) -> None:
    """One of the pages at the bottom of the screen."""
    phone.keyboard_away()
    until = time.time() + 15
    while True:
        for node in reversed(phone.seen(name, exact=True)):
            if node.middle[1] > phone.height * 0.86:
                phone.tap_at(*node.middle)
                return
        if time.time() > until:
            raise Problem(f"No {name} at the bottom. There is: {phone.words()}")
        time.sleep(0.5)


def more(phone: Phone, row: str) -> None:
    """A page behind More."""
    tab(phone, "More")
    if phone.shows("Back", exact=True):
        # A page of it was still open: once more leads to its beginning.
        tab(phone, "More")
    phone.press(row, exact=True)
    phone.wait("Back", exact=True, seconds=10)
    time.sleep(0.5)


def total(phone: Phone) -> str:
    """What there is altogether, as the overview says it."""
    tab(phone, "Overview")
    for _ in range(8):
        said = [n.text for n in phone.nodes() if re.fullmatch(r"[−-]?৳[\d,.]+", n.text)]
        if said and phone.shows("Total balance"):
            return said[0]
        phone.swipe(-0.6)
    raise Problem(f"No total on the overview. There is: {phone.words()}")


def expect(what: str, is_: object, wanted: object) -> None:
    if is_ != wanted:
        raise Problem(f"{what}: {is_}, and not {wanted}")


def leave(phone: Phone) -> None:
    """Close what is open, back to a page with the bar at the bottom. What was typed there is thrown away."""
    phone.keyboard_away()
    for _ in range(6):
        if any(n.middle[1] > phone.height * 0.86 for n in phone.seen("Accounts", exact=True)):
            return
        if phone.shows("Discard", exact=True):
            phone.tap("Discard", exact=True)
        else:
            phone.back()


def pin(phone: Phone, digits: str) -> None:
    for digit in digits:
        phone.tap(digit, exact=True)


def widget(phone: Phone) -> str:
    """What Hisab says on the phone's home screen, on whichever of its pages the widget is. Nothing: there is none."""
    phone.home()
    for _ in range(5):
        words = [n.text for n in phone.nodes() if n.text]
        if "Total balance" in words:
            return " | ".join(words[words.index("Total balance"):][:3])
        phone.swipe_aside()
    return ""


def set_pin(phone: Phone, digits: str) -> None:
    """On the App lock page: choose a PIN, twice."""
    phone.tap("A PIN")
    phone.wait("Choose a PIN of 4 to 8 digits.", "Go on without a backup", "Your backup is kept")
    if not phone.shows("Choose a PIN of 4 to 8 digits."):
        # A phone without a screen lock of its own is told first what a forgotten PIN means.
        phone.tap("Go on without a backup" if phone.shows("Go on without a backup") else "Choose a PIN", exact=True)
        phone.wait("Choose a PIN of 4 to 8 digits.")
    pin(phone, digits)
    phone.tap("Continue", exact=True)
    phone.wait("Type it once more.")
    pin(phone, digits)
    phone.tap("Set this PIN")


# ---- The stories --------------------------------------------------------------------


@story
def starts(phone: Phone, apk: str) -> None:
    """A new installation opens."""
    phone.install(apk)
    print(f"    open after {phone.open()} ms")
    phone.wait("Your money, on this phone.")
    phone.shoot("start")


@story
def upgrade(phone: Phone, apk: str) -> None:
    """The version published before (HISAB_BEFORE), then this one over it: everything recorded is still there."""
    before = os.environ.get("HISAB_BEFORE", "")
    if not os.path.exists(before):
        print("    (no earlier version to start from)")
        return
    phone.install(before)
    phone.open()
    phone.tap("Start", exact=True)
    phone.tap("Accounts", exact=True)
    phone.tap("New account")
    phone.tap("Name", exact=True)
    phone.type("Pocket money")
    phone.back()
    phone.tap("What it holds now", exact=True)
    phone.type("4321.50")
    phone.back()
    phone.tap("Add", exact=True)
    phone.wait("4,321.50")
    phone.home()
    phone.install(apk, fresh=False)
    phone.open()
    phone.shoot("after-upgrade")
    phone.wait("4,321.50")
    tab(phone, "Accounts")
    phone.wait("Pocket money")


@story
def first_start(phone: Phone, apk: str) -> None:
    """The day Hisab is installed: it says what it reads, Android asks, the last 30 days are read, the accounts in them are added."""
    phone.empty_inbox()
    for sender, text in history():
        phone.sms(sender, text)
    phone.install(apk)
    phone.open()
    phone.tap("Start", exact=True)
    phone.wait("Let Hisab record from your SMS")
    phone.shoot("welcome-sms")
    phone.tap("Turn on automatic reading")
    phone.wait("Read bank and wallet SMS?")
    phone.shoot("disclosure")
    phone.tap("Agree", exact=True)
    phone.allow()
    if phone.api >= 33:
        # One question for SMS, one for notifications.
        phone.allow()
    phone.wait("Automatic reading is on")
    phone.shoot("reading-on")
    phone.tap("Read the last 30 days")
    phone.wait("Continue", exact=True, seconds=60)
    phone.shoot("read-30-days")
    phone.tap("Continue", exact=True)
    phone.tap("Your name")
    phone.type("Nadia")
    phone.shoot("you-with-keyboard")
    phone.tap("Continue", exact=True)
    phone.wait("Where is your money?")
    phone.wait("Found in your messages")
    phone.shoot("accounts-found")
    for name in ("bKash", "City Bank"):
        phone.reach(name)
    # Cash is ticked already: say what it holds.
    phone.reach("Cash", exact=True)
    for _ in range(3):
        cash = phone.seen("Cash", exact=True)
        fields = [n for n in phone.nodes() if n.kind == "EditText" and cash and n.box[1] > cash[-1].box[1]]
        if fields and fields[0].box[3] < phone.height * 0.85:
            break
        phone.swipe(0.3)
    phone.tap_at(*fields[0].middle)
    phone.type("2000")
    phone.shoot("cash-with-keyboard")
    phone.tap("Add 3 accounts")
    phone.wait("Open Hisab", seconds=60)
    phone.shoot("safe")
    phone.tap("Open Hisab")
    phone.wait("Nadia")
    phone.shoot("overview")
    expect("The total after the first start", total(phone), "৳80,913")


@story
def closed(phone: Phone, apk: str) -> None:
    """Hisab isn't running. A payment's SMS arrives: a notification says what was recorded, and a tap on it opens the entry."""
    phone.close()
    if phone.running():
        raise Problem("Hisab still runs, so this shows nothing.")
    phone.sms("bKash", payment("Chaldal", "1,250.00", "2,513.00", "CLM4X9K2PT"))
    said = phone.wait_for_notification("Chaldal")
    print("    " + said.replace("\n", "\n    "))
    phone.shade()
    phone.wait("Spent ৳1,250")  # the message app shows the SMS, too: this is Hisab's
    phone.shoot("notification")
    phone.tap("Spent ৳1,250")
    phone.wait("Save changes")
    phone.shoot("entry-from-sms")
    leave(phone)
    expect("The total after the SMS", total(phone), "৳79,663")


@story
def undone(phone: Phone, apk: str) -> None:
    """Undo on the notification takes the entry back, and the message doesn't bring it back by itself."""
    phone.close()
    phone.sms("bKash", payment("Foodpanda", "310.00", "2,203.00", "CLM6T3W8ZE"))
    phone.wait_for_notification("Foodpanda")
    phone.shade()
    if not phone.shows("Undo"):
        # Folded: the arrow opens it.
        phone.drag(phone.wait("Spent ৳310"), 0.2)
    phone.tap("Undo", "UNDO")
    time.sleep(3)
    if "Foodpanda" in phone.notifications():
        raise Problem("The notification stayed.")
    phone.shade(open=False)
    phone.open()
    expect("The total after Undo", total(phone), "৳79,663")
    tab(phone, "Activity")
    if phone.shows("Foodpanda"):
        raise Problem("Foodpanda is still in the list.")


@story
def dropped(phone: Phone, apk: str) -> None:
    """An advert, a code and a message from a person leave no trace; one from a bank Hisab doesn't know waits, and says so."""
    phone.close()
    phone.sms("bKash", OFFER.replace("20%", "15%"))
    phone.sms("CITYBANK", CODE.replace("482913", "771204"))
    phone.sms("+8801712345678", "Tk 500 debited from your account, haha")
    time.sleep(6)
    said = phone.notifications()
    if said:
        raise Problem(f"Something was said about them: {said}")
    phone.sms("NEWBANK", f"Tk 900.00 debited from your A/C **8821 at LAZZ PHARMA on {day():%d-%m-%Y}. Avl Bal Tk 6,100.00")
    phone.wait_for_notification("1 SMS needs a look")
    phone.open()
    more(phone, "Import SMS")
    phone.reach("900")
    phone.shoot("import-sms")
    leave(phone)
    expect("The total, with one waiting", total(phone), "৳79,663")


@story
def by_hand(phone: Phone, apk: str) -> None:
    """An expense typed on the phone's keyboard, with a category and an account; then found again."""
    phone.open()
    before = total(phone)
    phone.tap("New transaction")
    phone.wait("Add expense")
    amount = next(n for n in phone.nodes() if n.kind == "EditText")
    phone.tap_at(*amount.middle)
    phone.type("120.50")
    phone.shoot("typing")
    phone.press("Food", exact=True)
    phone.press("Description")
    phone.type("Tea and samosa")
    phone.shoot("typing-description")
    phone.tap("Add expense")
    phone.gone("Add expense")
    tab(phone, "Activity")
    phone.reach("Tea and samosa")
    phone.shoot("activity")
    print(f"    before {before}, now {total(phone)}")


@story
def turned(phone: Phone, apk: str) -> None:
    """The phone is turned on its side with a half-filled form open: nothing typed is lost."""
    phone.open()
    phone.tap("New transaction")
    phone.wait("Add expense")
    phone.tap_at(*next(n for n in phone.nodes() if n.kind == "EditText").middle)
    phone.type("77.25")
    phone.turn(True)
    phone.wait("77.25")
    phone.shoot("sideways")
    phone.turn(False)
    phone.wait("77.25")
    leave(phone)


@story
def several(phone: Phone, apk: str) -> None:
    """A long press in the list, and a second one ticked: both get another category together, and one Undo puts them back."""
    phone.open()
    before = total(phone)
    tab(phone, "Activity")
    phone.hold("Chaldal")
    phone.wait("1 selected")
    phone.press("Shwapno")
    phone.wait("2 selected")
    phone.shoot("several")
    phone.tap("Category", exact=True)
    phone.press("Housing", exact=True)
    phone.wait("Changed 2 transactions")
    phone.shoot("several-changed")
    phone.tap("Undo", exact=True)
    phone.wait("Undone")
    expect("The total after it", total(phone), before)


@story
def exports(phone: Phone, apk: str) -> None:
    """A month's report as PDF and Excel, saved with Android's picker, and opened here."""
    phone.open()
    held = total(phone).strip("৳")
    more(phone, "Reports")
    phone.wait("Export")
    phone.shoot("report")
    for kind in ("Report (PDF)", "Excel"):
        phone.tap("Export", exact=True)
        row = phone.wait(kind)
        if "PDF" in kind:
            phone.shoot("export")
        save = min((n for n in phone.seen("Save", exact=True) if n.middle[1] >= row.box[1]), key=lambda n: n.middle[1])
        phone.tap_at(*save.middle)
        print(f"    saved {phone.save_file()}")
        time.sleep(3)
        leave(phone)
        phone.wait("Export", exact=True)
    pdf, sheet = (phone.files(f"*.{ending}") for ending in ("pdf", "xlsx"))
    if not pdf or not sheet:
        raise Problem(f"Files missing: {pdf} {sheet}")
    made = phone.shots / "report.pdf"
    made.write_bytes(phone.fetch(pdf[0]))
    text = subprocess.run(["pdftotext", "-layout", str(made), "-"], capture_output=True, text=True, check=True).stdout
    print("    " + "\n    ".join([line for line in text.splitlines() if line.strip()][:40]))
    missing = [words for words in (f"{day():%B %Y}", "Statement", "Closing balance", held, "Spending by category", "Food") if words not in text]
    if missing:
        raise Problem(f"The PDF doesn't say {missing}.")
    subprocess.run(["pdftoppm", "-r", "70", "-png", str(made), str(phone.shots / "pdf-page")], check=True)
    book = zipfile.ZipFile(io.BytesIO(phone.fetch(sheet[0])))
    if book.testzip() or "xl/workbook.xml" not in book.namelist():
        raise Problem("The Excel file is broken.")
    print("    Excel: " + ", ".join(re.findall(r'<sheet [^>]*name="([^"]+)"', book.read("xl/workbook.xml").decode())))


@story
def backup(phone: Phone, apk: str) -> None:
    """A backup file through Android's own picker; everything erased; the first start again; the file brings all of it back."""
    phone.open()
    before = total(phone)
    more(phone, "Backup and restore")
    phone.shoot("backup")
    phone.press("Save a file", exact=True)
    name = phone.save_file()
    phone.wait(f"Saved {name}", "Saved")
    kept = phone.files("hisab-backup*")
    if not kept:
        raise Problem("There is no backup file in Downloads.")
    held = json.loads(phone.fetch(kept[0]))
    print(f"    {kept[0]}: {len(held['transactions'])} transactions, {len(held['accounts'])} accounts")
    leave(phone)
    more(phone, "Settings")
    phone.press("Erase everything…")
    phone.wait("This goes for good")
    phone.press("Type DELETE to go on")
    phone.type("DELETE")
    phone.shoot("erase")
    phone.keyboard_away()
    phone.tap("Erase everything", exact=True)
    phone.wait("I have a backup", seconds=60)
    phone.tap("I have a backup")
    phone.pick_file(kept[0].rsplit("/", 1)[-1])
    phone.wait("Restore this backup?")
    phone.shoot("restore")
    phone.tap("Restore", exact=True)
    phone.tap("Open Hisab", seconds=60)
    expect("The total after the restore", total(phone), before)


@story
def keeps_copies(phone: Phone, apk: str) -> None:
    """A place for backups is chosen once: the file there follows every change by itself, also one from an SMS."""
    phone.open()
    # The restore left automatic reading off: the lock, the reading and the place belong to the phone.
    more(phone, "Import SMS")
    if phone.shows("Turn on automatic reading"):
        phone.press("Turn on automatic reading")
        if phone.shows("Agree", exact=True):
            phone.tap("Agree", exact=True)
        time.sleep(2)
    leave(phone)
    more(phone, "Backup and restore")
    phone.press("Choose a file", exact=True)
    name = phone.save_file()
    phone.wait("Backed up", seconds=40)
    phone.shoot("backup-kept")
    path = phone.files(name.replace(" ", "\\ "))[0]
    first = json.loads(phone.fetch(path))
    leave(phone)
    phone.close()
    phone.sms("bKash", payment("Pathao", "95.00", "2,418.00", "CLM7V4X9AF"))
    phone.wait_for_notification("Pathao")
    since = time.time()

    def follows(seconds: float) -> bool:
        until = time.time() + seconds
        while time.time() < until:
            now = phone.fetch(path)
            if b"Pathao" in now and len(json.loads(now)["transactions"]) > len(first["transactions"]):
                print(f"    {path} followed the SMS after {time.time() - since:.0f} s")
                return True
            time.sleep(3)
        return False

    # Hisab asks for two minutes later. The newest phones put such work off until there is more of it, up to half an hour.
    if not follows(170):
        print(f"    Android puts it off. Told to do it now: {phone.do_job(BACKUP_JOB)}")
        if not follows(60):
            raise Problem(f"{path} still has {len(first['transactions'])} transactions. {phone.shell(f'dumpsys jobscheduler {PACKAGE}', check=False)[:3000]}")


@story
def home_screen(phone: Phone, apk: str) -> None:
    """The widget, put on the home screen from Settings: it shows what there is, follows an SMS while Hisab is closed, and its button opens the form. So does the button among the quick settings."""
    phone.open()
    held = total(phone)
    more(phone, "Settings")
    phone.press("Add the widget", exact=True)
    phone.agree()
    said = widget(phone)
    phone.shoot("widget")
    if held not in said:
        raise Problem(f"The widget says “{said}”, and there is {held}. On the home screen: {phone.words()}")
    phone.close()
    phone.sms("bKash", payment("Meena Bazar", "100.00", "2,318.00", "CLM8W2Y6BJ"))
    phone.wait_for_notification("Meena Bazar")
    until = time.time() + 30
    while (now := widget(phone)) == said and time.time() < until:
        time.sleep(1)
    print(f"    before: {said}\n    after an SMS: {now}")
    phone.tap("New transaction", exact=True)
    phone.wait("Add expense")
    leave(phone)
    held = total(phone)
    if held not in now or now == said:
        raise Problem(f"The widget said “{now}” after the SMS, and there is {held}")
    tile = f"{PACKAGE}/.phone.QuickTile"
    if phone.api >= 33:
        more(phone, "Settings")
        phone.press("Add the button", exact=True)
        phone.tap("id:button1")
    else:
        phone.shell(f"cmd statusbar add-tile {tile}")
    phone.home()
    phone.shell("cmd statusbar expand-settings")
    time.sleep(2)
    phone.shoot("quick-settings")
    phone.shell(f"cmd statusbar click-tile {tile}", check=False)
    try:
        phone.wait("Add expense", seconds=12)
    except Problem:
        # Not every phone's quick settings know that command: with a finger, then, on whichever of their pages it is.
        phone.shell("cmd statusbar expand-settings")
        time.sleep(2)
        for _ in range(4):
            if phone.shows("New transaction", exact=True):
                break
            phone.swipe_aside()
        phone.tap("New transaction", exact=True)
        phone.wait("Add expense")
    leave(phone)


@story
def locked(phone: Phone, apk: str) -> None:
    """A PIN: set twice, asked for, a wrong one refused, and what a notification then keeps to itself."""
    phone.open()
    more(phone, "App lock")
    phone.shoot("lock-settings")
    set_pin(phone, "2580")
    phone.tap("Lock now")
    phone.wait("Hisab is locked")
    phone.shoot("locked")
    pin(phone, "1111")
    phone.tap("Unlock", exact=True)
    phone.wait("Incorrect PIN")
    print("    " + phone.words()[:160])
    phone.close()
    phone.sms("bKash", payment("Daraz", "640.00", "1,678.00", "CLM9Y5Z1BG"))
    said = phone.wait_for_notification("A transaction was added from an SMS")
    if "Daraz" in said or "640" in said:
        raise Problem(f"The notification gives it away although Hisab is locked: {said}")
    said = widget(phone)
    if re.search(r"৳\s?\d", said):
        raise Problem(f"The widget gives it away although Hisab is locked: {said}")
    phone.open()
    phone.wait("Hisab is locked")
    pin(phone, "2580")
    phone.tap("Unlock", exact=True)
    phone.gone("Hisab is locked")
    tab(phone, "Activity")
    phone.reach("Daraz")


@story
def restarted(phone: Phone, apk: str) -> None:
    """The phone is switched off and on. Nobody opens Hisab, and an SMS is recorded all the same."""
    phone.restart()
    phone.sms("bKash", payment("Shajgoj", "480.00", "1,198.00", "CLM2Q7H4DU"))
    phone.wait_for_notification("A transaction was added from an SMS", seconds=120)


@story
def reviewer(phone: Phone, apk: str) -> None:
    """What docs/google-play.md tells Google's reviewer to do, with the very message it gives them."""
    phone.empty_inbox()
    guide = (Path(__file__).resolve().parents[2] / "docs" / "google-play.md").read_text(encoding="utf-8")
    number, text = re.search(r'adb emu sms send (\d+) "([^"]+)"', guide).groups()
    phone.install(apk)
    phone.open()
    phone.tap("Start", exact=True)
    phone.tap("Turn on automatic reading")
    phone.tap("Agree", exact=True)
    phone.allow()
    if phone.api >= 33:
        phone.allow()
    phone.tap("Start from today")
    phone.tap("Continue", exact=True)
    phone.wait("Where is your money?")
    phone.tap("Add 1 account", "Go on without accounts")
    phone.tap("Open Hisab", seconds=40)
    phone.wait("Total balance")
    phone.home()
    phone.adb("emu", "sms", "send", number, text)
    phone.wait_for_notification("1 SMS needs a look")
    phone.open()
    more(phone, "Import SMS")
    phone.reach("Shwapno")
    phone.shoot("reviewer")


# ---- What it looks like ---------------------------------------------------------------


def with_example(phone: Phone, apk: str) -> None:
    """A fresh Hisab with a year of an invented person's money, as their own (from a backup file)."""
    phone.shell("settings put system font_scale 1.0", check=False)
    phone.install(apk)
    phone.open()
    phone.tap("Look around with example data")
    phone.wait("This is example data", seconds=40)
    more(phone, "Backup and restore")
    phone.press("Save a file", exact=True)
    phone.save_file()
    phone.wait("Saved")
    phone.install(apk)
    phone.open()
    phone.tap("I have a backup")
    phone.pick_file(phone.files("hisab-backup*")[0].rsplit("/", 1)[-1])
    phone.wait("Restore this backup?")
    phone.tap("Restore", exact=True)
    phone.tap("Open Hisab", seconds=60)
    phone.wait("Total balance")


BEHIND_MORE = ["Budgets", "Recurring", "Reports", "Import SMS", "Categories", "Exchange rates", "Backup and restore", "Settings", "App lock", "Privacy", "Licences"]


@story
def looks(phone: Phone, apk: str) -> None:
    """Every page with a year in it, for a look: light, then dark with large letters."""
    phone.install(apk)
    phone.open()
    phone.tap("Look around with example data")
    phone.wait("This is example data", seconds=40)
    phone.close()
    print(f"    open with a year in it after {phone.open()} ms")
    for name in ("light", "dark"):
        if name == "dark":
            phone.shell("cmd uimode night yes; settings put system font_scale 1.3", check=False)
            time.sleep(3)
            phone.open()
        # The second tap leads back to its top.
        tab(phone, "Overview")
        tab(phone, "Overview")
        time.sleep(1)
        for part in range(4):
            phone.shoot(f"{name}-overview-{part + 1}")
            phone.swipe(0.62)
        for page in ("Activity", "Accounts", "More"):
            tab(phone, page)
            time.sleep(1)
            if phone.shows("Back", exact=True):
                # A page of it was still open: once more leads to its beginning.
                tab(phone, page)
                time.sleep(1)
            phone.shoot(f"{name}-{page.lower()}")
        for page in BEHIND_MORE:
            more(phone, page)
            phone.shoot(f"{name}-{page.lower().replace(' ', '-')}")
            leave(phone)
        phone.tap("New transaction")
        phone.wait("Add expense")
        phone.shoot(f"{name}-new")
        leave(phone)
    phone.shell("cmd uimode night no; settings put system font_scale 1.0", check=False)


def share(phone: Phone, text: str) -> None:
    """Hand a text to Hisab as another app's Share does."""
    quoted = text.replace("'", "'\\''")
    phone.shell(f"am start -a android.intent.action.SEND -t text/plain -n {PACKAGE}/.OpenActivity --es android.intent.extra.TEXT '{quoted}'")


@story
def store(phone: Phone, apk: str) -> None:
    """The pictures for the store page (scripts/generate-play-graphics.mjs), with invented data. Only on the newest phone."""
    if phone.api < 36:
        print("    (made on the newest phone)")
        return
    phone.shell("wm size 1080x1920")
    phone.width, phone.height = 1080, 1920
    try:
        with_example(phone, apk)
        phone.tidy_bar()
        tab(phone, "Overview")
        if phone.shows("Not now", exact=True):
            # It asks for a backup.
            phone.tap("Not now", exact=True)
        # Past the card that says this is example data.
        phone.lift("Total balance", 0.12)
        phone.shoot("store-overview")
        share(phone, "\n\n".join([
            payment("Chaldal", "1,250.00", "14,160.00", "CLM4X9K2PT"),
            f"Cash Out Tk 2,000.00 to 01912345678 successful. Fee Tk 37.00. Balance Tk 12,123.00. TrxID CLK5R1T7WC at {on(1, '20:41')}",
            f"BDT 3,200.00 debited from your A/C **4567 at DARAZ on {day(0):%d-%m-%Y}. Available Balance BDT 2,75,090.00.",
        ]))
        phone.wait("All done", seconds=40)
        phone.gone("3 transactions added", seconds=40)
        phone.bar_clock()
        time.sleep(1)
        phone.shoot("store-sms")
        leave(phone)
        tab(phone, "Activity")
        time.sleep(1)
        phone.shoot("store-activity")
        phone.press("Chaldal")
        phone.wait("Save changes")
        time.sleep(1)
        phone.shoot("store-entry")
        leave(phone)
        tab(phone, "Accounts")
        time.sleep(1)
        phone.shoot("store-accounts")
        more(phone, "Budgets")
        time.sleep(1)
        phone.shoot("store-budgets")
        leave(phone)
        more(phone, "Reports")
        time.sleep(1.5)
        phone.shoot("store-reports")
        leave(phone)
        more(phone, "App lock")
        set_pin(phone, "2580")
        phone.tap("Lock now")
        phone.wait("Hisab is locked")
        phone.shoot("store-private")
    finally:
        phone.shell("am broadcast -a com.android.systemui.demo -e command exit; wm size reset", check=False)
        phone.measure()


@story
def video(phone: Phone, apk: str) -> None:
    """What Google asks to see before an app may read SMS: what Hisab says first, Android's question, and what it is for. Only on the newest phone."""
    if phone.api < 36:
        print("    (made on the newest phone)")
        return
    phone.empty_inbox()
    for sender, text in history():
        phone.sms(sender, text)
    phone.install(apk)
    # What the message app has said about those.
    phone.shade()
    if phone.shows("Clear all"):
        phone.tap("Clear all")
    phone.shade(open=False)
    phone.tidy_bar()
    # An SMS that arrives is to be seen.
    phone.pop_ups(True)
    phone.home()
    with Film(phone, "sms-permission") as film:
        phone.open()
        film.say("Hisab keeps a person's own record of their money.", 3)
        phone.tap("Start", exact=True)
        film.say("Its main feature: transactions recorded from bank and wallet SMS.", 5)
        phone.tap("Turn on automatic reading")
        phone.wait("Read bank and wallet SMS?")
        film.say("Before Android asks, Hisab says what it reads, what for, and that nothing leaves the phone.", 11)
        phone.tap("Agree", exact=True)
        phone.wait("id:permission_allow_button")
        film.say("Only after “Agree” Android asks for the permission. Without it Hisab still works by hand.", 4)
        phone.allow()
        phone.allow()
        phone.wait("Automatic reading is on")
        film.say("The person may let it read the bank messages of the last 30 days, too.", 4)
        phone.tap("Read the last 30 days")
        phone.wait("Continue", exact=True, seconds=60)
        time.sleep(3)
        phone.tap("Continue", exact=True)
        phone.tap("Continue", exact=True)
        phone.wait("Found in your messages")
        film.say("It found the accounts the messages are about.", 4)
        phone.tap("Add 3 accounts")
        phone.tap("Open Hisab", seconds=60)
        phone.wait("Total balance")
        film.say("What the messages said is now in the ledger.", 5)
        phone.close()
        film.say("Hisab is closed. A payment is made, and the wallet's SMS arrives.", 1)
        phone.sms("bKash", payment("Chaldal", "1,250.00", "2,513.00", "CLM4X9K2PT"))
        phone.wait_for_notification("Chaldal")
        phone.bar_clock()
        phone.shade()
        film.say("Hisab has recorded the expense by itself, and says so.", 5)
        phone.tap("Spent ৳1,250")
        phone.wait("Save changes")
        film.say("Amount, account, category, date and balance come from the message.", 6)
        leave(phone)
        tab(phone, "Overview")
        film.say("Everything stays on this phone: Hisab has no access to the internet.", 6)
    phone.pop_ups(False)
    phone.shell("am broadcast -a com.android.systemui.demo -e command exit", check=False)


@story
def monkey(phone: Phone, apk: str) -> None:
    """Thousands of random taps, swipes and keys: nothing may stop Hisab."""
    phone.open()
    if phone.shows("Hisab is locked"):
        pin(phone, "2580")
        phone.tap("Unlock", exact=True)
    said = phone.shell(f"monkey -p {PACKAGE} --throttle 40 --pct-syskeys 0 --pct-appswitch 4 --pct-rotation 2 -s 7 -v 5000", check=False, timeout=600)
    if "Monkey finished" not in said:
        raise Problem(f"The random taps stopped Hisab: {said[-1500:]}")


@story
def reminder(phone: Phone, apk: str) -> None:
    """The evening's reminder, turned on in Settings: the next day at 9 it comes, though Hisab isn't running. (The phone's clock is put forward for that.)"""
    phone.root()
    # Turned on at half past nine, whatever time it is, so that it is set for tomorrow. Turned on before nine it would be
    # a day late by then, and an alarm that was due before the phone was started may wait for good from Android 12 on.
    evening = datetime.datetime.combine(day(), datetime.time(21, 30), DHAKA)
    try:
        phone.set_clock(evening.timestamp())
        phone.install(apk)
        phone.open()
        phone.tap("Look around with example data")
        phone.wait("This is example data", seconds=40)
        more(phone, "Settings")
        phone.press("Remind me to record the day")
        if phone.api >= 33:
            phone.allow()
        phone.reach("9:00 pm")
        phone.shoot("reminder")
        leave(phone)
        phone.close()
        # A quarter of an hour is how much Android may take.
        print(f"    the phone's clock: {phone.set_clock((evening + datetime.timedelta(hours=23, minutes=46)).timestamp())}")
        phone.wait_for_notification("Record today's spending", seconds=90)
    finally:
        phone.set_clock(time.time())


def main(apk: str, folder: str, *wanted: str) -> int:
    phone = Phone(Path(folder))
    phone.adb("logcat", "-c", check=False)
    phone.pop_ups(False)
    failed = []
    for name in wanted or STORIES:
        began = time.time()
        print(f"* {name}: {(STORIES[name].__doc__ or '').strip()}", flush=True)
        try:
            STORIES[name](phone, apk)
            crash = phone.crashes()
            if crash:
                raise Problem(f"Hisab stopped:\n{crash}")
            print(f"  fine ({time.time() - began:.0f} s)", flush=True)
        except (Problem, subprocess.SubprocessError, StopIteration, ValueError, KeyError, IndexError, OSError) as problem:
            failed.append(name)
            print(f"  FAILED after {time.time() - began:.0f} s: {type(problem).__name__} {problem}", flush=True)
            if problem.__context__:
                print(f"    First: {type(problem.__context__).__name__} {problem.__context__}", flush=True)
            print(phone.crashes())
            try:
                phone.shoot(f"failed-{name}")
            except Exception:
                traceback.print_exc()
            phone.shell("cmd statusbar collapse; settings put system user_rotation 0", check=False)
            try:
                # The next story isn't to stumble over what this one left open.
                phone.measure()
                phone.open()
                leave(phone)
            except (Problem, subprocess.SubprocessError):
                pass
        phone.adb("logcat", "-c", check=False)
    print(f"{len(failed)} failed: {', '.join(failed)}" if failed else "All fine.")
    return 1 if failed else 0


def show(shots: Path, widest: int = 540) -> None:
    """The pictures (and films, and pictures for the store as they are) in the log itself: a log can be read where files can't be fetched."""

    def put(kind: str, name: str, data: bytes) -> None:
        print(f"@@{kind} {name} {len(data)}")
        print("\n".join(re.findall(".{1,960}", base64.b64encode(data).decode())))
        print("@@end", flush=True)

    for picture in sorted(shots.glob("*.png")):
        if picture.name.startswith("store-"):
            put("file", picture.name, picture.read_bytes())
        else:
            put("picture", picture.stem, subprocess.run(["convert", str(picture), "-resize", f"{widest}x", "-quality", "62", "jpg:-"], capture_output=True).stdout)
    for film in sorted(shots.glob("*.mp4")):
        put("file", film.name, film.read_bytes())


if __name__ == "__main__":
    if sys.argv[1] == "--pictures":
        show(Path(sys.argv[2]), int(os.environ.get("WIDEST", "540")))
        sys.exit(0)
    sys.exit(main(*sys.argv[1:]))
