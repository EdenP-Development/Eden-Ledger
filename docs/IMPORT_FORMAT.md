# Eden Ledger starter import — v1 (USD)
Purpose: prepare a private, human-reviewable financial plan offline from notes, statements, or manually entered records. The app consumes a JSON document, not a PDF statement or spreadsheet directly. No real financial data belongs in this repository or in CI. Statements are not bundled, uploaded, or retained by the app. Do not include full account numbers, login credentials, addresses, statement images or other unnecessary identifiers. The user reviews all proposed data privately before loading it.

## Example (fictional values only)
```json
{
  "format": "eden-ledger-import",
  "version": 1,
  "currency": "USD",
  "entries": [
    {"id":"sample-pay-1","name":"Weekly paycheck","direction":"INCOME","amountCents":70000,"date":"2027-01-07","repeat":"WEEKLY","estimated":true},
    {"id":"sample-utility-1","name":"Electricity","direction":"EXPENSE","amountCents":null,"date":"2027-01-30","repeat":"MONTHLY","estimated":true}
  ]
}
```

Fields: stable nonempty unique ID (max 80 characters, not an account number), name (max 100), direction INCOME/EXPENSE, amountCents (positive integer cents, max 1,000,000,000, or null if unknown), ISO yyyy-mm-dd date (2000–2100, or null if unknown), repeat ONCE/WEEKLY/BIWEEKLY/MONTHLY/ANNUAL, estimated boolean. Date anchors schedule, monthly day clips to month end. Only current intended entries; historical payment amounts are not automatically current bills. Use multiple distinct names for separate installment schedules. No guessing on missing or contradictory values, and no invented current balances. Pending dates/amounts remain null in source; they appear in preview as requiring review, not zero-dollar or arbitrary-date entries. Correct the document and reimport eligible rows, or add them manually. Preserve file IDs across revisions to prevent duplicate imports.

## Workflow
1. Prepare or update the private JSON file from user-approved sources (never public repo).
2. Open Schedules → Import plan, choose JSON from storage via Android's file picker. No broad storage permission, automatic bank connection, cloud sync or network requirement.
3. Review each ready row, deselect anything not wanted and inspect skipped/unresolved rows. Existing IDs and matching schedule name/direction/date/repeat are skipped rather than overwritten. Separate genuine similar obligations using clearly distinct labels.
4. Confirm selected entries; single normal bounded plan write. Cancel or parse errors change nothing. Reimport does not overwrite prior edits.
5. Adjust individual entries in app; set opening balance manually. Keep original source for unresolved entries. This format is an additive starter import, not full backup/restore, transaction reconciliation, debt ingestion or an audit history. Max 512 KB and 500 proposed rows (combined stored cap 500).

Private review companion can use a plain human-readable table and uncertainty notes, kept outside Git. Actual statement-to-plan extraction requires user-provided or otherwise authorized current records. Never declare a debt active solely from an old note; distinguish confirmed current, estimated, and needs-review.


## Historical actual-payment import — v1 (USD)

After creating the matching bill schedules, use Schedules → Import history. This is a separate additive format for recorded past expense payments; it does not create schedules or change forecast cash flow. Fictional example (the entry ID must exactly match a schedule already in the plan):

```json
{
  "format": "eden-ledger-history-import",
  "version": 1,
  "currency": "USD",
  "payments": [
    {"id":"sample-history-1","entryId":"sample-utility-1","date":"2026-12-15","amountCents":8500,"sourceLabel":"Example utility","reviewNote":"Verify against statement"}
  ]
}
```

Each row contains a stable payment ID, stable expense schedule ID, ISO payment date and positive integer cents. Optional sourceLabel/reviewNote are limited preview text, not stored in the plan. The date must be strictly earlier than both the opening balance date and the bill's first scheduled date. This prevents double counting current scheduled occurrences: record payments on or after either boundary through occurrence adjustments instead. Do not move a real opening balance date merely to force a row through import. Unknown IDs, invalid rows, duplicate IDs or duplicate bill/date/amount fingerprints are skipped for review. Identical same-day/same-amount payments are conservatively skipped even if potentially distinct. Max 512 KB, 1,000 rows per import, 2,000 historical records per plan.

Review each row, select the confirmed payments and save. The app does not verify statements or confirm payee identity. Imported history appears under the bill's History and in recorded expense totals in financial reports. To correct an imported payment, open History → Manage imported payments and explicitly remove it, then import corrected data. Full backups preserve history; removing a bill deletes its imported history too. A schedule's starting date and the opening date cannot be moved into conflicting historical dates while those records remain. No real data or source statements in Git.

## Weekly and biweekly early deposits

Starter imports may optionally specify integer `officialPaydayOffset` (0–3, default 0) for WEEKLY or BIWEEKLY INCOME only. The schedule's `date` is still the expected first deposit, not the official employer payday. A value of 1 displays a separate official date one day later; it does not generate another income transaction. Never assume early funds are guaranteed; change the specific occurrence if payment is delayed. Other frequencies or expenses must use 0. The calendar uses an O marker for the official date even when an actual deposit is moved. There is no automatic holiday calendar or conservative alternate forecast in this version.


## Finite recurring bills

An expense with WEEKLY, BIWEEKLY, MONTHLY or ANNUAL repeat may include optional integer `occurrenceLimit` from 1 to 600. This is the total number of scheduled payments starting with the supplied first date, not a remaining balance or a count that automatically decrements when paid. Null or omission means indefinite recurrence. Final scheduled date must be within the supported date range. Occurrence edits may move actual payment dates; shortening cannot remove a recorded adjustment. Debt-account installment count is separately entered and not inferred or synchronized automatically.
