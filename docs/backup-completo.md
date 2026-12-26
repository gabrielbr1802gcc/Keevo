# Keevo full archive

A portable `.keevo.zip` contains the active financial Ledger, attachment
references for its expenses, and their original bytes. To export, open
**Ajustes → Dados e privacidade → Exportar backup completo**. Download any
remote originals first. Keevo stops the export if a selected original is
missing, damaged, or inconsistent with its metadata. The archive and the
standalone financial JSON both contain private data and are unencrypted by Keevo.

## File format

Version 1 uses a single-volume ZIP with stored or deflated entries, without
ZIP64 or an archive comment. The following table lists all allowed entries.

| ZIP entry | Contents |
| --- | --- |
| `manifest.json` | UTF-8 JSON with `format: "keevo-archive"`, `version: 1`, `ledger`, `attachments`, and `objects`. |
| `ledger.json` | The UTF-8 `keevo-backup` financial envelope, with the same schema and domain validation as a standalone JSON backup. |
| `objects/<sha256>` | The original bytes, one entry for each distinct lowercase, 64-character hexadecimal SHA-256 digest. |

The `ledger` descriptor and each element of `objects` contain `sha256` and
`size` in bytes. Each element of `attachments` contains `id` (a canonical
UUID), `expenseId`, `sha256`, `name`, `mime`, `size` in bytes, and `addedAt`
(an ISO-8601 instant). Attachment IDs must be unique and each expense ID must
exist in the Ledger. References to the same digest must agree on size and
canonical MIME type. JPEG, PNG, GIF, WebP, HEIF/HEIC and PDF are supported.
Several expenses can reference one object. The object list must match the
references exactly.

| Limit | Maximum |
| --- | ---: |
| Attachment references or distinct objects | 10,000 each |
| ZIP entries | 10,002 |
| ZIP central directory | 4 MiB |
| Manifest (expanded) | 16 MiB |
| Financial JSON (expanded) | 20 MiB |
| One original (expanded) | 20 MiB |
| All unique originals (expanded) | 2 GiB |
| Entire ZIP file | 2 GiB + 64 MiB |

The reader bounds the ZIP copy and preflights the central directory before
opening it. It rejects unexpected paths, directory entries, duplicate entry
names and missing or extra objects. It checks ZIP CRCs and expanded lengths,
then verifies the exact SHA-256 of the financial JSON and each original
against the manifest. It also compares a basic file signature with the
declared MIME type. These checks detect corruption and internal
inconsistencies. The archive has no signature authenticating its origin.

## Compatibility

| Layer | Compatibility |
| --- | --- |
| Portable ZIP | The archive reader supports manifest version 1. |
| Financial JSON | Exports use logical schema 4. Both readers accept schemas 1–4 and preserve existing IDs, currency and integer cents. Standalone JSON carries financial data without attachment metadata or bytes. Restoring it keeps existing attachment references and originals. References without an active expense are hidden until that expense returns. |
| Android database | Room 7 adds tables for the previous state's attachment references. Migration from Room 6 preserves existing Ledger rows, references and CAS files. A Room 6 build cannot open the resulting Room 7 database. |
| Server | The financial API v1 is unchanged. Attachment synchronization uses the separate `attachments-v1` extension. Managed server snapshots use SQLite plus a separate CAS and manifest, with their own recovery procedure. |

The portable ZIP excludes sync credentials, device identities, cursors,
tombstones, pending operations and drafts. Restored attachments belong to
the local installation. See the [attachment protocol](anexos-cas.md)
and [server recovery runbook](recuperacao-sync.md).

## Handling backup files

Keep ZIP and JSON exports in private storage and out of Git. Original
attachments can contain sensitive information in both their contents and
metadata. Keep server snapshots and their CAS manifests private as well.
Server snapshots can retain device records and credential digests. Use
synthetic files and databases when sharing test results or reproducing issues.

## Restore and recover on Android

1. On an unpaired installation, choose **Restaurar backup completo** from
   **Ajustes → Dados e privacidade**. A paired installation must first be
   unpaired. The file can be selected and restored entirely offline.
2. Keevo copies the incoming ZIP to private storage and stages the verified
   originals there. The preview appears after the entire archive passes
   validation, including its financial references. The ZIP copy is removed
   before the preview is shown. Canceling the preview discards its staged files.
3. Confirm to replace the active Ledger and its attachment references. Keevo
   installs the verified originals in the local content-addressed store
   (CAS) before committing the Room transaction. The transaction saves the
   previous Ledger and references in one recovery slot, replaces the active
   data and clears attachment cursors for the ZIP restore.
4. To return to that saved state, choose **Recuperar estado anterior à
   restauração** and confirm its preview. Recovery uses the saved references
   and the originals still in the local CAS. It saves the state it replaces
   in the same recovery slot.

CAS storage paths use `<first-two-hex-digits>/<sha256>` below a private root.
Display names and raw ZIP paths never determine a filesystem destination.
Original bytes stay outside SQLite. Matching local objects are verified and
reused. A verified original can atomically replace a corrupt local copy.
A failure before the database commit can leave an intact unreferenced
object, while the active and recovery rows roll back together. The CAS
retains originals for recovery.

Android streams original bytes in 64 KiB blocks. The manifest and financial
JSON are materialized in memory. Before preview, allow space for the input
ZIP and expanded unique originals alongside existing data. On Android, new
objects are copied to a temporary file in the destination CAS, verified and
published atomically. The staged source stays available for retry during
restoration. Allow space for a temporary copy of the current object. Export
builds a private ZIP before copying it to the chosen document provider.
An interrupted copy can leave an incomplete destination file, which the reader rejects.
After a process restart, the first use of full backup clears abandoned
private staging files.

## Server snapshot integrity and recovery

A managed schema 3 generation contains a SQLite snapshot and a matching
`.manifest.json` sidecar. The manifest uses format `keevo-cas-manifest-1`
and maps each confirmed object's SHA-256 to its size, including objects
referenced by attachment tombstones. A managed snapshot requires the
manifest even for an empty CAS. The tool checks the SQLite structure,
integrity, foreign keys, cursors and receipts. It derives the expected
object set from the database and verifies the manifest and the bytes
against that set. Retention removes expired snapshots and manifests and
keeps the shared backup CAS.

An isolated recovery checks the source manifest, copies and verifies the
objects, and validates SQLite before publishing a candidate at a new path.
It gives the copy a new dataset identity, revokes all copied devices,
removes invitations and discards unconfirmed attachment stages. For
confirmed objects, the candidate gets a separate CAS sibling directory
such as `candidate.sqlite.objects`. The operator reviews the candidate and
plans client reconciliation before allowing clients to connect. Pending changes
must be checked against the recovered history before replay. See the [local commands and reconciliation
runbook](recuperacao-sync.md#reconciliação-após-restauração).

## Tests and evidence

- ZIP tests cover byte-for-byte round trips with deduplication, bad paths,
  duplicate entries, corrupt or missing objects, interrupted input and a
  synthetic ZIP of roughly 48 MiB. [KeevoArchiveTest](../android/app/src/test/java/app/keevo/attachment/KeevoArchiveTest.kt)
- Android tests cover offline restore, transactional rollback and retry,
  previous-state recovery, the pairing guard, the Room 6 → 7 migration and
  reference preservation during financial JSON restore.
  [ArchiveRestoreTest](../android/app/src/test/java/app/keevo/attachment/ArchiveRestoreTest.kt) ·
  [LocalAttachmentsTest](../android/app/src/test/java/app/keevo/attachment/LocalAttachmentsTest.kt)
- The backend tests exercise authorization and CAS transfers.
  [AttachmentTest](../server/src/test/kotlin/app/keevo/server/AttachmentTest.kt)
- Maintenance tests cover manifest checks, corruption, publication races,
  retention and isolated recovery.
  [Python tests](../server/tools/test_keevo_backup.py)

Run the existing offline suites from the repository root with a local JDK,
SDK and cached Gradle dependencies.

```sh
timeout -k 5s 5m ./android/gradlew -p android :core:test :app:testDebugUnitTest --offline --no-daemon --max-workers=2
timeout -k 5s 5m ./android/gradlew -p server :core:test test --offline --no-daemon --max-workers=2
```

The compatibility checkpoint recorded 77 core, eight archive and 17 server
tests passing via direct JVM execution with synthetic data. It also exercised
the Room 1–7 migration SQL through SQLite JDBC and compared financial results
from logical schemas 1–4 before and after migration. The initial Gradle run
stopped before testing because the sandbox denied the local build socket.
A subsequent offline run in a loopback-only namespace passed 77 core,
114 Android and 17 server tests, along with lint, the Dev build and the
local server distribution build. The Android suite exercises Room opening
and the restore path under Robolectric. See the
[checkpoint history](estado.md#validação-local-04-compatibility) and the
[CAS integration validation](integracao-cas.md#integration-validation).

All 13 Python maintenance tests passed for this documentation update.
The [reproducible 100,000-expense benchmark](benchmark-100k.md) includes the
test command, measured server-side timings and the limits of those results.
