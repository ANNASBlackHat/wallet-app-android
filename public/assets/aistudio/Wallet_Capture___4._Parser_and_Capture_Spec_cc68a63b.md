# Wallet Capture — 4. Parser and Capture Spec

*Personal project · Draft v1 · 6 Dec 2026 · Turns raw notifications into expenses*

## Status of real samples

Only **one real notification** exists so far, from the myBCA app:

> You spent IDR 50,415.00 at account transfer

Everything else in this spec about other banks and e-wallets is a design for how they will be added, not a claim about their wording. Each new app is added only after I provide real samples. The debug "capture sniffer" screen (see Tech Spec) collects them, and every collected sample becomes a permanent test fixture.

## Pipeline overview

Each raw capture goes through these stages in order:

1. **Filter** by package allowlist
2. **Normalize** text
3. **Parse** amount, merchant and type
4. **Dedupe**
5. **Apply rules** and decide category and name
6. **Decide** whether to ask me
7. **Persist** to Firestore

A failure in any stage never deletes the capture. It stays in the raw log with status `failed`, visible on the Health screen as "unparsed".

## Stage 1 — Filter

- The allowlist is a list of package names. It starts with myBCA, and its real package name is taken from the sniffer, not guessed.
- A notification whose package is not on the list is dropped at the listener and never stored.
- The allowlist lives in the app as data (a JSON asset), so adding an app does not require changing code structure.

## Stage 2 — Normalize

- Join title and text with a separator, collapse repeated whitespace, and keep the original in `raw`.
- Lowercase a working copy for matching.
- Parse amounts with a dedicated number function, never a generic float parse.

### Amount parsing

Indonesian and English formats collide, so the parser must handle both.

- Strip a currency prefix: `IDR`, `Rp`, `Rp.`, `RP`, with or without a space.
- If the number has both `.` and `,`, the **last** separator is the decimal separator.
- If it has only one kind of separator and exactly three digits follow it, treat it as a thousands separator. Otherwise treat it as decimal.
- Drop decimals after parsing if they are `.00` or `,00`.

Required test cases:

- `IDR 50,415.00` becomes 50415
- `Rp25.000` becomes 25000
- `Rp 1.250.000` becomes 1250000
- `Rp 47.500,00` becomes 47500
- `IDR 1,250,000.00` becomes 1250000
- `Rp 12.5` is ambiguous and is flagged with low confidence instead of guessed

## Stage 3 — Parse

### Parser structure

One parser per app, implementing the same interface:

```
interface AppParser {
  fun matches(capture: RawCapture): Boolean
  fun parse(capture: RawCapture): ParseResult
}
// ParseResult: amount, currency, merchantRaw, type, direction, confidence, parserId
```

Parsers are tried in order. The first that matches and returns a valid amount wins. Each parser records `parserId` and a global `parserVersion` is stored with the capture, so old captures can be re-run when a parser improves.

### myBCA parser (the only known format)

Pattern, informally: `you spent <currency> <amount> at <merchant text>`.

```
(?i)^\s*you spent\s+(?<cur>idr|rp\.?)\s*(?<amt>[\d.,]+)\s+at\s+(?<merchant>.+?)\s*$
```

For the sample, this gives amount 50415 and merchant text "account transfer".

Note the important point: the wording says "spent", but the merchant slot says "account transfer". That is a **transfer**, not a purchase, even though the sentence reads like spending. The parser must not trust the verb. It classifies by the merchant text and keywords (next section).

### Transaction type classification

Type is decided by keyword lists on the merchant text and the full message. The lists are data and are extended as new samples arrive.

- **transfer:** transfer, trf, kirim uang, account transfer
- **topup:** top up, topup, isi saldo
- **cash\_withdrawal:** tarik tunai, cash withdrawal, withdrawal, atm
- **income:** received, diterima, dana masuk, terima, masuk
- **expense:** anything else that has a positive outgoing amount

Rules for money moving:

- `transfer`, `topup` and `cash_withdrawal` are **not counted as spending** by default.
- A transfer is not always internal. Paying a person or a small shop by transfer can be real spending. So a transfer is stored as `type = transfer` with `status = pending`, and the app offers a one-tap "This was an expense" action that flips it to `expense`. Rules can automate this (for example, an amount and time that I always pay for a particular thing).
- Cash withdrawals feed the pocket cash bucket in phase 2.
- Income can later be matched against split-bill expenses (phase 2).

### Merchant normalization

Merchant names are used as the key for memory, so the key must be stable.

1. Lowercase, remove punctuation, collapse spaces.
2. Remove noise tokens: `qris`, `pt`, `cv`, `toko`, `ud`, `tbk`.
3. Remove tokens that are only digits and at least three characters long (store or branch codes).
4. Join the remaining tokens with a hyphen.

The cleaned display name is the title-cased version of the original with the same noise removed. If normalization leaves nothing, the key is `unknown`.

### Confidence

Confidence from 0 to 1 combines: amount parsed cleanly (required), merchant present, merchant matched to memory or a rule, and type determined by a clear keyword. Anything below 0.6 is routed to the AI fallback and to the review queue.

## AI fallback

Used when no parser matches, the amount is ambiguous, or the merchant is unknown and no rule applies.

- Input: notification text, post time, and coordinates if available. No other personal data.
- Output: strict JSON with `amount`, `merchant`, `type`, `category` and `confidence`. Reject anything that fails validation, and never accept an amount that differs from a regex-parsed amount.
- Result is stored with `parsedBy = ai` so I can see what was guessed.
- If unreachable, the capture is saved as pending and retried later. Saving is never blocked.

## Stage 4 — Deduplicate

Two layers.

**Layer 1 — same notification posted again.** Many apps post "processing" and then "success", or update the same notification. Within 30 seconds, captures with the same package and the same `sbnKey` are one payment. Keep the one that has a parsable amount and the richest text; mark the others `duplicate` with `duplicateOf`.

**Layer 2 — same payment seen by different apps.** For example a bank app and an e-wallet app both notify. Two captures with the same amount, from different packages, within **2 minutes** of each other are candidates. Keep the one with the more specific merchant. If both look equally good and the amounts are the same, keep the earlier. Flag low-confidence merges in the review queue, because two real purchases of the same amount in two minutes is rare but possible.

A top-up from a bank to an e-wallet creates one outgoing notification (bank) and one incoming one (e-wallet). Both are classified as `topup`, so neither counts as spending. The later spending from the e-wallet is counted once.

## Stage 5 — Rules and decisions

### Precedence for category and name

1. **My rules** (highest)
2. **Merchant memory**
3. **AI guess**
4. **Location heuristics** (saved places, then optionally a nearby-place lookup)
5. **Default:** category "Uncategorized"

### Rule evaluation

- Load enabled rules, sorted by `priority` ascending, and cache them locally so evaluation works offline.
- A rule matches only when **all** the conditions it defines match.
- Conditions available: merchant contains or equals, package, type, amount equals, amount range, place (distance from a point within a radius), hour range (WIB), and weekday.
- Actions available: set category, set name, set description, set type, mark as confirmed, or ignore the capture.
- Matching rules are applied in priority order. A later rule may override fields set by an earlier one, unless the earlier rule has `stop = true`.
- If a rule sets `confirm = true`, I am never asked about that transaction.

Examples of what rules should be able to express:

- Merchant contains "alfa barbershop" sets category to Grooming and name to "Haircut".
- At a saved place (radius 80 m) sets category to a chosen one.
- At a saved place and amount exactly 15,000 sets name to "Parking".
- Type is transfer and amount equals a fixed value sets type to expense and category to a chosen one.

### Learning

When I confirm or change a category, update `merchantMemory` (count, median amount). A merchant with a confirmed count of at least 2 and a consistent category is trusted. From the second confirmation onward, the app can offer "Always use this for this merchant?" and turn the answer into a rule.

## Stage 6 — Decide whether to ask me

Auto-confirm silently (`status = confirmed`) when any of these is true:

- A rule with `confirm = true` matched
- The merchant is trusted in memory and the amount is within about three times its median

Otherwise save as `pending` and let the UI spec decide how and when to ask. Unusual amounts for a known merchant always become pending.

## Stage 7 — Persist

Write the capture, the expense and the summary changes in one batch, as defined in the Data Model spec. Link `captureId` and `expenseId` both ways.

## Reprocessing

When the parser version increases, captures that have `status = failed`, or that produced an expense I have not edited, can be re-run from the raw log. An expense I have edited by hand is never overwritten.

## Fixtures and quality bar

- Every real notification, including ones that failed, is saved as a fixture with its expected result.
- A parser change must pass all existing fixtures.
- Weekly check during the soak test: compare captured totals against the bank statement and list any unexplained gaps.

## Adding a new bank or e-wallet

1. Collect at least five real samples through the sniffer, covering success, transfer, top-up, incoming money, and any "processing" notifications.
2. Add the package to the allowlist.
3. Write the parser and fixtures.
4. Extend the keyword lists if needed.
5. Run the full fixture suite.

## Open items

1. More real notification samples (e-wallets, QRIS merchant payments, and incoming transfers) from the apps I actually use.
2. The real package name of each app, from the sniffer.
3. Whether my usual transfers are mostly internal moves or real payments, which decides how aggressively to auto-classify them.
