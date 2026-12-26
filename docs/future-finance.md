# Future financial model for Keevo

This proposal starts from Room 7, financial JSON with readers for logical
versions 1–4, the version 1 portable ZIP with CAS attachments, and the private
financial sync API v1. Sync is opt-in and still under validation for private
deployment. The proposal is for future work. [Development status](estado.md)

## Financial records and money

Keep `Expense` and its stable ID as the purchase record. Add distinct records
for income, purchase installments, card statements, settlements, recurring
rules and their occurrences as each feature is built. Keep monetary rules in
the Kotlin core, enforce links in Room, and show the same filtered set in the
list, chart and drill-down. Preserve the `HOME` wire value for Despesas and keep
Carro scoped to the selected vehicle by default. A combined view requires an
explicit selection. Preserve existing IDs, provenance, service items, historical
discounts, filters and presets. [Architecture](arquitetura.md)

- **Amounts.** Store a checked integer minor-unit amount and an explicit
  currency. BRL keeps its exact `Long` cents and existing validation bounds.
  Store positive magnitudes for new monetary records and derive direction from
  the record type or explicit reversal link. Use checked addition and subtraction
  for allocations, balances and report totals. Parse and calculate with exact
  decimal arithmetic. Keep current manual BRL input at up to two decimal places
  and use `HALF_UP` at existing BRL import and calculated-total boundaries.
  Preserve the original value and disclose normalization when an import rounds.
- **Currencies.** Start with BRL. A later version can support selected currency
  codes with their defined minor-unit precision, including zero- and
  three-decimal currencies. Group totals by currency. For an explicitly accepted
  conversion, retain original and converted amounts, the exact decimal rate,
  direction, source, rate date and rounding rule so reports remain reproducible.
  Cross-currency card settlement requires that conversion model.
- **Dates.** Keep editable occurrence time with offset and known zone separate
  from creation and edit time. Store due dates as local calendar dates governed
  by a rule or statement zone. Keep actual settlement time separately. Preserve
  an unknown source time as unknown. Use a declared reporting zone and
  half-open period boundaries for event and settlement reports. Existing expense
  reports retain the current reporting-zone behavior.

## Income, corrections and reporting

Propose manually recorded income in Despesas initially, with its own categories,
received date, optional payer and payment reference. Keep external origin when
present. Vehicle-specific earnings would require an explicit Carro allocation
and vehicle reporting rules. A merchant refund is a credit linked to the
purchase. A correction or refund can be partial
and must use the purchase currency in the first slice. Validate the cumulative
refunded amount against the purchase. A full cancellation can void an unsettled
purchase and its outstanding schedule while retaining the audit record, provided
the purchase has no closed statement. After closure or settlement, record a
dated reversal or refund and preserve the original event and cash history.
Record refunds in their own period and link them to the original purchase for
drill-down. Income, expenses and refunds stay separately identifiable when
presenting a net total.

Keep existing spending reports on purchase time, counting each eligible
purchase once. Derive a due view from open installments or other scheduled
obligations and a cash view from recorded inflows and outflows. A payment can
reduce an open amount and appear in cash flow without changing purchase totals.
When a card statement groups installments, choose either its total or the
underlying installments as the due-view grain. Use payment allocations for any
cash breakdown by purchase, space or vehicle, including statements that cover
both spaces. Show payments with unknown dates or missing allocations as an
explicit coverage gap where relevant. Historical payment methods alone cannot
establish when or whether money moved.

## Card purchases, installments and statements

Keep the card profile attached to the existing payment method ID, with a
nickname and last four digits as its only card identifiers. Add optional
billing preferences such as closing day, due day and billing zone. Preserve
historical card references and permit old purchases with unknown schedules.
Use a stable installment ID and a unique sequence number within each purchase.
Explicit amounts or deterministic equal splitting must sum exactly to the
purchase total. For equal splitting, assign one extra cent to each of the
earliest installments until the remainder is exhausted. For example, 10,000 BRL
cents across three installments yields 3,334, 3,333 and 3,333 cents.
Each installment belongs to at most one statement. Snapshot dates and allocations
when a statement is closed so a changed billing rule only affects future work.

Allocate payments to statement obligations explicitly. Calculate open balances
from charges and fees less credits and net payment allocations. Retrying the
same payment keeps its ID. Concurrent allocations must pass the same balance checks
within the committing transaction. Partial settlement leaves an open balance.
A payment reversal restores it while preserving the linked cash history. The
first statement slice can require an allocation that fits the open balance and
defer credit balances and overpayments. Record any interest or fee as its own
expense linked to the statement. Refunds can create statement credits linked
to the original purchase. For example, a BRL 100.00 March purchase with three
installments counts as BRL 100.00 of March spending. Paying the first BRL 33.34
in April counts as April cash outflow and reduces that installment's balance.

## Recurring income and bills

Store a versioned rule with a stable series ID, template, calendar cadence,
start date, optional end date and schedule zone. Derive a stable occurrence key
from the series and its nominal schedule slot. Use the same key after retry,
restart or confirmation from another device. A reschedule changes the due date
while retaining that identity. A snapshot of a confirmed occurrence links to
its posted record, and a skipped occurrence keeps its key so it stays skipped.
Separate editing one occurrence from editing future slots. Keep posted entries
linked to the rule revision used at confirmation. Define month-end and leap-day
behavior explicitly. A practical default is to clamp to the last day of a short
month and return to the original anchor day in the next eligible month.

Start with upcoming entries or drafts that require confirmation. Confirmation
creates one income or expense record atomically with the occurrence state.
Keep forecast amounts in the due view. Support catch-up through a bounded date
range with a preview of missed occurrences. Notification delivery remains
local, optional and generic on the lock screen. The existing maintenance
reminders can keep their separate behavior. A posting rule must still operate
offline, with duplicate detection at both storage and sync boundaries.

## Attachments and audit history

Reuse the existing private CAS for originals and metadata references. Start
with purchase receipts and extend attachment ownership to income or statements
only when their workflows need it. Version the owner reference across storage,
archives and sync if its meaning expands. Use an owner type and stable ID and
validate existence and access. Keep reference IDs independent of the content
hash, since different records may share an original. Stage and verify files
before committing links in SQLite. Interrupted writes may leave an unreferenced
object, which remains eligible for recovery. Keep financial records usable
offline when a remote original is unavailable, with an explicit download state.
ZIP export requires the referenced originals. The ZIP reader validates the
manifest, paths, size limits, hashes and references before restore preview.
Financial JSON remains independent of attachments, and its restoration preserves
stored attachments. Unlinking a reference and expiring a snapshot leave the CAS
object intact. [CAS and attachments](anexos-cas.md) ·
[Portable archive](backup-completo.md)

For new financial actions, write an append-only change record in the same
transaction as the business change. Include event and target IDs, action type,
parent revision, time recorded, available local actor or device attribution,
and the minimal financial fields needed to explain the change. Cover creation,
correction, posting, settlement, reversal and deletion. Record
import and recurrence provenance. Keep legacy records with unknown prior
history distinguishable from a new audit event. Corrections add history and
sync retries must keep a single logical event. Use server commit order for
shared history and keep device time as context. Treat this as an application
change history with the same privacy controls as financial data. Server sync
receipts and tombstones support replay and reconciliation. User-visible audit
history has its own retention and export policy. Keep financial values, notes
and attachment names out of diagnostic logs.

## Offline sync and compatibility

Room remains the local source of truth. Commit a compound action and its
outbox entries together. Validate the resulting purchase, schedule, statement,
payment, occurrence and audit links as a whole at the client and server. Reuse
stable IDs, expected aggregate revisions, atomic batches, operation receipts,
ordered cursors and explicit tombstones. Compare complete related records when
edits collide, including competing confirmations of a recurrence and competing
allocations against one balance. An already-posted occurrence can be confirmed
idempotently when the content is equivalent. Divergent values require review.
Keep unacknowledged edits until they are reconciled. Avoid resolving financial
conflicts by device clock. Keep per-device permissions, HTTPS chain and hostname
validation, and credentials external to exported data. [Financial sync v1](sincronizacao-privada.md)

| Boundary | Proposed compatibility rule |
| --- | --- |
| Android and Room | Preserve `app.keevo`, the `app.keevo.dev` variant, signing continuity and existing domain identities. Apply explicit Room migrations from supported installations and keep local preferences and recovery state. |
| Financial JSON | Continue reading logical versions 1–4. Introduce a version for financial records that version 4 cannot represent. Offer version 4 export only for datasets that map losslessly to its contract. Reject unknown required versions before a restore can write anything. |
| Portable ZIP | Read existing archives. Use a new archive version for incompatible manifest or owner changes. Declare and validate the enclosed financial schema and all references. Confirm the financial state and verified attachment links together. |
| Sync | Keep v1 datasets on their current contract. Enable new shared financial types through a separately negotiated protocol, with an explicit cutover that blocks legacy writes to the upgraded dataset. Until then, a v1-paired client stays within the v1 financial model. Unpaired clients can use supported local features. |

## Migration and recovery

1. Add tables and constraints only for the next usable feature. Retain the
   current expense and catalog rows in place. Leave settlement, statement and
   recurrence associations absent for legacy purchases. Validate IDs, exact
   amounts, references and report equivalence before committing each migration.
   Compare both active data and the pre-restore recovery state, including its
   attachment links. An interrupted migration must reopen at a consistent
   version and be safe to retry.
2. For a future shared cutover, reconcile or drain prepared v1 operations and
   review pending conflicts and deletes before promotion. Test against an
   isolated candidate and keep a consistent pre-upgrade database and CAS
   snapshot. Preserve the journal separately from portable exports. Pin the
   dataset identity and generation accepted by each device. Use the existing
   paired-restore safeguard and require reconciliation before a recovered
   candidate begins serving clients.
3. Prefer reversible additions. A reverse conversion is viable only if all
   records and relationships are representable in the previous format and its
   reader has passed a round-trip check on a separate copy. An older Room build
   needs a database with a schema it can open. After posting records the old
   version cannot express, preserve the upgraded copy and recover into a
   compatible candidate from a pre-upgrade snapshot when needed. Show later
   changes, pending deletes and attachment references for explicit reconciliation
   before activating the candidate. [Recovery procedure](recuperacao-sync.md)

## Product choices and delivery order

The defaults below are recommendations for future slices. The proposal can be
completed with these choices open.

| Choice | Proposed starting point | Alternative and trade-off |
| --- | --- | --- |
| Financial scope | Extend the expense ledger with typed records and focused views. This preserves the existing capture flow. | A double-entry ledger supports account balances, transfers and reconciliation. It adds account setup, opening balances and a broader migration. Decide before promising full account balances. |
| Income and views | Start with income in Despesas and preserve spending by purchase date. Offer due and cash views separately once they have adequate coverage. | Include vehicle earnings and make cash flow the main view. This helps users tracking vehicle revenue or liquidity and requires explicit vehicle attribution and settlement coverage. |
| Currency | Keep BRL first and let users explicitly enter original amounts and rates when foreign spending is introduced. | Live rates reduce entry effort but add a source, connectivity, stale-rate rules and privacy choices. A historical conversion needs a stored rate under either approach. |
| Cards | Begin with manual statement assignment and payment recording. Add billing date suggestions once there is a need. | Automatic closing and assignment reduce entry effort but require cutoff, statement edits and date exception rules. Decide the default before building automatic statements. |
| Recurrence | Confirm drafts and use the month-end clamp policy. | Auto-posting reduces taps for fixed bills and can create incorrect entries after skipped or changed bills. Skipping short months is also viable for some schedules. Confirm these defaults before enabling automation. |
| Audit and sharing | Keep minimal local history initially and extend shared financial records through a versioned cutover. | Shared detailed history aids household review and expands access to sensitive changes. Decide who can see it and how retention, deletion and export work before syncing it. |

Build and verify income and corrections first, then manual installments and
settlements, then confirmation-based recurring entries. Extend attachments, audit
portability and sync when their owners and permissions are defined. Each slice
should deliver working offline capture, reporting and recovery before it is
eligible to be shared.

## Acceptance tests for future implementation

Use synthetic fixtures and bounded offline runs. The following cases define
acceptance for future implementation.

| Area | Cases and expected result |
| --- | --- |
| Core money and dates | Verify exact BRL cent round-trips, decimal tie rounding at import, overflow rejection and deterministic installment remainder assignment. For added currencies, test zero and three decimal places, isolation of currency totals and reproducible explicit conversion. Exercise backdated purchases, month and year boundaries, offsets and date-only events. |
| Reports and settlements | Reconcile history, totals and drill-down by scope, currency, period and vehicle. Test one purchase with several installments and payments, partial payment and reversal, refund across periods, duplicate settlement attempts, a statement shared across spaces, and unknown historical payment time. Verify purchase, due and cash views against hand-calculated synthetic totals. |
| Recurrence and audit | Test short months, leap years, zone changes, skipped and edited occurrences, bounded catch-up after restart and simultaneous confirmation. Verify that financial and audit writes survive together or roll back together, and that a retry creates one change event. |
| Room and portability | Exercise supported Room upgrade paths into Room 7 and the future schema, JSON 1–4 and the new version, old and new ZIP readers, corrupt or oversized archives and interruption between CAS staging and the database commit. Check IDs, cents, filters, provenance, service items, allocations, attachment links and audit coverage. Rehearse compatible reverse conversion and isolated recovery with changes that require reconciliation. |
| Optional sync | Use two synthetic clients with retry, lost response, duplicate operation, stale revisions, deletes, denied permissions and concurrent payments or recurrence confirmations. Assert no partial batches, premature cursor changes or dropped pending writes. Cover v1 compatibility and the upgraded dataset write gate. Exercise TLS chain and hostname validation with synthetic material in an isolated loopback suite. |
| Offline experience | Create, edit, cancel, restart and inspect the same entries with sync disabled. Verify optional permissions can be denied, forecasts do not appear as posted amounts, recovery works offline, and hidden values stay hidden in accessibility output. |
