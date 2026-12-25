# Wallet Capture — 5. UI/UX Spec

*Personal project · Draft v1 · 6 Dec 2026 · Jetpack Compose, Material 3*

## Design stance

The best screen in this app is the one I never open. Most of the experience happens in notifications; the app itself is for review, correction, setup and checking that capture is healthy. Every screen must make the common action (confirm, or change the category) possible in one tap.

## Principles

- **Silent by default.** Confident captures are saved without any interruption.
- **One tap to finish.** Category chips, not forms.
- **Never at the register.** Questions come later, at calm moments (see Nudges).
- **Fast to correct.** Editing or deleting is always one tap from the list.
- **Honest about state.** The app always shows whether capture is healthy, whether data is offline, and whether a write is still syncing.
- **Indonesian money formatting.** Amounts are shown as `Rp 47.500` using the id-ID locale. Dates and times use WIB.

## Navigation

Single activity with Navigation Compose and a bottom bar with four destinations:

1. **Today**
2. **Review**
3. **Month**
4. **More** (Rules, Places, Health, Settings)

A badge on Review shows the number of pending items.

## Screens

### 1. Setup checklist (first run, and reachable from Health)

A short checklist where each row shows done or not done and opens the correct system screen:

1. Sign in (same account as the web app)
2. Notification access
3. Location "Allow all the time"
4. Post notifications
5. Battery usage set to Unrestricted
6. Autostart and lock in recents (shown only for phone brands that need it, with a direct link)
7. Choose which payment apps to listen to (allowlist toggles)

The app is usable once rows 1 to 3 are done. Anything missing keeps a small warning on the More tab.

### 2. Today

- Header: today's spending total, and the count of captured items.
- List of today's transactions, newest first. Each row: merchant or name, category chip, amount, time, and a small status marker (pending, synced, not synced).
- A banner at the top when Review has items waiting.
- Tapping a row opens Transaction detail. Swiping a row right confirms it; swiping left deletes it, with an Undo snackbar.
- Transfers and top-ups appear in a muted style with a "not counted" label, and a one-tap "Count as expense".
- Empty state: "Nothing captured yet today. Payments will show up here by themselves."

### 3. Review

The place where my effort goes, if any is needed.

- A card stack of pending items, one at a time: amount, merchant, time, a small map thumbnail if there was a location, and the app's guess.
- Primary row of category chips (the three most likely, then "Other").
- Actions: Confirm guess, Edit, Voice note, Photo receipt, Not an expense, Delete.
- Swipe right = confirm the guess. Swipe left = open edit.
- A progress label such as "3 left".
- Empty state: "All caught up."

### 4. Transaction detail and edit

Fields: amount, merchant, name, category, description, date and time, type (expense, transfer, top-up, income, cash withdrawal), and a read-only block showing the captured text and where it was captured.

Actions:

- **Make a rule from this** (see Rules)
- **Always use this category for this merchant**
- **Add receipt photo** or **Voice note** (phase 2)
- **Split into items** (phase 2): shows scanned items; a balancing "Adjustment" row is added automatically if the items do not equal the captured total
- **Delete**, with a confirmation

Every save writes the expense and the summary change together, as specified in the Data Model spec.

### 5. Month

A native view of the same data the web dashboard shows, read from the `summaries` document: total, category breakdown, daily trend, and the comparison with the previous month. It is intentionally simple. The web app remains the place for deep analytics. A "Recompute month" action sits in the overflow menu.

### 6. Rules

- List of rules with an on/off switch, ordered by priority, drag to reorder.
- Create or edit a rule with a plain-language builder:
  - **When:** merchant contains, amount equals or between, type, at a place, time of day, day of week
  - **Then:** set category, set name, set description, mark as expense or transfer, confirm automatically, or ignore
- "At a place" lets me choose from saved places or drop a pin using the current map position, with a radius slider.
- A **Test** button replays the rule against my last 50 captures and shows what would have matched, before I save it.
- Rules can also be created from a transaction ("Make a rule from this"), with the conditions prefilled and editable.

### 7. Places (phase 2)

Saved places with a name, a pin and a radius. Offered quickly from a transaction: "Save this place".

### 8. Health

One screen that answers "is capture working?"

- Status line: healthy, or "Capture may be paused"
- Last notification received, and last successful sync
- Notification access, location and battery status, each with a fix button
- Count of unparsed captures, opening a list to inspect and correct
- Pending-sync count
- Debug builds only: the **capture sniffer** (every incoming notification with its package and text, with a button to add that package to the allowlist and a button to save the text as a fixture)

### 9. Settings

Allowlist toggles, raw capture retention in days, learned merchants list (edit or delete), delete all raw captures, sign out, and default currency format.

## Notifications

The app owns three channels with different importance levels.

### Capture prompt (low importance, silent)

Shown only for pending items, and only at calm moments.

- Title: `Rp 47.500 · Indomaret`
- Body: the best guess, for example "Groceries?"
- Actions: the top two category chips, **Edit** (opens the detail screen), and **Voice** / **Photo** where supported
- Tapping a chip confirms immediately and removes the notification. The notification must also update to a brief "Saved as Groceries" and then disappear.

### Digest (default importance, once per day)

At about 21:00 WIB, only if items are pending: "4 payments today, 2 need a look." Tapping opens Review.

### Health alert (high importance, rare)

"Capture may be paused — tap to fix." Opens Health.

## Nudge timing

The app should never ask while I am likely to be at the counter.

- A new pending item does not trigger a prompt right away.
- It is shown the next time I unlock the phone after at least 10 minutes have passed since the payment, or at the daily digest, whichever comes first.
- If I already dismissed the prompt for an item, it only reappears in the digest and Review.
- A maximum of three prompts per hour, to avoid a flood on shopping days.

## Offline and sync states

- **Offline:** a thin banner, "Offline — showing saved data". All edits still work and are queued.
- **Not yet synced:** a small cloud icon on the row while `hasPendingWrites` is true. It disappears when the server acknowledges.
- **Sync problem:** if writes stay pending for a long time, Health shows a count and a retry action.
- **No cached data:** on a fresh install without a connection, show "Connect once to load your data" instead of an empty list.

## Error and edge states

- Amount could not be parsed: the item appears in Review as "Couldn't read this" with the raw notification text and an amount field to fill in.
- Two captures merged with low confidence: Review shows "Possible duplicate" with the two items side by side and a Keep both option.
- Location missing: the detail screen simply omits the map; nothing else changes.

## Compose structure

- One `MainActivity`, a `NavHost`, and a screen composable per destination, each with a `ViewModel` exposing a single `UiState` as a Flow.
- Reusable components: `AmountText`, `CategoryChipRow`, `TransactionRow`, `StatusMarker`, `SyncBadge`, `EmptyState`, `RuleBuilder`.
- Material 3 with dynamic color, light and dark themes, large touch targets (at least 48 dp), and support for TalkBack labels on every action.
- All amount formatting goes through one function so it cannot differ between screens.
- Data comes from repositories that expose Firestore snapshot listeners as Flow, so cached and live data use the same path.

## Phase 2 UI additions

- Home screen widget for a quick voice note
- Pocket cash card on Today ("Cash on hand: about Rp 180.000"), with a one-tap "Roughly how much is left?" prompt
- Split-bill state on a restaurant transaction, showing incoming transfers netted against the bill
- Weekly summary card on Month

## Open items

1. Interface language: English labels with Indonesian money formatting, or fully Indonesian. This decides the string resources from day one.
2. The category list: must match the web app exactly so chips and the web dashboard agree.
3. Whether the Month screen should be built at all in phase 1, since the web app already provides it. It can be a simple summary or left out until needed.
