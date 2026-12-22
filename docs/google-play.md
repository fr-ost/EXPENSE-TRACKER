# Putting Hisab on Google Play

What to do, in order, with every text to paste. Google moves and renames the
pages of the [Play Console](https://play.google.com/console) now and then;
the names here are from December 2026.

You need:

| What | Where it is |
| --- | --- |
| **hisab.aab**, the file Google takes | The newest [release](https://github.com/fr-ost/EXPENSE-TRACKER/releases/latest) of this repository (needs the signing key, see the [README](../README.md#android-app)) |
| Icon, feature graphic, screenshots | [`docs/play/`](play/) |
| Name and descriptions | [`docs/play/listing.md`](play/listing.md) |
| Privacy policy | <https://github.com/fr-ost/EXPENSE-TRACKER/blob/main/docs/privacy-android.md> |
| **sms-permission.mp4**, a video of SMS reading for one form | The same release; see [step 5](#5-the-sms-form) |

Two things can't be changed later: the app's id, **`io.github.fr_ost.hisab`**
(`hisabApplicationId` in `android/gradle.properties`), and that the app is
free.

Google's own help pages couldn't be opened while this was written: what is
said here about their rules comes from search results. Open these four before
you fill in the forms, and go by them where they say something else:
[SMS permissions](https://support.google.com/googleplay/android-developer/answer/10208820),
[the form for them](https://support.google.com/googleplay/android-developer/answer/9214102),
[user data and what an app has to say first](https://support.google.com/googleplay/android-developer/answer/10144311),
[financial features](https://support.google.com/googleplay/android-developer/answer/13849271).

## 1. Your account

- Choose a **Personal** account. A budgeting app doesn't need an organization.
- It costs US$25, once; Google doesn't take prepaid cards. You have to be 18
  or older.
- Google checks who you are: an ID card, passport or driving licence, and a
  bill or bank statement with your address, not older than 90 days. Name and
  address must match your Google payments profile letter for letter.
- It also asks you to open the Play Console app on a real phone (Android 10
  or newer).
- Your name, country and a **contact email** are shown to everyone on Google
  Play. An address made for the app keeps your own out of it.

## 2. The privacy policy needs your name

At the end of [`privacy-android.md`](privacy-android.md), under *Contact*, two
things stand in square brackets: put the developer name and the contact email
from step 1 there, and push it. Google rejects a policy that names nobody.
The rest of it is the text the app shows; a test compares the two.

Never give Google the website's `/privacy` page: that one is about the
website, which does keep data on a server.

## 3. Create the app, and its forms

**All apps → Create app**: name *Hisab: SMS expense tracker*, language
*English*, **App**, **Free**, and tick the declarations.

Then **Policy and programs → App content**, one form after another:

| Form | Answer |
| --- | --- |
| Privacy policy | The address in the table above |
| Sign-in details | *All functionality is available without special access* |
| Ads | No |
| Content rating | Category *utility, productivity or other*; every question **No** |
| Target audience | *18 and over* only |
| Data safety | Does your app collect or share any of the required user data types? **No** |
| Government apps | No |
| Financial features | **My app doesn't provide any financial features** |
| Health | No health features |
| Advertising ID | The app doesn't use it |

Why these are true:

- **Data safety.** Google counts data as collected when it leaves the phone.
  Hisab has no internet permission, so nothing can. A backup goes only where
  you put it with Android's own file picker; if that is Google Drive, it is
  you handing it to Drive, not Hisab.
- **Financial features.** The list is about banking, loans, payments, trading
  and advice. Hisab only keeps your own notes of your money. Don't tick
  *Financial advice* or *Other*: a real financial feature needs an
  organization account.

## 4. First release: your own phone

**Testing → Internal testing → Create new release.** This is also the way to
get Hisab onto your phone: Play Protect blocks apps that read SMS when they
come from a browser, never the ones from Google Play.

1. Accept **Play App Signing** (Google keeps the key your copies are signed
   with; ours only proves that an upload comes from you).
2. Upload **hisab.aab**.
3. The Console now says the app asks for SMS and opens the
   [form in step 5](#5-the-sms-form). Fill it in; nothing can be released
   before it.
4. **Testers → Create email list**: add your own Google address (and a few
   helpers, but not the testers of step 7).
5. **Save**, **Review release**, **Start roll-out**.
6. Open the **opt-in link** on the phone, accept, and install Hisab from Play.

If an older Hisab is already on the phone: make a backup file in it, uninstall
it, install the one from Play, and restore the file.

## 5. The SMS form

**App content → Sensitive permissions and APIs → SMS and Call Log.** Hisab
asks for `RECEIVE_SMS` and `READ_SMS`. Google allows them only for a few
uses; this is one of them. It can take **up to several weeks** to be looked
at, so do it early.

- **What the app uses them for:** *SMS-based money management*. Nothing else.

- **Describe the feature:**

  > Hisab is an expense tracker that fills itself in from the SMS that banks
  > and mobile wallets send when money moves. That is the main purpose of the
  > app: the person turns it on in the first minute, and from then on every
  > card payment, transfer, cash withdrawal, salary, fee and balance is
  > recorded without typing.
  >
  > RECEIVE_SMS: when an SMS arrives, Hisab checks on the phone whether it
  > comes from a bank or wallet and is about money. If so, it records the
  > transaction, its fee and the balance reported, and shows a notification.
  > This has to work while the app is closed. READ_SMS: when the person asks
  > for it, Hisab reads the bank and wallet messages of the last 30 days, so
  > the ledger doesn't start empty, and it picks up messages that arrived
  > while Hisab couldn't run or wasn't allowed to read them.
  >
  > Messages from people and verification codes are ignored and not kept.
  > Nothing leaves the phone: the app has no internet permission and there is
  > no server and no account.
  >
  > There is no other way to do this. Banks and wallets in Bangladesh offer
  > no interface an app could ask, an SMS is the only record they send, the
  > SMS Retriever and User Consent APIs only cover one-time codes, and typing
  > every payment by hand is the work the app exists to take away. People who
  > decline can still paste a message or type entries.

- **Video:** a link to an unlisted YouTube video. The one to upload is
  **sms-permission.mp4** of the same [release](https://github.com/fr-ost/EXPENSE-TRACKER/releases/latest)
  as the bundle: an emulated phone, using that very version with invented
  messages. If Google wants another one, it has to show: opening Hisab for the
  first time, the page that says what is read (long enough to read it),
  **Agree**, Android's own question, Hisab being closed, a bank SMS arriving,
  the notification, the new entry and balance, **Read the last 30 days**, and
  on a fresh install that Hisab goes on after **Not now**.

- **Instructions for the reviewer:**

  > There is no sign-in. Open Hisab and press Start. On "Let Hisab record
  > from your SMS" press "Turn on automatic reading", read what is said,
  > press Agree and allow SMS. Follow the steps to the end. Then send the
  > phone this SMS, from any sender name or short code (not a phone number):
  >
  > Tk 500.00 spent at SHWAPNO on your A/C **4567. Avl Bal Tk 9,500.00
  >
  > On an emulator: adb emu sms send 16216 "Tk 500.00 spent at SHWAPNO on your A/C **4567. Avl Bal Tk 9,500.00"
  >
  > A notification says what was added or that a message is waiting; the
  > entry is on the first page, or under More > Import SMS when Hisab has no
  > account for that bank yet. Without SMS access, the same text can be
  > pasted there.

## 6. The store page

**Grow users → Store presence → Main store listing**: the texts from
[`docs/play/listing.md`](play/listing.md), and from [`docs/play/`](play/):

| Field | File |
| --- | --- |
| App icon | `icon-512.png` |
| Feature graphic | `feature-graphic.png` (or `feature-graphic-dark.png`) |
| Phone screenshots | `screenshots/1-…png` and on, in that order |

Category **Finance** (if Google asks for an organization account because of
it: **Productivity**), and the contact email from step 1.

## 7. Twelve testers, fourteen days

A new personal account can publish to everyone only after a **closed test**:
at least **12 people** who stay opted in for **14 days in a row**. Ask 15 or
more; somebody always leaves, and their days don't count then.

1. Wait until the SMS form is approved.
2. **Testing → Closed testing → Create track**, promote the internal release,
   add the testers' Google addresses, send them the opt-in link. Somebody
   who is in the internal test has to leave that first.
3. Give them things to do: turn on SMS reading, add an account, pay
   something, look at a report, make a backup. Write down what they say;
   Google asks how you found them, what they tried and what you changed.

## 8. Everyone

After the 14 days: **Dashboard → Apply for production**, answer the
questions, wait about a week. Then **Production → Create new release** with
the same bundle.

## Every later version

A push to `main` that changes `android/` builds a new `hisab.aab` with a
higher number and puts it on the releases page. Upload it as a new release in
the track you use, and don't leave an old one on a test track you no longer
use: Google looks at those too. When what Hisab reads or keeps changes, change
the privacy policy (the app shows the same text) and the SMS form with it.

## If Google says no

| They write | What helps |
| --- | --- |
| SMS isn't a core feature | Appeal with the description from step 5, and check that the name, the first lines of the listing, the first two screenshots and the video are about SMS |
| The disclosure isn't prominent | Name the place: it opens in the first minute, right after Start, before Android asks. It is also in the video |
| The video doesn't show it | Record again with the page held for ten seconds and Hisab visibly closed before the message comes |
| An organization account is needed | *Financial features* must say none; change the category to Productivity |
| The privacy policy is missing something | It must name you, with an email; the text in the app must be the same |

## The copy on GitHub

The releases page has the same version as **hisab.apk**. It carries our own
signature, not Google's, so Android won't update one copy with the other;
move with a backup file. Play Protect blocks it on most phones when it is
downloaded in a browser, because it reads SMS; that is a rule for all such
apps, and turning Play Protect off for it is a bad idea. From a computer,
`adb install hisab.apk` works.

From 2027 on, Android will install apps from outside Play only when their
developer is verified. Creating the app in the Play Console does that for the
Play copy; for the GitHub copy, add its key under the app's developer
verification page in the Console.
