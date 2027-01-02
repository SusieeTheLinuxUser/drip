# Drip

Android app that finds subscriptions in a bank statement and shows what they cost. Version 0.5.0 (10) adds foreign prices, free or gifted months, home screen widgets and backup files.
Keep this file short and current; it is the handoff between tools.

## Plan
- Subscriptions only for v1. General spending comes later, if at all.
- Kotlin + Jetpack Compose, local SQLite through Room. Flutter adds a layer and notification
  access needs native code anyway; a Rust core is more build work for little gain.
- Banks: mBank first, others later.
- Order: 1) mBank CSV import, detection, manual add, home, calendar, detail screen. 2) Reading
  notifications from bank and mail apps. 3) Widget, price-rise alerts.
- No live bank sync and no mailbox login. People sign up with several mail accounts;
  the bank charge is the common point for all of them. Each subscription has optional fields for
  email and where it was bought (Google Play, web, in the app), plus an optional cancellation link and note.

## Code
Package `io.github.susieethelinuxuser.drip`, one module (`app`). Build steps are in CONTRIBUTING.md.
- `core/`: plain Kotlin, no Android imports, unit-tested. `MbankCsv` reads files, `Merchants` cleans names,
  `Detector` scores, `Reconciler` links guesses to stored subscriptions, `Duplicates` handles overlapping files,
  `Period`/`Schedule` do the date maths, `BlockMap` lays out the home screen, `Brands` is the service list.
- `data/`: Room. A rejected subscription stays as a row with status `REJECTED`; that is how corrections are remembered.
  Saving edits confirms ordinary suggestions. Plan and cancellation questions still require explicit review.
  Every import runs detection over the whole history again.
  Bump Repository.RULES_VERSION for detection changes. On startup refreshRules rescans once per version. No Room schema change.
- Rules v2 release orphaned links and exclude refunded debits from search and settlement. Keep rejected links and the previous charge date for cancellation checks. Preserve saved February renewals. Ask about possible annual switches even on a manual monthly plan.
- Payment search groups outgoing payments offline. Keep links, currencies and anonymous store prices separate. DetectionReport only emits counts, fixed outcomes and optional catalogue names.
- Use ButtonGap for stacked actions. Payment rows announce link status. Rejected links stay read-only to preserve corrections.
- Plan changes are limited to known non-store services near the expected billing date. A possible annual switch needs review. Keep parallel products separate. HistoryCorpusTest and PlanTest use synthetic data.
- `ui/`: Compose, one activity, a small back stack in `App.kt`, no navigation library. Save payment selections by transaction ID. Refresh the visible day on date, clock and time zone broadcasts.
- Charge reminders use one inexact local alarm. Recheck active, unstopped rows on delivery. Keep settings, muted IDs and delivered ID/date pairs in private preferences. Test date changes in core/ReminderTest.
- A foreign price lives in `priceMinor`/`priceCurrency`. `minor`/`currency` stay what the card was charged, so totals and matching don't change. Imports only update `minor`.
- Free or gifted months move `anchor` to the first payment (`freeUntil`) with `anchorPaid` off. `SubscriptionRow.startingOn` is the only place that sets them. Silence during them is not a question.
- `data/Backup.kt` is the backup file. It must stay readable by older versions, because that is the only way to downgrade. Every new column goes in as an optional field with a default (BackupTest checks the schema). Raise FORMAT only when an old version would misread the file. Restore keeps row IDs and replaces everything under the reminder lock.
- `Widgets.kt` uses plain RemoteViews, because Glance brings WorkManager and a network permission. It redraws on database changes while the app runs, and at midnight through an inexact alarm.
- `AppLock.kt` locks on `onStop`, except for rotation. The screens leave composition while locked and come back through a SaveableStateHolder, so anything worth keeping needs `rememberSaveable`. Android checks the owner; there is no own PIN. Without a phone screen lock Drip opens, so nobody is shut out.
- Build type `fast` is the release build with a debug signature. Use it for speed checks.

## mBank history (synthetic tests only)
- [mBank history FAQ](https://www.mbank.pl/indywidualny/aplikacja-i-serwis/pytania-i-odpowiedzi-serwis/historia-w-serwisie-transakcyjnym/) confirms CSV, HTML and PDF. [Statement FAQ](https://www.mbank.pl/pomoc/faq/oferta-indywidualna/uslugi/szyfrowane-wyciagi/) confirms the same formats. Exact HTML structure is assumed. Read simple tables offline, reject PDF and archives.
- [Bank forum reply](https://wykop.pl/wpis/57883877/mbank-potrzebuje-zestawienie-ostatnich-12-wplywow-) distinguishes a filtered list from full history. [Lista operacji](https://pkg.go.dev/github.com/tatenadev/x/banking/mbankcsv) has account, category, amount and balance.
- [Synthetic fixtures](https://github.com/Utopia-USS/cashu/tree/main/connectors/mbank-csv/fixtures) and [YNAB converters](https://github.com/xBartosh/ynab-importer/tree/HEAD/src/service/converters) show booking-first history with a currency preamble and short lists. [Legacy fixture](https://github.com/urbudget/urbudget/blob/d503bd7a42ef03b501b0b38061a84c6f48150573/shared/fixtures/bank-files/pl-mbank-legacy.csv) has operation date first.
- [Public parser tests](https://github.com/Clatir/FinancialIntel/blob/61accf19812f062dd03ede316c60c070cca69c29/tests/unit/mbank.test.ts) show card, BLIK and DATA TRANSAKCJI wording. [CSV example](https://mksiegowa.pl/www/pl/doc/legacy/ImportMbank) shows separate type, title and payee. Credit card wording and merchant-after-date are synthetic regressions.
- Match Polish labels in any order. Prefer operation date. Debit and credit totals are summary fields. Never infer amounts from position or balances. Additional synonyms, separators and BOM-marked UTF-16 are defensive coverage. Default to strict UTF-8 then windows-1250.
- FileLayout prints only allowlisted labels and masked shapes. Individual header words require explicit selection. Never include a filename or transmit a preview.
- Unclear amounts, dates or currencies make a row unreadable and are shown to the user. Validate space-separated thousands with AmountInput.ungroup before removing spaces.
- Google Play charges may name only Google. Never merge them into one subscription; ask the user.

## Design
`design/sketch-2.html` is the approved direction. Give each subscription its own branded tile.
Use monthly cost for area, flatten only to keep tiles readable, and show the actual share. Dark and light.

## Rules
- No internet permission, no analytics, no account.
- Never commit real bank data. Test files are made up.
- Detection: same merchant + regular interval + similar amount gives a score. High score is added,
  medium asks the user, low is ignored. `DetectionCorpusTest` prints how many made-up histories come out right. Remember every correction. Never hide a guess as a fact.
- Keep only real cancellation pages in `Brands`. When unsure, leave the URL out.
- In `Brands`, distinguish direct cancellation pages from account pages. Keep the official help URL in
  `CancelSteps` and instructions in both locales. Unverified services get general advice. Store billing wins.
- Reports open GitHub. Only an exact catalogue name may be prefilled. Never send user-entered or bank data.
- Room schema 2 adds nullable cancellation fields and schema 3 adds foreign prices and free months, both via auto-migration. Keep exported schemas and test upgrades.
- Record verified vector sources, versions, licences and adaptations in `licenses/simple-icons.md`. A missing icon shows a letter.
  Check the icon's source too: "Max" there is a music program, not HBO Max.
- Store money as whole minor units (grosze, cents) with a currency code, never as floating point.
- Speed is a feature: check scrolling and cold start on a release build, not debug.
  An emulator without a real GPU spends most of a frame on graphics: read the app's own time from a trace (`atrace`), not from `gfxinfo`.

## Git
`dev` is the working branch, PRs go into it. `main` is releases.
- Follow CONTRIBUTING.md for releases. Keep the application ID and signing certificate fixed. Only tag commits on main.
- The personal F-Droid repo serves the GitHub APK alongside Pterodactyl Mobile. Keep both fastlane locales current.
- F-Droid reads store texts from the release tag.
