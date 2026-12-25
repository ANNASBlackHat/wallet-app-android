# Wallet Capture (Android)

Mobile companion to **Wallet AI** (`wallet-app-web`), built with Jetpack Compose and Firebase. It automatically captures payment notifications on Android, categorizes transactions with rules/merchant memory/AI fallback, and syncs with the same Firestore database as the web app.

## Configuration

- **Application ID:** `com.annasblackhat.walletcapture` (configured in `app/build.gradle.kts`)
- **Firebase Project:** `mix-project-f3e1b`
- **Firestore Database:** `(default)` (configured in `app/src/main/res/values/firebase_applet_config.xml` and `firebase.json`)

## Setup & Run Locally

**Prerequisites:** [Android Studio](https://developer.android.com/studio)

1. Open this directory in Android Studio.
2. Register the Android app (`com.annasblackhat.walletcapture`) under Firebase project **`mix-project-f3e1b`** and place the downloaded `google-services.json` at `app/google-services.json`.
3. Ensure `app/src/main/res/values/firebase_applet_config.xml` sets `firestore_database_id` to `(default)` so Android reads/writes the same Firestore database as the web app.
4. Set `GEMINI_API_KEY` if using AI fallback parsing.
5. Build and run on an emulator or physical device.

## Firestore Schema

All user data lives under `/wallet/{walletId}`, where `walletId` is resolved by querying `wallet` where `email == user.email` (cached locally in DataStore for offline use) so Android and Web share the same wallet document:

- `wallet/{walletId}/expenses/{expenseId}` — Transactions (`category`, `name`, `quantity`, `unit`, `amount`, `description`, `date`, `yearMonth`, `day`, plus optional `type`, `status`, `source`, `merchant`, `paymentApp`, `paymentId`, `captureId`, `location`, `receiptUrl`, `ruleId`, `updatedAt`)
- `wallet/{walletId}/summaries/{yearMonth}` — Monthly aggregates (`totalAmount`, `categoryBreakdown`, `expenseCount`, `avgPerDay`, `updatedAt`)
- `wallet/{walletId}/captures/{captureId}` — Raw notification captures (Android-only)
- `wallet/{walletId}/merchantMemory/{normalizedMerchant}` — Learned merchant-to-category mappings (Android-only)
- `wallet/{walletId}/rules/{ruleId}` — Auto-categorization rules (Android-only)
- `wallet/{walletId}/places/{placeId}` — Saved geofenced places (Android-only)

## Deploying Firestore Rules

```bash
firebase login
firebase deploy --only firestore:rules --project mix-project-f3e1b
```

To run the Firestore security rules tests locally against the emulator:

```bash
firebase emulators:exec --only firestore "node --test firestore.test.js"
```
