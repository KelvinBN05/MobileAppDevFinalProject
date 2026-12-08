# Crew

Kotlin / Jetpack Compose meal and workout tracking with Firebase authentication, Firestore crew features, and local DataStore settings.

## Build

Open this directory in Android Studio. Use JDK 21 and install Android SDK 37. Add the Firebase Android configuration for `edu.virginia.cs4720.crew` as `app/google-services.json` (ignored by Git). Enable Email/Password authentication and Firestore in the matching Firebase project.

From this directory:

```sh
./gradlew assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.

Without Firebase configuration the app shows setup instructions. It does not use the old demo login.

## Implemented on kelvin-logging

- Manual meal logging, serving quantities and nutrition totals.
- Barcode scanning with Google Code Scanner and Open Food Facts lookup; manual fallback.
- Workout exercises, sets, reps, kg/lb entry, saved templates, rest timer.
- Today date filtering, edit/delete, summary sharing.
- DataStore goals, sharing defaults, weight units.

## Verification still required

Compilation and device behavior are not yet verified. The assistant environment prevents Gradle's local daemon socket from opening. Recent source changes have passed `git diff --check` only.

1. Build locally and fix compiler errors before merging.
2. Test Firebase with two accounts: private logs, shared posts, edits/deletion, permissions and crew changes.
3. Test scanner cancellation/unavailable services, missing products and network failures.
4. Test rotation/backgrounding during drafts, timer, editing, lookup and saving.
5. Check workout leaderboard reconciliation after deleting workouts; currently deletion does not decrement weekly totals.
6. Shared post cleanup currently targets the user's current crew; historical crew transitions need review.
7. Food lookup supports barcode and explicit name searches; verify serving basis and missing nutrition before saving.
8. Finish project webpage and generate the final APK after checks pass.

The rest timer displays completion in the app; it does not send a background notification. Workout exercise/set drafts use SavedStateHandle for process recreation; other form fields and the rest timer use saved Compose state. Test recreation on a device before delivery. Nutrition lookup supplies per-100g/ml values; verify the package and fill missing fields before saving.

## GitHub build checks

The Android build workflow runs on pushes to `main` / `kelvin-logging` and on pull requests. It compiles the debug APK and runs unit tests. Open the repository's **Actions** tab to inspect the result and download the APK or test reports. A successful build without `google-services.json` validates compilation, but that APK shows Firebase setup instructions; it is not the configured demo APK. Firebase/device integration still requires local testing with your project configuration.
