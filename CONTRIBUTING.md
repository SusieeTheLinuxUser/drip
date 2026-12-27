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

## Releases

1. Bump versionName and increase versionCode in `app/build.gradle.kts`. Add `changelogs/<versionCode>.txt` under both locales in `fastlane/metadata/android/`.
2. Merge through dev, then merge dev into main. On the released main commit run `git tag -a v0.3.1 -m 'Drip 0.3.1'` and `git push origin v0.3.1`, substituting the new version.
3. Check the Release workflow and download the published APK. Verify with `apksigner verify --print-certs drip-v0.3.1.apk` (use the downloaded filename). Every signer’s `certificate SHA-256 digest` must be `e86b337682a665635dc0a057e999dd3400cb79b2ac85dc4786469511804537db`.
4. For the first release, deploy the [two-app publisher](https://github.com/SusieeTheLinuxUser/fdroid/pull/3) to main in the F-Droid repo after the signed APK is available. The daily job then picks up new versions. To publish immediately run `gh workflow run publish.yml -R SusieeTheLinuxUser/fdroid --ref main`. Confirm both apps appear.

Only the tag workflow needs the Actions secrets `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD` and `ANDROID_KEY_ALIAS`. It decodes the PKCS12 file outside the checkout and sets `ANDROID_KEYSTORE_PATH` for Gradle. Never commit signing material. Use `assembleFast` for local tests.
