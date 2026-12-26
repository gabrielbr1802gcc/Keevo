# Local CAS integration and upgrade guide

The `v0.4.0-rc.4` pre-release builds on `dev/cas-integration` at `63a1201`.
It combines the RC.3 interface with CAS attachments and full archive recovery. The
private sync screen keeps the RC.3 diagnostic menu, with diagnostics hidden
by default. The attachment download preference is below the sync controls.

## Build and verify

Use JDK 17, Android SDK 35 and a local Gradle cache. From the repository root:

```sh
./android/gradlew -p android :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --offline --no-daemon
./android/gradlew -p server :core:test test installDist distZip --offline --no-daemon
python3 -B -m unittest discover -s server/tools -v
```

The Dev APK is `android/app/build/outputs/apk/debug/app-debug.apk`.
The backend ZIP is under `server/build/distributions/` and includes the
launcher, deployment templates and SQLite/CAS maintenance tools. Check the
SHA-256 of both files before installing.

## Android Dev upgrade

1. Use a disposable device or emulator with an existing Keevo Dev install.
   The Dev APK uses `app.keevo.dev`. Its signature must match that of the
   installed Dev APK. An official `app.keevo` install is a separate app.
2. Export a financial JSON backup before upgrading. Once attachments are
   in use, download any missing originals and also export a complete
   archive. Keep backups private.
3. Install the Dev APK with `adb install -r APP.apk` and open Keevo.
   Room advances from 5 to 6 to 7. Check financial totals, the same
   history and pending operations after the first launch. Migration
   preserves the existing database and adds the attachment and archive
   recovery tables.
4. To test offline recovery, start with an unpaired installation. Open
   **Ajustes → Dados e privacidade → Restaurar backup completo**, choose
   the ZIP, review the preview and confirm. Inspect a restored original,
   then use **Recuperar estado anterior à restauração** to return to the
   preceding financial and attachment state.

JSON remains on logical schema 4 and accepts schemas 1–4. JSON exports omit
attachment metadata and originals. The ZIP includes both and validates each
file against its manifest. Keep the pre-upgrade copy if you need to return to
Room 5. A Room 5 APK cannot open a Room 7 database. See the [archive
format and recovery details](backup-completo.md).

## Backend upgrade rehearsal

Rehearse with the bundled maintenance tool on an isolated SQLite snapshot
and CAS directory. Keep device access disabled during the rehearsal. The
new server opens a schema 2 RC.3 database and migrates it to SQLite schema 3,
including on deployments without CAS enabled. Existing credentials, device
permissions, financial cursors and accepted operation IDs are preserved by
the schema migration.

Prepare a consistent snapshot before an authorized update. Pass
`--cas-root` to `backup` if the source has attachments. Run `verify` and
`rehearse` against the resulting snapshot using `--target-schema 3`. Retain
the SQLite file, its generated manifest and the shared object directory.
Retention keeps the CAS objects for older backups.

Keep the v1 HTTPS endpoint, TLS identity and device credentials in external,
private configuration. Financial clients continue using protocol v1. Set
`KEEVO_CAS_ROOT` to a private service directory when enabling the optional
`attachments-v1` capability. Confirm a legacy client can still sync
financial operations and a capable client can upload and retrieve an
original with the appropriate device permissions. Monitor storage quotas
and retain CAS objects. There is no automatic CAS garbage collection.

For rollback to the RC.3 backend, keep the verified pre-upgrade snapshot.
The schema 2 binary cannot use the migrated schema 3 database. If a snapshot
must replace a dataset after additional accepted writes, recover into a new
isolated path, verify its objects, and review the divergent histories before
authorizing clients to pair again. Recovery changes dataset identity and
revokes copied device credentials. Follow the
[operator recovery and reconciliation runbook](recuperacao-sync.md) and the
[server deployment guide](../server/README.md).

## Integration validation

The branch starts at RC.3 commit `664c474`. The original task commits are
ancestors of the integrated tree.

| Local checkpoint | Commit |
| --- | --- |
| 01 RC.3 audit report | `f59dfb4` |
| 02 Portable archive | `a169e44` |
| 03 CAS audit | `9a4e54a` |
| 04 Backward compatibility | `a7180ac` |
| 05 Synthetic benchmark | `c53649e` |
| 06 Backup and recovery performance | `ee18853` |
| 07 Technical documentation | `4874d36` |
| 08 Future finance design report | `86c8a92` |

- Passed 77 core, 115 Android/Robolectric, 17 backend and 13 Python tests.
  Android lint completed with nine warnings and zero errors. The Dev APK and
  the backend ZIP built offline. The Dev signing certificate matches the
  previous RC.3 Dev APK.
- Installed the APK over RC.3 Dev on an Android 15 emulator in airplane
  mode. Room moved from 5 to 7. The rows in all 30 preexisting app tables
  matched, including the financial entry, sync cursor and pending outbox.
  The installation identity stayed the same. SQLite integrity and foreign
  key checks passed.
- Restored and exported a synthetic ZIP with the Android document picker
  while offline. The PDF matched byte for byte, the exported hash and
  financial amount matched, and recovery in Settings brought back the
  previous history. This check exposed Android's hard-link restriction. CAS
  publication on Android now verifies a temporary copy and atomically moves
  it into place, keeping the staged source for retries.
- Ran the packaged server on loopback over HTTPS with a synthetic CA. The
  test covered SQLite 2 → 3, paged v1 financial pull, authorized and denied
  writes, idempotent retry, CAS upload and byte-exact download, and
  server-side permission changes. A snapshot of this running server passed
  verification, retention and isolated recovery with the same financial
  totals and its confirmed object. Recovery revoked copied credentials.
- Repeated the 100,000-expense benchmark with the same generator and
  bounds. All rounds verified 100 references to four originals and
  preserved financial totals. Export and isolated recovery wall-time medians
  were 182 and 266 ms with 1 MiB of originals and 263 and 341 ms with 80 MiB.
  These are local maintenance measurements. See the
  [benchmark methodology and limitations](benchmark-100k.md).
- Reviewed incoming commit contents, tracked paths and built archives for
  private files, host configuration, certificates and credentials. The
  packaged Android permissions match RC.3 Dev. Testing used synthetic data
  and local endpoints. Device camera and physical multi-device sync remain
  outside this validation.
