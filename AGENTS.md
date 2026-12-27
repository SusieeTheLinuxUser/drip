# Drip

Android app that finds subscriptions and shows spending. Status: planning, no code yet.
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
  email and where it was bought (Google Play, web, in the app), with a cancel link where one exists.

## mBank CSV (from other projects' parsers, not checked against a real export)
- Find the table by its `#Data operacji` header, not by line number; the text before it varies.
- Several layouts exist (with and without `#Saldo po operacji`). Usually split by semicolons.
- Try strict UTF-8, then fall back to windows-1250.
- Google Play charges may name only Google. Never merge them into one subscription; ask the user.

## Design
`design/sketch-2.html` is the approved direction. Home is a block map: block area
matches monthly cost, in the service's own colour and logo. Dark and light.

## Rules
- No internet permission, no analytics, no account.
- Never commit real bank data. Test files are made up.
- Detection: same merchant + regular interval + similar amount gives a score. High score is added,
  medium asks the user, low is ignored. Remember every correction. Never hide a guess as a fact.
- Store money as whole minor units (grosze, cents) with a currency code, never as floating point.
- Speed is a feature: check scrolling and cold start on a release build, not debug.

## Git
`dev` is the working branch, PRs go into it. `main` is releases.
