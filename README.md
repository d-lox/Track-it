<div align="center">

<img src="no.png" alt="TrackIt logo" width="120" />

# TrackIt

**Zero-effort expense tracking for the UPI era.**  
*No manual typing. No raw SMS uploads. Just automatic, offline-first clarity.*

</div>

TrackIt is an offline-first Android expense tracker built with Kotlin and Jetpack Compose (Material 3). It reads bank SMS alerts and UPI history screenshots **on-device**, filters scams and spam, stores everything in a local Room database, and optionally backs up structured ledger rows to Firebase Firestore (Spark / free plan).
<p>
  <img src="https://img.shields.io/badge/Platform-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android" />
  <img src="https://img.shields.io/badge/Kotlin-2.0+-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Cloud-Firebase%20Spark-FFCA28?style=for-the-badge&logo=firebase&logoColor=black" alt="Firebase Spark" />
  <img src="https://img.shields.io/badge/Local%20DB-Room-003B57?style=for-the-badge&logo=sqlite&logoColor=white" alt="Room Database" />
</p>

<p>
    
## Features

| Feature | What it does |
| :--- | :--- |
| **Auto bank SMS parsing** | `RECEIVE_SMS` receiver + manual `READ_SMS` inbox rescan. Only DLT-style bank sender IDs (or your whitelist) are trusted. |
| **Scam & spam gate** | Rejects random 10-digit senders, promo headers, OTP texts, phishing links, APK links and urgency scams. Borderline messages go to **Needs Review** instead of being silently dropped or auto-added. |
| **Batch UPI screenshot OCR** | Pick or share a UPI history screenshot; Google ML Kit Text Recognition runs on-device, lines are grouped into rows by vertical Y-bands, `Failed` / `Pending` / `Reversed` rows are skipped, and you confirm the preview before saving. The image is never stored or uploaded. |
| **Smart deduplication** | Deterministic SHA-256 fingerprint of `amount + direction + minute + account hint` across SMS, OCR and manual entries. |
| **Offline-first** | Room is the single source of truth. Every screen works with zero connectivity. |
| **Optional cloud backup** | Google Sign-In + Firestore sync (`users/{uid}/transactions/{txId}`, `users/{uid}.plan = "free"`). Only structured rows are uploaded — never raw SMS or screenshots. |
| **Screens** | Home Ledger (totals, search, source filters, date-grouped list), Needs Review, Insights (monthly debit/credit + top merchants), Settings (sign-in/sync, SMS auto-sync + rescan, sender whitelist, CSV export, theme). |

## Tech stack

- Kotlin 2.0.21, Jetpack Compose + Material 3 (Compose BOM 2024.12.01)
- MVVM with `StateFlow` + Coroutines
- Room 2.6.1 (KAPT)
- Google ML Kit Text Recognition 16.0.0 (bundled, on-device)
- Firebase Auth + Cloud Firestore via Firebase BOM 33.7.0 (Spark plan friendly)
- AGP 8.5.2 / Gradle 8.7 / JDK 17, `compileSdk` 34, `minSdk` 24

## Project layout

```
app/src/main/java/com/trackit/
├── MainActivity.kt          # Compose navigation shell + permissions + share intent
├── TrackItApp.kt            # Application (DB + Firebase init)
├── FirebaseInit.kt          # Placeholder FirebaseApp / config detection
├── SmsReceiver.kt           # Live SMS broadcast receiver
├── data/
│   ├── Entities.kt          # TransactionEntity, QuarantineSmsEntity
│   ├── Daos.kt              # Room DAOs
│   ├── AppDatabase.kt
│   ├── Fingerprint.kt       # Deterministic dedup hash
│   ├── SmsParser.kt         # Fraud gate + bank SMS parser
│   ├── SmsIngestion.kt      # Shared receiver/scanner ingestion
│   ├── InboxScanner.kt      # READ_SMS inbox scan
│   ├── OcrService.kt        # ML Kit OCR + Y-band row reconstruction
│   ├── FirebaseSync.kt      # Firestore upload (structured rows only)
│   └── SettingsStore.kt     # SharedPreferences (theme, whitelist, toggles)
└── ui/
    ├── TrackItViewModel.kt
    ├── Models.kt
    ├── TrackItTheme.kt
    ├── Dialogs.kt
    ├── Format.kt
    └── screens/             # Home, Quarantine, Insights, Settings
```

## Assets

- `yes.png` → launcher icon only (`mipmap/ic_launcher`, adaptive icon foreground `ic_launcher_foreground`).
- `no.png` → transparent in-app brand logo only (`drawable/no_logo`, used in the Home header / README).

## Build

```bash
./gradlew assembleDebug
./gradlew assembleRelease
```

GitHub Actions (`.github/workflows/build.yml`) builds both debug and release APKs on every push to `main` and uploads them as the `trackit-apks` artifact.

Release signing reads `KEYSTORE_PASSWORD`, `KEYALIAS`, `KEY_PASSWORD` from the environment (optional GitHub Actions secrets); local fallbacks match the committed `trackit-release.jks`.

## Optional Firebase setup (₹0 Spark plan)

TrackIt **compiles and runs 100% offline without Firebase**. To enable Google Sign-In and Firestore backup:

1. Create a Firebase project and an Android app with package name `com.trackit`.
2. Enable **Authentication → Google** and **Cloud Firestore** (Spark plan is enough).
3. Download `google-services.json` and place it at `app/google-services.json` (already in `.gitignore`).
4. Rebuild. The `com.google.gms.google-services` plugin activates automatically when that file exists, and the generated `default_web_client_id` is used for Google Sign-In.
5. Firestore rules (per-user isolation):

```
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    match /users/{uid} {
      allow read, write: if request.auth != null && request.auth.uid == uid;
      match /transactions/{txId} {
        allow read, write: if request.auth != null && request.auth.uid == uid;
      }
    }
  }
}
```

Without `google-services.json`, `FirebaseInit` initializes a placeholder `FirebaseApp`, the app stays fully functional offline, and Settings shows the backup option as disabled.

## Privacy

- SMS parsing and OCR run entirely on-device.
- Raw SMS bodies are discarded after parsing and are never uploaded. Borderline messages stay in the local `quarantine_sms` table until you approve or dismiss them.
- Screenshots are decoded in memory, parsed, and recycled immediately — never stored or uploaded.
- Only structured ledger rows (amount, merchant, direction, timestamp, source) sync to Firestore.
