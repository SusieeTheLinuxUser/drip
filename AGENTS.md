# Drip

Android app that finds subscriptions in a bank statement and shows what they cost. Release 0.3.1 (5) includes cancellation guides and problem reports.
Keep this file short and current; it is the handoff between tools.

## Plan
- Subscriptions only for v1. General spending comes later, if at all.
- Kotlin + Jetpack Compose, local SQLite through Room. Flutter adds a layer and notification
  access needs native code anyway; a Rust core is more build work for little gain.
- Banks: mBank first, others later.
- Order: 1) mBank CSV import, detection, manual add, home, calendar, detail screen. 2) Reading
  notifications from bank and mail apps. 3) Reminders, widget, price-rise alerts.
- No live bank sync and no mailbox login. People sign up with several mail accounts;
  the bank charge is the common point for all of them. Each subscription has optional fields for
  email and where it was bought (Google Play, web, in the app), plus an optional cancellation link and note.

## Code
Package `io.github.susieethelinuxuser.drip`, one module (`app`). Build steps are in CONTRIBUTING.md.
- `core/`: plain Kotlin, no Android imports, unit-tested. `MbankCsv` reads files, `Merchants` cleans names,
  `Detector` scores, `Reconciler` links guesses to stored subscriptions, `Duplicates` handles overlapping files,
  `Period`/`Schedule` do the date maths, `BlockMap` lays out the home screen, `Brands` is the service list.
- `data/`: Room. A rejected subscription stays as a row with status `REJECTED`; that is how corrections are remembered.
  Every import runs detection over the whole history again.
- `ui/`: Compose, one activity, a small back stack in `App.kt`, no navigation library.
- Build type `fast` is the release build with a debug signature. Use it for speed checks.

## mBank CSV (from other projects' parsers, not checked against a real export)
- Find the table by its `#Data operacji` header, not by line number; the text before it varies.
- Several layouts exist (with and without `#Saldo po operacji`). Usually split by semicolons. Columns are mapped by name.
- Try strict UTF-8, then fall back to windows-1250.
- Unclear amounts, dates or currencies make a row unreadable and are shown to the user. Never guess them.
- Google Play charges may name only Google. Never merge them into one subscription; ask the user.

## Design
`design/sketch-2.html` is the approved direction. Home is a block map: block area
matches monthly cost, in the service's own colour and logo. Dark and light.

## Rules
- No internet permission, no analytics, no account.
- Never commit real bank data. Test files are made up.
- Detection: same merchant + regular interval + similar amount gives a score. High score is added,
  medium asks the user, low is ignored. `DetectionCorpusTest` prints how many made-up histories come out right. Remember every correction. Never hide a guess as a fact.
- Keep only real cancellation pages in `Brands`. When unsure, leave the URL out.
- In `Brands`, distinguish direct cancellation pages from account pages. Keep the official help URL in
  `CancelSteps` and instructions in both locales. Unverified services get general advice. Store billing wins.
- Reports open GitHub. Only an exact catalogue name may be prefilled. Never send user-entered or bank data.
- Room schema 2 adds nullable cancellation fields via auto-migration. Keep exported schemas and test upgrades.
- Icons come only from the simple-icons version named in `licenses/simple-icons.md`. A missing icon shows a letter.
  Check the icon's source too: "Max" there is a music program, not HBO Max.
- Store money as whole minor units (grosze, cents) with a currency code, never as floating point.
- Speed is a feature: check scrolling and cold start on a release build, not debug.
  An emulator without a real GPU spends most of a frame on graphics: read the app's own time from a trace (`atrace`), not from `gfxinfo`.

## Git
`dev` is the working branch, PRs go into it. `main` is releases.
- Follow CONTRIBUTING.md for releases. Keep the application ID and signing certificate fixed. Only tag commits on main.
- The personal F-Droid repo serves the GitHub APK alongside Pterodactyl Mobile. Keep both fastlane locales current.
- F-Droid reads store texts from the release tag. Ship the updated descriptions with the next fixes after 0.3.1 testing. Do not tag a release for these texts alone.
