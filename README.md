# Drip

Drip is a free Android app that shows what your subscriptions cost and when the next charge is due. You can add subscriptions by hand regardless of which bank you use.

## Install

1. On your phone, tap [Add to F-Droid](https://fdroid.link/#https://susieethelinuxuser.github.io/fdroid/repo?fingerprint=2114A3D71296AC8E8CA4A158DA5AA493E1DDB4F4A71EF173702BFAE18B71773D) and confirm. If you already added the repo for Pterodactyl Mobile, skip this step.
2. Refresh F-Droid, search for **Drip** and tap **Install**. Leave the repo enabled for updates.

Without F-Droid, download the APK from [GitHub Releases](https://github.com/SusieeTheLinuxUser/drip/releases/latest). Both sources use the same signature. The earlier test app (fast) keeps its data separately.

## What it does
- Lets you add and edit subscriptions by hand without a bank statement.
- Finds weekly, monthly, quarterly and yearly subscriptions in a supported statement. See [Known limits](#known-limits) for bank support.
- Checks saved payments again after detection changes. Search imported payments from Add to create or link a missed subscription.
- Asks you to review uncertain matches.
- Remembers your corrections, so the next import doesn't ask again.
- Shows monthly and yearly totals, a calendar of charges, price changes and where to cancel.
- Keeps the price the service asks for, such as $9.85, next to what your card was charged in your own currency. Edit a subscription and pick another currency. The next statement updates the converted amount.
- Handles free and gifted months. Set when they start and how many there are. Drip shows the first payment date and leaves the subscription out of the monthly total until then.
- Has two home screen widgets, **Monthly total** and **Next charges**. Anyone who sees your home screen can read them.
- Offers optional **Charge reminders** on Home. Choose 1, 3 or 7 days ahead. The defaults are 3 days for weekly, monthly and quarterly charges, and 7 for yearly charges. A week of notice becomes one day for weekly charges. Mute individual subscriptions on their detail screens.
- Aims for 10 am local time. Android may delay delivery. Drip catches up before 8 pm and skips past charges. Tap a single reminder for cancellation options or a group for the calendar.
- Opens direct cancellation pages or shows instructions first. Choose Google Play or Apple when editing a subscription to use that store instead. You can save your own web link and note.
- Saves everything to one backup file and restores it, on this phone or another one. Open **Add**, then **Back up or restore**. Restoring replaces what is in the app.
- Can lock itself. Turn on **App lock** under **Add**, and Drip asks for your fingerprint, face or phone PIN whenever you open it or come back to it. It uses the phone's own screen lock, so there is no extra password. Amounts are hidden from the list of recent apps. Widgets and reminders still show names and amounts.
- Offers **Report a problem** under **Add** and a link to flag incorrect cancellation steps in each guide.
- Works in English and Polish, in light and dark.

## Privacy
Reminders use Android notifications and restart after reboot. After you unblock notifications, Android 9 and newer notify Drip directly. Android 8 checks again the next morning or when you open Drip. The private notification includes names and amounts. Drip provides a neutral version for Android to show when sensitive lock-screen content is hidden.

Your statement, notes and subscription history stay on the phone. There is no account, no analytics and no internet permission, and the build fails if a library tries to add one. Android's cloud backup and device transfer are turned off, because the data comes from a bank. Uninstalling the app deletes everything, so save a backup first. Android can't install an older version over a newer one. To go back, save a backup, uninstall, install the older version and restore. This works from 0.5.0 on.

A backup is a plain JSON file without a password. It holds your payments, account endings, emails and notes. Keep it private and never attach it to a report.

You can preview and copy a detection report after import. It includes counts and optional names from the built-in service list. Untick names you want to hide. Nothing is sent automatically.

Cancellation links open outside Drip. Reports open a public GitHub form for you to review and submit. Only a matching built-in service name can be prefilled in a cancellation report. Never post bank files, account numbers, real amounts or screenshots containing them.

## Known limits
- Statement import currently supports only mBank CSV files and simple HTML tables. More banks are planned. The reader was written from public descriptions of the format and tested with made-up files.
- Banks often show only "Google Play" for anything bought there. Drip splits those charges by amount and date, and asks when it can't tell them apart.
- There are no exchange rates offline, so each currency has its own total. A converted amount (≈) is the last one your bank charged or the one you typed. If you change the price, Drip suggests a new one at the same rate.

## Building
See [CONTRIBUTING.md](CONTRIBUTING.md).

## License
MIT, see [LICENSE](LICENSE). The Onest font (SIL Open Font License) and the brand icons (simple-icons) have their own terms in [licenses](licenses). Brand names and logos belong to their owners and are only used to name the services.
