# Crew — Fitness Tracker & Social Habits App

**CS 4720 Fall 2026 Final Project**  
**Stack:** Kotlin, Jetpack Compose, Firebase Authentication, Cloud Firestore, Android DataStore

Crew is a workout and diet tracker built around small friend groups: log meals and workouts fast, track daily goals, then share progress with a crew who can react and compete on a weekly leaderboard.

---

## Division of Labor

| Area | Owner | Requirements |
|---|---|---|
| **Cloud & Social** | **Shreyes Chekuru** | Auth (R1–R4), Navigation & Theming (N4), Firestore Model & Security Rules, Crew Screen & Leaderboard (R21–R24), Step Count Integration (XP-3) |
| **Logging & Sensors** | **Kelvin** | Log Meal with Barcode Scan & OFF (R10–R14, XP-1, XP-2), Log Workout & Templates & Rest Timer (R15–R20), Today Screen & Share Sheet (R5–R9, XP-5), Settings & DataStore (R25–R26, XP-4) |
| **Together** | **Both** | Interruption & State-survival testing (N1–N3), Release APK (N7), README & AI Usage Notes (N10) |

---

## Features & Requirement Mappings

### Core Features (R1–R26)
- **Auth (R1–R4):** Firebase Email/Password sign-up, sign-in, inline error handling, and password reset. Signed-in users skip straight to Today.
- **Today Overview (R5–R9):** Daily nutrition totals vs goals, today's logged workouts, date picker, edit/delete entries, and summary sharing (XP-5).
- **Log Meal (R10–R14, XP-1, XP-2):** CameraX / ML Kit barcode scanner, Open Food Facts product lookup, manual entry fallback, serving sizes, and default sharing toggle.
- **Log Workout (R15–R20):** Multi-exercise logging with sets/reps/weight (kg/lb), saved templates (R16), rest timer (R17), default sharing toggle (R18), and draft state survival (R20, N1).
- **Crew Social (R21–R24):** Create/join crew (up to 10 members, 6-character invite code), live feed of shared posts, reaction emojis (Strong, Fire, Clap), and weekly leaderboard (resets Monday).
- **Settings (R25–R26):** Daily nutrition & step goals, weight unit preference (kg/lb), default sharing toggles persisted in DataStore (XP-4), sign out, and leave crew.

### Optional Features (100 XP)
- **XP-1 (25 XP):** In-app camera barcode scanning via Google Code Scanner / ML Kit.
- **XP-2 (20 XP):** External API integration with Open Food Facts for barcode and food name nutrition prefill.
- **XP-3 (25 XP):** Step counter hardware sensor integration feeding Today and the Crew weekly leaderboard.
- **XP-4 (15 XP):** DataStore preferences for units, calorie/protein/step goals, and default sharing settings.
- **XP-5 (15 XP):** Share day summary sheet exporting formatted text to other Android apps.

---

## Build & Setup Instructions

### Prerequisites
- **JDK:** Java 21
- **Android SDK:** API 37
- **Firebase Project:** Package name `edu.virginia.cs4720.crew` with Email/Password Auth and Cloud Firestore enabled.

### 1. Firebase Configuration
Place your project's `google-services.json` inside the `app/` directory:
```
app/google-services.json
```
*(Note: `app/google-services.json` is ignored by Git. Without this file, the app displays setup guidance at runtime.)*

### 2. Deploy Firestore Security Rules
Ensure `firebase-tools` is installed and run:
```sh
npx firebase-tools deploy --only firestore --project <your-project-id>
```

### 3. Build Debug APK
```sh
env -u ANDROID_PREFS_ROOT ./gradlew assembleDebug
```
Output APK location: `app/build/outputs/apk/debug/app-debug.apk`

---

## Testing & Verification

### Automated Unit & Security Rule Tests
1. **Firestore Security Rule Tests (43 test cases):**
   ```sh
   cd firestore-tests
   npm install
   npm test
   ```
   Validates every rule path (owner-only private logs, 10-member crew cap, invite code validation, single reaction per user, bounded leaderboard counts, default deny).

2. **Kotlin Unit Tests:**
   ```sh
   env -u ANDROID_PREFS_ROOT ./gradlew :app:testDebugUnitTest
   ```
   Tests step counter math across device reboots, week-start date key logic, and invite code generation formatting.

### Running on Emulator / Device
1. Launch an emulator (e.g., `Medium_Phone` API 35+) or connect a physical device via ADB.
2. Install and launch:
   ```sh
   env -u ANDROID_PREFS_ROOT ./gradlew :app:installDebug
   adb shell am start -n edu.virginia.cs4720.crew/.MainActivity
   ```
*(Note: The hardware step counter sensor is best tested on a physical device, as emulators lack hardware step counter sensors.)*

---

## Architecture & Data Persistence

- **State Survival (N1–N3):** ViewModel + `SavedStateHandle` preserves form drafts (workout sets, meal inputs, crew join codes) across rotation, incoming calls, backgrounding, and process death (`adb shell am kill edu.virginia.cs4720.crew`).
- **Cloud Firestore:** Real-time listeners automatically re-attach on resume. Security rules enforce document schema and access control with no test mode.
- **DataStore Preferences:** Local settings (kg/lb, daily nutrition/step goals, default sharing toggles, step history) are stored asynchronously with Jetpack DataStore.

---

## AI Usage Notes (N10)

Artificial intelligence tools (Google Gemini / Claude in Android Studio) were utilized during development for:
- Writing automated test coverage for Firestore Security Rules (`rules.test.js`) and unit tests (`CrewLogicTest.kt`).
- Assistance with Jetpack Compose Material 3 UI layout structures, edge-to-edge system insets, and state restoration patterns (`SavedStateHandle`).
- Debugging Gradle build toolchain and Kotlin compiler metadata version alignments.
- All AI-generated code was reviewed, refactored to align with existing project conventions, and verified against manual and automated tests.
