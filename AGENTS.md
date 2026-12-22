<!-- BEGIN:nextjs-agent-rules -->

# This is NOT the Next.js you know

This version has breaking changes — APIs, conventions, and file structure may all differ from your training data. Read the relevant guide in `node_modules/next/dist/docs/` (resolved from this file's directory; in monorepos the `next` package may not be visible from the repo root) before writing any code. Heed deprecation notices.

This block is written and re-added by `next dev` — verify at `node_modules/next/dist/server/lib/generate-agent-files.js`. Removing it from a diff only re-creates the uncommitted change; committing it with your work keeps the tree clean.

<!-- END:nextjs-agent-rules -->

# Project notes (Hisab)

- Every row belongs to one user (`userId`), and nobody may ever see or change
  another user's rows. Every service takes a `UserId` first (branded; it comes
  from the session via `authed()` / `loadPageContext()`, never from request
  input) and puts it in every query: `where: { id, userId }` in Prisma,
  `x."userId" = ${userId}` for each table or view read in raw SQL. Names and
  keys are unique per user; references between rows are composite foreign keys
  on `(userId, id)`, so the database refuses one user's entry on another's
  account or category. Nothing cascades from `User`: `deleteUserData` removes
  a user's rows in order. `tests/unit/user-scope.test.ts` (reads the source)
  and `tests/integration/isolation.test.ts` (two users) guard this — extend
  the second with every new service.
- The transaction ledger is the only source of truth for balances. Never add a
  stored balance column; derive from the `LedgerEntry` view.
- Known balances are anchors: the opening balance and each balance update
  (`BalanceCheckpoint`, manual or from an SMS). The `BalanceCorrection` view
  derives the correction that makes each hold, so entries dated before one
  never change the balance after it. Filter that view (and `LedgerEntry`) by
  `userId`, and by `accountId` for one account: both are in every PARTITION
  BY, so it is then computed for that user's (that account's) rows only.
- Order within a day is (date, `at`, rank, createdAt): `at` is the time, else
  the hidden `loggedTime` ("HH:MM:SS", set only when an untimed entry is
  recorded on its own date, via `loggedTimeFor` and the server clock), else
  '24:00'; rank puts the opening first and a checkpoint after the movements at
  the same moment. `src/lib/known-balance.ts` mirrors this for UI hints.
- `Transaction.affectsBalance = false` keeps an entry in reports (ExpenseEntry /
  IncomeEntry) but out of every balance.
- Money: `NUMERIC(14,2)` in SQL, decimal strings in TypeScript, `bigint` minor
  units for arithmetic (`src/lib/money.ts`). Never do money maths in floats.
- Income / spending / transfer classification is defined once: the SQL views in
  the migrations and `isRecognizedExpense` in `src/lib/domain.ts`.
- Currencies: analytics take a `Conversion` (`services/currency.ts`): totals in
  the main currency, each amount converted at its rate and rounded on its own
  (`ROUND(amount * fx.rate, 2)` joined on the `ratesTable`); a currency without
  a rate is left out. A rate is the owner's (`ExchangeRate`) or else the latest
  conversion transfer's. A plain currency code means just that currency.
  `convertMoney` does the same maths in TypeScript.
- Spending is for `PERSONAL` or `FAMILY` (`ExpenseScope`, no third value), and
  budgets are per scope (`ScopeBudget`, effective-dated), never per category.
- New transactions start on an account in the type's usual currency
  (`User.incomeCurrency` / `expenseCurrency`, null = main; `defaultAccountId`)
  until an account is picked by hand.
- Transaction entry rules live in `resolveEntry` (`src/lib/server/services/transactions.ts`).
- Every page calls `loadPageContext()`; every API handler is wrapped in
  `authed()`. Both hand over the signed-in `userId` to pass to the services;
  `authed()` also limits writes per user (`takeWrite`).
- People sign in with Google only (`auth/google.ts`: authorization-code flow
  with PKCE, state and nonce; the ID token is verified with `jose`). A user
  is their Google `sub` (`User.googleSub`), never their email. The first
  sign-in creates the user with the starter categories (`signInWithGoogle`,
  `DEFAULT_CATEGORIES`) and the browser's timezone. The one row without a
  `googleSub` is the owner from the password days: the verified Google
  address in `OWNER_EMAIL` takes it over. There are no passwords anywhere.
  E2E tests sign in through `tests/e2e/fake-google.mjs` (`GOOGLE_TEST_ORIGIN`,
  tests only).
- The app lock is a PIN of the user's own (`auth/pin.ts`, scrypt hash on
  `User`). Without one nothing locks. With one, a session starts locked after
  sign-in, on "Lock now" and after `autoLockMinutes` idle; wrong PINs are
  counted per user with growing waits; a forgotten PIN is removed only from a
  session Google has just signed in and the PIN hasn't opened yet
  (`canResetPin`).
- Backup and restore (`src/lib/backup.ts`, `services/backup.ts`): a backup is
  one JSON file of everything a user has recorded (never the PIN, the Google
  id or sessions). A restore replaces the user's data in one transaction and
  treats the file as untrusted: every row is checked against the same rules
  as the database's CHECK constraints, every reference must resolve inside
  the file, and every row gets a new id — so a file restores into any account
  and can never point outside itself. `createdAt` is kept (it orders entries
  at the same moment); the balances recorded in the file are compared after
  the restore. A new table or column that holds user data must be added to
  the export, the restore, `deleteUserData` and `tests/integration/backup.test.ts`
  (its round trip compares whole ledgers).
- Google Drive backups (`services/drive.ts`, `drive/client.ts`): opt-in, one
  permission only (`DRIVE_SCOPE`, the app's hidden folder), asked for through
  the same OAuth callback as sign-in (`pending.drive`) and kept only when it
  is for the Google account the user signs in with. The refresh token is
  stored sealed (`drive/tokens.ts`, key derived from the client secret) in
  `DriveBackup`. `ensureDailyBackup` runs after a page is sent (`after()` in
  `loadPageContext`), claims its turn in the database, skips an unchanged or
  empty ledger, and keeps the newest ten files. A restore from Drive first
  saves the present to Drive. Never revoke an earlier token when a new one
  arrives: Google withdraws the whole grant, the new token included — only
  `disconnectDrive` / `removeDriveBackups` revoke. The server never stores a
  backup. Tests run against `tests/e2e/fake-google.mjs`, which also stands in
  for Drive; keep it as strict as Google.
- SMS import: the parser (`src/lib/sms/parse.ts`) is pure and client-side;
  account/category suggestions live in `src/components/sms/sms-suggest.ts`;
  the server (`src/lib/server/services/sms.ts`) re-validates through
  `resolveEntry`, keys each message `sms:<fingerprint>:<part>` (0 transaction,
  1 fee, b its balance update; unique per user) and flags likely duplicates via the
  `TransactionLeg` view. An SMS balance replaces the account's balance
  (`saveSmsCheckpoint`): the newest message — none sent later, no manual
  update for a later moment — is anchored at the moment it is read, so the
  account shows exactly that; an older one stays history at its own moment
  (`messageDate` / `messageTime` keep when it was sent). A message that only
  reports a balance is saved by `saveSmsBalances` with `reportedAt`. A
  reported balance is recorded only with its own
  transaction and deleted with it (`deleteTransaction`): on add, on a repeat
  of a message added earlier ("exists", or `saveSmsBalances`), or when a
  flagged duplicate is confirmed with `sameAs` (the recorded transaction takes
  the message's key, date and time). Card limits are never balances, nor is a
  minimum, loan, bonus or previous balance (`other_balance`).
  A message is a verification code only when it hands one over (`givesCode`):
  the number is right beside the code's name, or a one-time code is spoken of,
  no money has moved yet and there is a number that is nothing else. Safety
  warnings ("Never share your OTP") are left out of the reading, and a message
  that speaks of a one-time code in any other way is never certain.
  Add new message formats as parser tests first (`tests/unit/sms-parse.test.ts`).
- Automatic SMS import from a linked phone (server side): a `Device` hands
  bank and wallet messages to `POST /api/devices/inbox` (`deviceAuthed()`:
  its token, no session). Linking: a signed-in browser asks for a one-time
  code (`startDeviceLink`, 10 minutes, once), the phone exchanges it for a
  token (`completeDeviceLink`, limited like failed sign-ins). Tokens and codes
  are stored only as SHA-256; a token can hand messages in and nothing else.
  The website itself offers no linking: Settings lists the phones only while
  one is linked, to remove it, and `/privacy` (about the website alone) says
  what is kept of them.
  `receiveSms` (`services/sms-inbox.ts`) reads each message with the browser
  importer's own code (`buildItem` / `itemPayload` from
  `components/sms/sms-model.ts`, so keep those free of browser-only work at
  import time) and the same `importSms` / `saveSmsBalances`: certain → added;
  not a transaction → dropped, never stored; anything else → `SmsInbox`,
  shown on Import SMS. Every way a message gets dealt with in `sms.ts`
  removes it from `SmsInbox` (`stopWaiting`). Phones and waiting messages go
  with the user (cascade), like sessions; they are not ledger data, so a
  backup and restore leave them out. The Android app in this repository no
  longer links to the site (below); this stays for other clients.
- The Android app (`android/`) is an app of its own, fully offline: no
  server, no account, no INTERNET permission (CI fails if one slips in with a
  library). `android/core` is the ledger in plain Kotlin, testable on any JVM;
  `android/app` is the app: `data/` (`Store`, one SQLite table of JSON
  records; `Repository`, the only way to change them; `Book`, everything the
  screens read, worked out once per change), `phone/` (SMS, notifications,
  reminder, widget, quick tile, crash log) and `ui/` (one folder per page;
  `Page`, `kit/` and `theme/` are shared: build screens from them).
- Keep `android/core` a faithful port of the website: money as `Long` paisa,
  the rules of the SQL views (`Ledger`, `KnownBalance`), `resolveEntry` as
  `Edits`, recurring, budgets, analytics, the backup file (the website's
  `hisab-backup` v1, read as untrusted), and the SMS reader, suggestions and
  import rules. When a website rule changes, change the port and its tests;
  the SMS fixtures (`android/core/src/test/resources/sms-*.json`) are made by
  running the website's own reader over its test messages: regenerate them
  (`npx vitest run tests/unit/sms-fixtures.test.ts -u`), never edit them by
  hand. That test fails while they are out of date.
  Different from the website on purpose: a month or year that isn't over is
  compared with the same days of the one before (`Before.of`, on the overview
  and in reports); an account's money in and out leaves its balance
  corrections apart; a report opens with a `Statement`, from everything you
  had to everything you have, which must add up to the paisa on the page, in
  the PDF and in the workbook; what a recurring transaction adds, and what was
  entered ahead of its day, counts from the start of that day
  (`Ledger.START_OF_DAY`), so a balance checked or reported that day has it in
  it; a recurring payment whose SMS came in the week before its date is that
  entry, isn't added again (`Recurrings.paidEarly`) and no longer counts as
  still to come (`recordedEarly`); the balance an SMS reported goes along when
  its entry gets another account.
- On top of the website's SMS rules the phone has its own, because nobody
  looks on while it adds (`SmsCheck.kt`): a doubt (a sender it hasn't added
  from before, an unclear or called-off message, an offer) keeps a message
  waiting; the two halves of a transfer between own accounts become one
  transfer when linked, and a message linked to a recorded entry brings its
  fee; what the person deleted is not brought back by the same message.
  `SmsFilter.kt` decides which messages are read at all (a business sender,
  about money, never a code).
- `SmsParser` stays the website's reader, word for word. What it can't read
  is put into words it knows first (`SmsCheck.WORDS`: "C/B", "AC ***9876",
  the wallets' Bangla), and it only gets the sentences about the transaction,
  not the offer, the safety line or the next due date beside it. So always
  read through `SmsCheck.read`, also a message kept as an entry's note. A new
  wording goes there, with a test in `SmsWordsTest` or `SmsEverydayTest`.
- Savings, a loan, a card's bill and the person's own cash brought to the
  bank are neither spent nor earned: the first message of each kind waits
  and says why, and how the person recorded it is repeated from then on
  (`SmsCheck.kindOf`, `learned`).
- Money to "bKash 01711…" or "BRAC Bank A/C ***7788" is a transfer only when
  that account is the person's own. A number not seen before waits and is
  named in the doubt (`SmsCheck.strange`); how the person recorded it is
  remembered by that bank or wallet and number (`SmsImport.OTHER_SIDE`, in
  `rememberedAccounts`) and repeated.
- A payment that is recorded already is found by `SmsImport.findSimilar`: the
  same account, way and amount within a day, or within a week (`PLANNED_DAYS`)
  of a recurring entry or one entered ahead that no message has told of yet.
  Two messages about one account with other transaction numbers or another
  balance after them are two payments (`isAnother`). A message linked to an
  entry that another one made, and a balance the person left out, are noted
  as deleted records under their own key, so that reading the message again
  brings nothing back. When a transfer is recorded, the message of its other
  side that came first and waits is read again and joined (`Repository.settle`).
- An SMS that has just come is stored first (`Store.arrive`) and read after
  (`SmsReading.readArrived`), so none is lost when Android stops Hisab in
  between; `SmsJob` takes up what was left. Opening Hisab catches up from the
  inbox. Messages the phone should have handed over and didn't are counted
  (`SmsReading.late`): from two on the person is shown how to let Hisab run in
  the background, with their maker's own steps (`PhoneMaker`).
- On the phone every record is `Synced` (stable id, `updatedAt` from
  `SyncClock`, device, `deleted` tombstone without contents). `Edits`,
  `Recurrings` and `SmsImport` are pure and return unstamped records;
  `Repository.commit` stamps and saves them in one go. An `Undo` is refused
  once what it would take back was changed again, its account or category was
  deleted, or another ledger is here (a backup restored, everything erased);
  a notification offers none while Hisab has a lock. Ids that must agree
  between phones are derived (`Ids.stable`): starter categories, backup rows,
  SMS entries (`sms:<fingerprint>:<part>`, the website's fingerprint),
  recurring occurrences, so copies can be merged later (`Sync`). Cloud
  sync is left for later (an earlier Google Drive sync is in git history,
  commit 21c1c92). The app lock and waiting SMS belong to one phone and are
  never in a backup.
- Backups on the phone (`data/Backups.kt`) need neither the internet nor a
  permission: the person picks a file or a folder once, with Android's own
  picker (a memory card, or Google Drive through its app), and Hisab writes
  there after every change: when it goes out of sight, else by `BackupJob`. A
  folder keeps ten dated files; the copies of ten days also stay on the phone.
  A backup that holds what isn't here (by `createdAt`: the last phone's, or
  that of another phone that keeps its own in the same file; `written` marks
  what this phone wrote there itself) and the one from before this phone lost
  records (`loss`) are never written over unasked: `held` says so, and only
  `save(over = true)`, the person's own yes, does it, for that place alone. The
  copies on the phone wait for the person's word that nothing is missing
  (`nothingIsMissing`, on the overview and the backup page). A restore keeps
  what it replaces first, to undo it and as that day's copy.
- A message along the bottom (`Notices`) outlives the window it was shown in, so
  that turning the phone doesn't take its Undo away: what its button does may not
  hold on to the window, or it says `lasts = false` (one that opens a page).
- Android 8 gives the focus to the first field of every window that opens:
  `leaveFieldsAlone` (`ui/kit/Focus.kt`) keeps the keyboard down there, so a
  field belongs on a page, in an `HSheet` or in a `ConfirmDialog`.
- A phone's clock can go back or be wrong. What is recorded by hand comes after
  the balance its account is known to hold today (`Clock.after`, through
  `Repository.clock(account)`), and a message keeps the network's time where the
  phone has already seen a later day than today (`SmsReading.moment`).
- Traps of the phone: Android's regular expressions are ICU's, not the JVM's;
  `core` may only use what Android 8 has (`android/tools/check-core-apis.py`);
  formatting with the phone's language writes Bangla digits, so numbers and
  dates are written by `Money` and `Words` only; stay on `targetSdk` 36 while
  Google Play allows it (from 37 on, Android holds back SMS that look like
  codes for three hours); a PDF loses the text of digits drawn with a font
  feature, so the even digits are the fonts' own (`android/tools/even-digits.py`,
  after taking new fonts) and `ReportPdf` asks for no feature.
- What Hisab reads and keeps is said in three places that must agree with the
  code and with each other: the disclosure (`ui/sms/SmsAccess.kt`), the policy
  (`ui/about/Policy.kt`; `docs/privacy-android.md` is the same text, and
  `PolicyTest` compares them) and the forms (`docs/google-play.md`). Google
  checks them.
- The app is built and tested by `.github/workflows/android.yml` (the Android
  SDK and Google's Maven aren't reachable from every environment; push and
  read the run): the ledger's tests, also in Bangla, the screens' tests
  (Robolectric), lint, then the signed app on emulated phones, where
  `android/tools/walkthrough.py` uses it like a person (through `phone.py`), with
  real SMS; pictures and films of it are in the run's artifacts and log. A
  screen test that fails says what was on the screen, and with `HISAB_SHOTS`
  (a folder for the tests' pictures) leaves a picture of it (`ScreenTest`). Its
  version is `3.0.<run number + 100>`: Google Play never takes a number twice.
  A push to `main` publishes the result as a release, with the video Google
  asks for beside the app. Signing keys are secrets,
  never in the repository. Publishing: `docs/google-play.md`; the store's
  pictures are made by `scripts/generate-play-graphics.mjs` from those of the
  walk-through's `store` story, the video of the SMS permission by `video`.
- Displaying money (`formatMoney`) must never throw: it runs during render,
  and amount fields hold partial input like "12.". `ResponsiveSheet` wraps its
  content in `SheetErrorBoundary`, so a crash in a form stays in its sheet;
  sheet components are exported through `guardSheet` (the transaction sheet
  sits in a `SheetCrashGuard`), so a crash in a sheet's own render only closes
  that sheet. Error screens show `describeError` and the version, so a
  screenshot is enough to find the cause.
- Phones: never auto-focus a field on a touch screen (`useAutoFocusFields`);
  the keyboard opens on a tap. Sheets drag by the handle only and move for the
  keyboard only on iOS; Android resizes the page (`interactiveWidget` in the
  root layout). Page transitions are CSS (`animate-page-in`): nothing may keep
  a page invisible until JavaScript runs.
- `deploymentId` is Railway's commit SHA (skew protection: an open app reloads
  after a deploy); Settings shows it as the version. Railway deploys `main`.
- The service worker (`public/sw.js`) must never cache pages or API responses.
  Icons are rendered from one drawing: `node scripts/generate-icons.mjs`.
- Sign-in rate limiting keys on the leftmost `X-Forwarded-For` (Railway).
  Next.js fills that header from the socket when absent, so e2e tests simulate
  clients with it. It is per client only: there is no secret to guess, and an
  overall limit would let one client keep everyone out.
- Checks: `npm run lint && npm run typecheck && npm test`; e2e: `npm run build && npm run test:e2e`.
