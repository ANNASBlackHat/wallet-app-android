# Wallet Capture — Product Brief

*Personal project · Draft v1 · 6 Dec 2026 · Owner: Annas*

## Problem

Expense tracking fails at data entry, not at visualization. The Wallet AI web app already supports text, voice and receipt-scan entry, but every one of those still depends on remembering to open the app and enter something. Most day-to-day payments are made by QRIS or a banking app, and each one already produces a success notification on the phone with the amount. If that notification is captured automatically, the only remaining effort is optional enrichment.

## Goal

Every digital payment is captured automatically within seconds, lands in the same Firestore database as Wallet AI, and gets a category and name with as little input as possible.

**Success looks like:** I never manually add a QRIS or bank-app payment again.

## Product principles

1. **Capture is automatic and lossless.** The raw notification is stored before anything else happens. A parsing bug must never lose a payment.
2. **Silent by default.** The app asks only when it is uncertain.
3. **Enrichment is optional and one tap.** Category chip, voice note, receipt photo, edit or delete. Never a form.
4. **Rules beat guesses.** Priority order: my rules, then learned merchant memory, then AI guess, then location heuristics.
5. **One source of truth.** Same Firestore project and user as Wallet AI. The existing web dashboard keeps working unchanged.
6. **Works offline.** Capture never needs a connection, and recent data can be browsed without one.
7. **Personal tool.** Sideloaded APK, no Play Store constraints, broad permissions are acceptable.

## How it works (core loop)

1. A payment succeeds and the banking or e-wallet app posts a notification.
2. The listener stores the raw notification immediately and requests a one-shot location.
3. The pipeline parses amount, merchant and transaction type, removes duplicates, and applies rules.
4. The result is written to Firestore as an expense, together with the monthly summary update.
5. If the app is confident, the entry is confirmed silently. If not, it posts a quiet notification with category chips and Voice, Photo and Edit actions.

## Scope

### Phase 1 — MVP

- Native Android app, Kotlin and Jetpack Compose
- Sign-in as the same Firebase user as the web app
- Notification listener for an allowlist of payment apps (starting with myBCA)
- Raw capture log, parser, and two-layer deduplication
- Transaction types: expense, transfer, top-up, income, cash withdrawal. Only expenses count toward spending totals.
- One-shot location at capture time
- Merchant-to-category memory
- User-defined rules (merchant, location, amount, and similar conditions mapped to category, name and other fields)
- Actionable notification with category chips
- Today screen, Review queue, and transaction edit and delete
- Monthly summary updated by the app in the same write batch as the expense
- Cached data readable offline
- Listener health check

### Phase 2

- Evening digest and delayed nudge
- Receipt photo with AI itemization, and voice notes
- Pocket cash bucket for ATM withdrawals
- Split-bill netting from incoming transfers
- Saved places and rules manager UI polish
- More banks and e-wallets

### Phase 3 — maybe

- E-receipt matching from email (Grab, Gojek, Tokopedia, Shopee)
- Gallery watcher for receipt photos
- Natural-language questions over spending
- Subscription detection and personal price tracker
- Weekly spoken or written summary

### Not doing

- iOS (it cannot read other apps' notifications)
- Play Store release
- Cloud Functions
- Sleep, heart-rate and accelerometer signals
- Nagging prompts at the register

## Decisions already made

- Personal use only, not for sale
- Same Firebase database as the existing Wallet AI web app
- The app writes straight to Firestore, with no API in between
- No Cloud Functions; the app maintains summaries itself
- Jetpack Compose for the UI
- Offline: at minimum, previously loaded data must be readable

## Proposed success metrics

These are my suggested targets, to be adjusted after real use.

- **Capture rate:** at least 95% of payments appear within a minute, checked weekly against bank statements
- **Manual touch:** under 20% of transactions need my input after four weeks of rules and memory building
- **Effort per ask:** a confirmation takes 5 seconds or less
- **Accuracy:** zero double-counted transfers or top-ups in monthly totals

## Key risks

- Phone vendors killing the listener in the background, causing silent gaps
- Notification wording changing without warning
- Background location permission behavior on newer Android versions
- Summary drift, since no server-side function keeps totals consistent (mitigation: a "recompute month" action)
- Two clients (web and Android) sharing one schema and needing identical summary rules

## Open questions

1. Which other banks and e-wallets do I use, and what do their notifications look like?
2. Which phone brand and Android version will run this?
3. Which Firebase Auth provider does the web app use? The Android app must sign in with the same provider to get the same user ID.
4. How does the web app currently compute `avgPerDay` in summaries?
