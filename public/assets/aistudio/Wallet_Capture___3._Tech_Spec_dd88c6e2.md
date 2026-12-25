# Wallet Capture — 3. Tech Spec

*Personal project · Draft v1 · 6 Dec 2026 · Android app*

## Summary

A native Android app that listens to payment notifications, stores each one locally first, turns it into an expense through a background pipeline, and writes the result straight to the existing Firestore database. The listener does almost nothing; all real work happens in WorkManager so that a killed or slow process never loses a payment.

## Stack

- **Language and UI:** Kotlin, Jetpack Compose, Material 3, Navigation Compose, single-activity
- **Async:** Kotlin coroutines and Flow
- **Local storage:** Room (outbox and parse queue only; Firestore is the source of truth)
- **Background work:** WorkManager
- **Backend:** Firebase Android SDK (Authentication, Firestore, Storage), accessed through the Firebase BoM
- **Location:** Google Play services FusedLocationProvider
- **Dependency injection:** Hilt
- **Camera and media:** system photo picker and CameraX (phase 2)
- **Min SDK:** 26. **Target SDK:** the current stable level. The app is sideloaded, so Play Store target-level deadlines do not apply, but runtime permission behavior should still be tested on the target level.
- **Distribution:** signed APK installed directly

The project starts as a single Gradle module organized by package. Splitting into modules is not worth it for a one-person app.

## Architecture

```
Payment app posts notification
        ↓
CaptureListenerService  (thin: filter, store, return)
        ↓
Room: raw_captures  (status NEW)  +  one-shot location request
        ↓
ProcessCapturesWorker  (WorkManager)
   1. parse        regex per app, AI fallback
   2. dedup        key/cooldown, then semantic
   3. rules        my rules → merchant memory → AI/location guess
   4. persist      Firestore batch: capture + expense + summary
   5. notify       quiet notification, only if I need to look
```

### Package layout

```
app/
  capture/     listener service, allowlist, location
  parser/      per-app parsers, normalizer, AI fallback client
  pipeline/    workers, dedup, rule engine, merchant memory
  data/        Room, Firestore repositories, models, summary writer
  notify/      notification channels, actionable notifications
  ui/          screens (today, review, detail, month, rules, health, settings)
  health/      heartbeat, rebind, battery and permission checks
```

## Capture service

`CaptureListenerService` extends `NotificationListenerService`.

On `onNotificationPosted`:

1. Check the package against the allowlist. Ignore everything else immediately. Never read or store notifications from other apps.
2. Read title, text, bigText, subText, `sbn.key` and `postTime`.
3. Skip group-summary notifications and ongoing notifications.
4. Insert a `raw_captures` row in Room with a fresh UUID and status `NEW`.
5. Update the heartbeat timestamp.
6. Start a short coroutine for the one-shot location (see below), then enqueue `ProcessCapturesWorker` as unique work with a `KEEP` policy.
7. Return.

No network calls and no parsing happen in the listener.

### Location

- Use `getCurrentLocation` with balanced accuracy and a timeout of roughly 8 seconds. If it times out, fall back to the last known location and record its age.
- Save the result onto the Room row, then trigger the worker. The row is inserted **before** the location is requested, so a slow or failed location never delays or loses the capture.
- Because the listener runs in the background, Android requires background location access. This app is for personal use, so the permission "Allow all the time" is granted during setup.
- If location is denied or unavailable, the capture still proceeds without it.

## Room schema (outbox)

```
raw_captures
  id (uuid, primary key)
  sourcePackage, sbnKey, title, text, postedAt
  locationLat, locationLng, locationAccuracyM, locationAgeMs
  status: NEW | PARSED | SYNCED | DUPLICATE | IGNORED | FAILED
  attempts, lastError, createdAt
```

A row is deleted from Room only after its Firestore write is acknowledged **and** at least 7 days have passed, so recent captures can be re-processed after a parser fix.

## Processing worker

`ProcessCapturesWorker` runs on any network state, because parsing and rules need no connection. It takes all `NEW` rows in order of `postedAt` and runs them through the stages in the Parser spec. Firestore writes are queued by the SDK when offline and sync later.

If the AI fallback is needed but unreachable, the capture is still saved with `parsedBy = null` and `status = pending`, and a retry job runs when the network returns. The AI path may never block saving a payment.

### Firestore write

One `WriteBatch` per capture contains:

1. `captures/{id}` set
2. `expenses/{id}` set (the expense reuses the capture's ID unless the pipeline links to an existing expense)
3. `summaries/{yearMonth}` increments (only if `type` is `expense`)

The batch is committed and the code does **not** wait for server acknowledgment. Use `metadata.hasPendingWrites` to show sync state. Never use a Firestore transaction in this path, because transactions fail offline.

## Authentication

Sign in with Credential Manager and Firebase Auth, using the **same provider and the same Firebase project** as the web app. The user ID must match, otherwise the app would read and write a different `/wallet/{userId}` path. This is an open item in the brief and must be verified before anything else is built.

## Offline support

- Enable Firestore persistence and set an unlimited cache size.
- A `PeriodicWorkRequest` (and app start) runs a prefetch of the current and previous month of `expenses` and `summaries`.
- UI screens read from Firestore snapshot listeners, which serve from cache when offline.
- A banner reads "Offline — showing saved data" when the SDK reports cache-only snapshots.
- Per-row sync indicator when `hasPendingWrites` is true.

## Reliability against the system killing the listener

A missed notification is lost forever, so reliability is a first-class feature.

1. **Heartbeat.** Store the time of the last notification seen from any app. On app open and in the periodic check, if more than about 12 hours have passed during waking hours, show "Capture may be paused — tap to fix".
2. **Access check.** Verify with `NotificationManagerCompat.getEnabledListenerPackages` that notification access is still granted.
3. **Rebind.** If the listener is not connected, call `requestRebind` and, as a known trick, toggle the service component's enabled state through `PackageManager` to force a rebind.
4. **Battery exemption.** Ask for "Unrestricted" battery usage and, through the OEM's own screens, for autostart and lock-in-recents where the vendor has them. Open the right settings screen directly from the setup checklist.
5. **Boot and update.** Handle `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED` by running the health check and enqueuing pending work.
6. **Periodic health worker** (about every 6 hours) runs steps 1 to 3 and posts a notification if capture appears broken.
7. **Gap detection (phase 2).** Compare against another source such as banking SMS and ask "Did I miss a payment around 12:30?" when something does not match.
8. **Optional foreground service.** Keep as a last resort if the listener proves unreliable on my phone, because it costs a permanent notification.

## Permissions

- Notification listener access (granted by the user in system settings, declared in the manifest with the bind permission)
- `ACCESS_FINE_LOCATION` and `ACCESS_BACKGROUND_LOCATION`
- `POST_NOTIFICATIONS`
- `INTERNET` and `ACCESS_NETWORK_STATE`
- `RECEIVE_BOOT_COMPLETED`
- `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`
- `RECORD_AUDIO` (voice note, phase 2)
- `CAMERA` or the photo picker (receipt, phase 2)
- `READ_MEDIA_IMAGES` (gallery watcher, phase 3 only)

Only request a permission when the feature that needs it is turned on.

## AI fallback

Used only when regex parsing fails or the merchant is unknown. It reuses the existing AI endpoints behind the web app's API base URL, so no new AI backend is needed. Requests are small (notification text, time, optional coordinates) and the response must be strict JSON that is validated before use. The capture path never depends on it. Whether the endpoint requires authentication from the Android client is an open item.

## Privacy and security

- Allowlist-only listening; never store notifications from non-payment apps.
- No notification content is logged to analytics or crash reports. There are no third-party analytics SDKs.
- Raw capture text is stored in my own Firestore under my user path, protected by the security rules in the Data Model spec.
- A "Delete all raw captures older than N days" setting limits how long raw text is kept.

## Testing

- **Parser:** pure Kotlin unit tests with notification fixtures. Every real notification that failed once becomes a permanent test.
- **Pipeline:** JVM tests for dedup, rules and summary calculations (including month boundaries in WIB).
- **Firestore:** emulator tests for batch writes, security rules and offline behavior.
- **Device:** a debug build with a "capture sniffer" screen that lists the package name and text of every incoming notification, so the allowlist can be built from real data. The shell command `adb shell cmd notification post` can inject fake notifications; the debug allowlist includes the shell package for this.
- **Soak test:** run on the daily phone for two weeks and compare against bank statements before adding phase 2 features.

## Build order

1. Project skeleton, Firebase setup, sign-in with the same user as the web app
2. Capture sniffer and Room outbox
3. Parser and dedup for myBCA, with fixtures
4. Firestore write path including summary batch
5. Today screen and transaction detail
6. Rules, merchant memory, and actionable notification
7. Health check and setup checklist
8. Two-week soak test

## Open items

1. Confirm the Firebase Auth provider used by the web app.
2. Phone brand and Android version, to choose the right battery and autostart instructions.
3. Whether the AI endpoints accept calls from the Android app, and with what auth.
