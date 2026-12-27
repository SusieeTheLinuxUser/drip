# Contributing to Drip

## Build and test
You need JDK 17 and the Android SDK with platform 37 (`ANDROID_HOME`, or `sdk.dir` in `local.properties`).

```sh
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # unit tests, no phone needed
./gradlew lintDebug              # warnings count as errors
./gradlew checkDebugNoInternet   # fails if the merged manifest asks for network access
./gradlew assembleFast           # release build signed with your debug key, for speed checks
```

CI runs the tests, lint and the debug build on every pull request.

## Where things are
- `core/` is plain Kotlin without Android: statement reader, merchant names, detection, dates, block layout. Most tests are here.
- `data/` stores transactions and subscriptions with Room and runs an import from start to end.
- `ui/` is Jetpack Compose. `design/sketch-2.html` is the design it follows.

A new bank is a new `StatementParser`. A new service is one entry in `core/Brands.kt`.
When you change detection, check the totals that `DetectionCorpusTest` prints before and after.

## Pull requests
- Branch from `dev` and open PRs into `dev`. `main` is for releases.
- Keep PRs small and say what changed and why.
- AI-assisted PRs are welcome; say which tool you used.
- Never put real bank data in code, tests, issues or screenshots. Use made-up samples.
