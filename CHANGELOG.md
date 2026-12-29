# Changelog

## 0.4.0-rc.5

- Start manual attachment downloads on eligible networks, share transfers of identical files and show progress, retry and availability on the attachment card. Opening a file keeps the form actions stable.
- Preview files in temporary storage or keep them offline. Review recoverable space under **Ajustes → Anexos**. Cleanup verifies remote bytes and protects pending, shared and recovery copies. Complete ZIP backups still require all originals.
- Export and import a separate connection profile with the HTTPS origin, optional public CA and attachment preferences. Confirm the server identity and use a new invitation to pair again.
- Add the local operator command `replace-device DEVICE_UUID --confirm` to revoke a lost pairing and issue a single-use invitation. Existing permissions are retained unless explicitly overridden.
- Update the official APK in place from RC.4. Room 7, server SQLite 3, financial JSON 4, portable ZIP 1, financial protocol v1 and `attachments-v1` remain unchanged. The existing server works without an upgrade.

## 0.4.0-rc.4

- Add images, PDFs and camera photos from **Mais opções** before saving an expense. The section opens in place and stays expanded when returning from the picker. Removing or discarding drafts leaves shared originals intact.
- Save an expense, its attachment references and pending synchronization work together. Identical originals share a single stored object. Offline creation and the attachment menu for saved expenses remain available.
- Remove the discount field from manual forms and preserve historical discounts, including Drivvo imports.
- Add complete ZIP backup and recovery with validated manifests and verified originals. Keep financial JSON backups available with schema 1–4 support.
- Upgrade the local database from Room 5 to 7. The server stays on SQLite 3 and financial protocol v1 with the optional `attachments-v1` capability. The RC.4 app works with the CAS backend already available from the integration branch.

## 0.4.0-rc.3

- Review conflicting expenses individually, with ISO 8601 dates, server revisions, and explicit local or server choices. Independent pending changes stay queued.
- Private Sync keeps its original controls. A three-dot menu reveals diagnostics, with a device-only setting that defaults to off. Manual sync keeps routine progress updates out of the form layout.
- Room 5 preserves the financial data, credentials, and pending changes from RC.2. The server retains SQLite schema 2 and protocol v1. New operator tools support [backup verification, retention, and isolated recovery](docs/recuperacao-sync.md).

## 0.4.0-rc.2

- Paired devices schedule sync on app foreground and after shared changes, with batching and a 15-minute periodic fallback.
- Self-hosted operators can manage per-device read, create, update, and delete permissions. Rejected offline changes remain available for recovery.
- Room upgrades to schema 4 and the server SQLite database upgrades to schema 2. Existing credentials, protocol v1, and financial JSON backups remain compatible.
- The APK uses the official app ID and signing certificate for in-place updates from 0.3.3 and 0.4.0-rc.1. See the [Debian deployment and upgrade guide](server/README.md).

## 0.4.0-rc.1

- Optional private synchronization over trusted HTTPS, with device pairing, offline changes and explicit conflict handling. A server profile can use Android's system trust or an imported private CA.
- Standalone Kotlin/Ktor server for self-hosting on a private network. See the [Debian 13 deployment guide](server/README.md).
- Non-destructive Room migrations from 1 through 2 to 3 preserve local financial records and settings. The JSON backup format remains at schema 4 and still reads schemas 1–4.
- The signed APK updates 0.3.3 in place. Keevo Dev remains a separate installation. Export a backup before upgrading: 0.3.3 cannot open the upgraded database.

## 0.3.3

- Visual payment color picker with saturation, brightness, hue, suggestions and optional hexadecimal input.
- Settings now occupies its own screen without the main bottom bar and returns to the previous tab.
- Merchant registration keeps optional address and one-shot GPS, without editable latitude/longitude fields. An integrated map remains deferred.
- Independent Car / Expenses / Together report scopes; Month / Year / Total navigation retained.
- Interactive spending doughnut with actual category grouping and expandable details.
- Twelve-month stacked columns without horizontal scrolling; Total compares years with bounded pagination.
- Includes post-0.3.2 preview improvements: contextual merchants, separate expense/merchant location, Other expense descriptions, compact amount/payment rows and legacy reason preservation.
- Backup schema remains 4 with readers for 1–4; physical Room schema remains 1. No storage migration, synchronization, network permission or new dependency.

## 0.3.2

Vehicle-compatible fuels, same-vehicle refueling defaults, searchable merchant selection, optional payment and Month / Year / Total reporting.
