# Wallet Capture — 2. Data Model Spec

*Personal project · Draft v1 · 6 Dec 2026 · Shared by the Android app and the Wallet AI web app*

## Purpose and rules of compatibility

The Android app writes straight to the same Firestore database as the Wallet AI web app. This spec adds to the existing schema without breaking it.

- Existing fields keep their meaning. Nothing is renamed or removed.
- All new fields on `expenses` are **optional**. When a field is missing, the web app and any reader must treat it as: `type = expense`, `status = confirmed`, `source = manual`.
- Both clients (web and Android) must follow the **summary rules** in this document, because no server code maintains them.

## Existing schema (from the Wallet AI README)

```
/wallet/{userId}
  /expenses/{expenseId}
    category: string
    name: string
    quantity: number
    unit: string
    amount: number
    description: string
    date: timestamp
    yearMonth: string   // "YYYY-MM"
    day: number
  /summaries/{yearMonth}
    totalAmount: number
    categoryBreakdown: { [category]: number }
    expenseCount: number
    avgPerDay: number
```

## Additions

### 1. New optional fields on `expenses`

```
type:        "expense" | "transfer" | "topup" | "income" | "cash_withdrawal"
status:      "pending" | "confirmed"
source:      "manual" | "ai" | "notif"
merchant:    string            // cleaned display name, e.g. "Indomaret"
paymentApp:  string            // e.g. "mybca"
paymentId:   string            // groups all item rows of one real-world payment
captureId:   string            // id of the raw capture this came from
location:    GeoPoint          // where the payment happened
receiptUrl:  string            // Firebase Storage path
ruleId:      string            // rule that decided category/name, if any
updatedAt:   timestamp
```

For a captured payment with no items yet: `name` = cleaned merchant, `quantity` = 1, `unit` = "pcs", `amount` = the notification total, `paymentId` = the expense's own ID.

### 2. `captures` (raw log, new)

`/wallet/{userId}/captures/{captureId}`

The immutable record of what the phone actually showed. It exists so that parser bugs can be fixed later by re-processing, and so that duplicates can be traced.

```
sourcePackage: string
sbnKey:        string          // Android notification key
rawTitle:      string
rawText:       string          // full text incl. bigText
postedAt:      timestamp
createdAt:     timestamp
parserVersion: number
parsedBy:      "regex" | "ai" | "manual" | null
parsed: {
  amount:     number | null
  currency:   string
  merchantRaw: string | null
  type:       string | null
  confidence: number           // 0..1
}
location: { lat, lng, accuracyM, ageMs } | null
status:   "new" | "parsed" | "linked" | "duplicate" | "ignored" | "failed"
expenseId:   string | null
duplicateOf: string | null     // captureId of the kept capture
```

**ID rule:** `captureId` is generated once on the phone (UUID) when the Room row is created, and reused as the Firestore document ID. Retried writes are therefore idempotent and can never create two documents.

### 3. `merchantMemory` (learned mapping, new)

`/wallet/{userId}/merchantMemory/{normalizedMerchant}`

```
displayName: string
category:    string
count:       number           // times confirmed
lastAmount:  number
medianAmount: number          // rough, for "unusual amount" checks
updatedAt:   timestamp
```

Created or updated when I confirm or correct a category. `normalizedMerchant` is defined in the Parser spec.

### 4. `rules` (my own rules, new)

`/wallet/{userId}/rules/{ruleId}`

```
name:      string
enabled:   boolean
priority:  number             // lower runs first
stop:      boolean            // stop evaluating after this rule matches
when: {                       // all present conditions must match
  merchantContains?: string
  merchantEquals?:   string
  package?:          string
  type?:             string
  amountEquals?:     number
  amountMin?:        number
  amountMax?:        number
  place?:            { lat, lng, radiusM }
  hours?:            { from: number, to: number }   // WIB, 0-23
  weekdays?:         number[]                        // 1=Mon..7=Sun
}
then: {
  category?:    string
  name?:        string
  description?: string
  type?:        string       // e.g. force "transfer" or "expense"
  confirm?:     boolean      // true = skip asking me
  ignore?:      boolean      // drop the capture entirely
}
```

The evaluation order and precedence are defined in the Parser spec.

### 5. `places` (saved places, new, phase 2 UI)

`/wallet/{userId}/places/{placeId}` with `name`, `lat`, `lng`, `radiusM`, `defaultCategory`. Rules can reference a place by its coordinates; this collection only makes them reusable.

## Time and money conventions

- `date` is a Firestore timestamp of when the payment happened (the notification's post time for captured items).
- `yearMonth` and `day` are **always computed in Asia/Jakarta (WIB, UTC+7)**, from `date`. A payment at 00:30 WIB must never land on the previous day or month because of UTC.
- `amount` is a positive number in IDR, stored as an integer or a number with at most two decimals. Currency symbols and separators are stripped during parsing.

## Summary rules (both clients must follow these)

A summary document `summaries/{yearMonth}` is a cache of the expenses in that month. It counts a row **only if `type` is `expense` (or missing)**. Pending rows do count, because the amount is known even if the category is still a guess.

Every change to an expense is written together with its summary change in **one `WriteBatch`**:

- **Add:** `totalAmount += amount`, `expenseCount += 1`, `categoryBreakdown[category] += amount`.
- **Delete:** the reverse of add, using the stored values of the deleted row.
- **Edit:** read the old row, then remove the old contribution and add the new one. If the amount, category, type or `yearMonth` changed, this may touch two summary documents.
- **Type change** (for example transfer to expense) counts as add or delete of that row's contribution.

### Implementation notes

- Use `FieldValue.increment` for numeric changes, so concurrent writes from web and Android do not overwrite each other.
- Address the breakdown with `FieldPath.of("categoryBreakdown", category)`. A plain dotted string breaks when a category name contains a dot.
- **Do not use Firestore transactions.** They need a server round trip and fail offline. Batches with increments queue and sync later.
- For an edit, read the old document from the local cache (`Source.CACHE`) so it works offline.
- If a category count drops to zero or below, keep the key (value 0). Readers should ignore zero entries.
- `avgPerDay` cannot be incremented. Recommended: derive it when reading (`totalAmount` divided by elapsed days for the current month, or days in month for past months). Until the web app does that, the Android app also writes `avgPerDay` in the same batch using the cached total plus the delta. This is best effort.

### Repair action

Because there is no server job, summaries can drift (a failed batch, a bug, or an old web-app code path). The Android app provides **"Recompute month"**: query all expenses with that `yearMonth`, aggregate them locally using the rules above, and overwrite the summary. Run it on demand, and automatically for the current month if a quick check (`count` query against `expenseCount`) disagrees.

## Itemizing a captured payment

When a receipt is scanned later, the single captured total is replaced by item rows:

1. Delete the placeholder total row.
2. Create one row per item, all with the same `paymentId` and `captureId`.
3. If the items add up to less or more than the captured total (tax, rounding, discount), add one balancing row named "Adjustment" so the payment total still matches the notification.
4. All of this, plus the summary changes, goes in one batch.

This prevents double counting the same payment.

## Indexes

Keep the two existing composite indexes. Add:

- `expenses`: `status` ascending, `date` descending (review queue)
- `captures`: `status` ascending, `createdAt` ascending (unprocessed and failed captures)

Single-field lookups on `paymentId` and `captureId` use Firestore's automatic indexes.

## Security rules

One user owns everything under their path.

```
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    match /wallet/{userId}/{document=**} {
      allow read, write: if request.auth != null
                         && request.auth.uid == userId;
    }
  }
}
```

If stricter validation is wanted later (for example, `amount` must be a positive number), add it per collection. Storage rules for receipts mirror the same ownership check on `wallet/{userId}/receipts/*`.

## Offline behavior

- Firestore local persistence is on by default on Android. Set the cache size to **unlimited** so old months are not evicted.
- On app open, and from a periodic background job, prefetch the current and previous month of `expenses` plus their `summaries` so they are in the cache.
- Never wait for a write to be acknowledged while offline. Show a small "not synced" indicator using `metadata.hasPendingWrites`.
- The capture pipeline keeps working offline because it first stores to the local Room outbox (see Tech Spec).

## Migration

No migration is required. Existing documents stay valid under the default-value rules. The web app can adopt the new fields gradually: first ignore non-`expense` types in totals, then show `status`.

## Open items

1. Confirm how the web app currently calculates `avgPerDay`, and whether it reads the stored value.
2. Confirm the web app treats a missing `type` as an expense.
3. Decide whether `category` is a free string or a fixed list in the web app, so the Android chips match it exactly.
