# Keevo

My offline app for everyday expenses and car costs.

[Download the Android APK](https://github.com/gabrielbr1802gcc/Keevo/releases/latest) · [GPL-3.0 license](LICENSE)

Android 8.0 or newer. The app interface is in Brazilian Portuguese.

## 0.4.0 release candidate

[Download Keevo 0.4.0-rc.5](https://github.com/gabrielbr1802gcc/Keevo/releases/tag/v0.4.0-rc.5). Install the signed APK over RC.4 to keep your data. Make a complete backup before upgrading. The stable version remains available above.

Manual downloads now take priority. Preview attachments with a temporary cache or keep them offline. Review storage under **Ajustes → Anexos**. Cleanup checks the remote original before freeing space. Export your connection profile separately and privately. Pairing again requires a new invitation.

See the [storage and recovery guide](docs/anexos-locais.md) and [device replacement instructions](server/README.md#replacing-a-lost-pairing). The release includes a standalone server ZIP with the new operator command. Existing servers on schema 3 can keep serving the app unchanged.

Open **Mais opções** to add images, PDFs or a photo before saving an expense. Files stay on the device until the expense is saved. Saved expenses still have an attachment menu. Keevo can export and restore a complete ZIP with original attachments. Financial JSON is still available and includes history without attachments.

Private sync is opt-in. Keevo works offline with no server configured. Pairing requires a one-time operator invitation and trusted HTTPS. Devices can trust a private CA scoped to the server profile. The API keeps financial protocol v1 and negotiates attachments independently. See the [CA setup](docs/tls-ca-privada.md) and the [Debian 13 deployment guide](server/README.md).

Room upgrades to schema 7. Financial JSON continues to use schema 4 and reads schemas 1–4. Transition and recovery procedures are in the [upgrade guide](docs/integracao-cas.md) and the [archive guide](docs/backup-completo.md).

## New in 0.3.3

- Visual payment color picker, with optional advanced hexadecimal input.
- Full-screen Settings with Back navigation and no main bottom bar.
- Merchant address and optional one-shot GPS without technical coordinate fields. Integrated maps are deferred; no internet permission was added.
- Month / Year / Total reports with independent Car / Expenses / Together scopes, interactive spending distribution, twelve-month columns, and yearly comparisons.
- Includes the post-0.3.2 preview refinements listed below. Existing IDs, amounts and legacy metadata remain preserved.

## Included preview improvements

- Sector-aware merchant selection and shared physical identities; separate station management and frequency/sector sections for other places.
- Optional one-shot location beside the merchant field; expense coordinates never silently overwrite the saved merchant address. Merchant registration owns its address and optional coordinates.
- A direct “Other expenses” description and responsive amount/payment rows. Historical reasons and discounts remain preserved although reason controls are removed.
- Lightweight monthly spending bars, distribution percentages, and fuel/service comparison using existing report filters.
- Backup schema 4 reads schemas 1–3; Room stays at schema 1. New schema 4 backups require this updated build.

Version **0.3.3** includes these preview changes officially. Backup schema 4 reads schemas 1–4; the physical Room schema remains 1.

## Improvements in 0.3.2

- Vehicle-specific fuels and editable defaults from the same vehicle's last refueling.
- Shared searchable station/establishment selection, recent use first, with local registration and branch identity preserved.
- Optional payment with a clear action; missing payment remains visible as “Não informado” in existing records. Historical refueling discounts are preserved without an input field.
- Compact Month / Year / Total reports, retaining existing metrics, non-date filters, and saved presets.

These improvements are included in **0.3.2**. Existing data and backups remain compatible.

## UX refinements in 0.3.1

Version **0.3.1** refines the existing automotive workflow with fixed entry forms, header save actions, a full-tank switch, compact driver/payment controls, direct vehicle management, contextual Settings headers, and accent-insensitive local history search.

- Persistent active vehicle, compact vehicle header, and vehicle-scoped history, reports, reminders, and entry defaults. Multi-vehicle views require an explicit filter.
- Vehicle and driver creation/editing/archiving only in **Settings**. Entry and import screens link to centralized management and keep their entry draft mounted underneath.
- Detailed optional vehicle sections, editable fuel/unit, service, reason, and establishment catalogs; archived references keep their history.
- Compact monthly automotive timeline and shared, conservative distance/fuel/cost indicators. Maintenance contains internal procedures but remains one financial event.
- Local Drivvo JSON fuel/service import, combined files, existing-vehicle mapping, preview, stable source identities, conflicts, optional safe volume derivation, and CSV/JSON duplicate candidates. CSV import remains available.
- A brief animated addition hub, optional drivers and discounts already included in totals, configurable reminder lead times, and JSON backup schema 3 with schemas 1/2 compatibility. The Room table schema stays unchanged.

Private reference materials live outside Git. Screenshots, PDFs, the schema report, and subsequently supplied account-history JSON files were inspected locally. A temporary memory-only semantic checker validated the local JSONs without loading them into the app database or copying records to fixtures, logs, screenshots, documentation, or build assets. Versioned tests contain synthetic data only.

Non-liter refueling/charging, hour meters, vehicle images/attachments, and automatic source-conflict replacement are intentionally not implemented. The catalogs prepare these cases and the UI/import preview reports unsupported operations instead of calculating invalid values. Existing distance units are retained with historical entries.

## What's included

- Separate **Car** and **Expenses** views, selected from the top bar.
- A large **+** button for Home, Refueling, Services, Food, Other expenses, and Reminders.
- Short entry forms, editable vehicle/date/time controls, and optional details tucked away.
- A refueling row with **price per liter, liters, and total**: enter any two to calculate the third.
- Full/partial tank records and fuel economy from complete full-to-full intervals, including intermediate partial refuelings.
- Custom payment colors, card last-four digits, optional location, configurable history, and filtered reports.
- **Drivvo CSV import** with preview, column mapping, destination vehicle, validation, and duplicate detection.
- Local reminders by date or recorded odometer. An occasional tire-pressure reminder is created for each vehicle you use; it can be edited or disabled. There is no tire checkbox in refueling forms.
- Versioned JSON backup and transactional restore, including compatibility with Keevo 0.1.0 backups.

## Install and update

Download `Keevo-0.3.3.apk` from Releases, open it on Android, and allow installation from the app used to download it. Install updates over the existing app; **do not uninstall**. The package ID and original signing key are preserved.

The 0.4.0-rc.4 pre-release offers **Exportar backup completo** under **Ajustes → Dados e privacidade**. It creates a portable ZIP with financial history and attachment originals. The standalone financial JSON remains available. Restoring a full archive works offline and keeps the previous state available in Settings. See the [technical guide to the archive format, compatibility and recovery](docs/backup-completo.md).

## Import from Drivvo

For original fuel/service JSON files, open **Configurações → Dados e privacidade → Importar JSON do Drivvo**, select one or both files, map existing vehicles, enable eligible missing-volume derivation when needed, and review before confirming. No conversion is required. Import adds records; it does not replace your database. See the [step-by-step guide](docs/importacao-drivvo.md).

Export the selected vehicle's History as CSV in Drivvo. In Keevo, open **Configurações → Dados e privacidade → Importar CSV do Drivvo**, choose the file and destination vehicle, and review the preview before confirming.

Portuguese and English refueling, service, and expense sections are supported. Choose the correct decimal format and day/month order; ISO dates are also accepted. Columns can be adjusted in the preview. This version expects **BRL, kilometers, and liters**; it does not convert foreign currencies, miles, gallons, charging sessions, or multiple fuels in one record. Unsupported and invalid rows are reported. Importing only valid rows requires an explicit choice.

Imported records retain stable fingerprints, so importing the same records again does not duplicate them. Payment defaults to **Not specified (Drivvo)** rather than guessing cash or a card; you can explicitly select one payment method for the entire import. The original CSV stays on your device and is never uploaded.

## Reminders and privacy

Notification alerts are optional and can be enabled in **Lembretes**. Android controls delivery time for the daily background check; these are not exact-time alarms. Each due reminder is notified once per due date/odometer target. Distance reminders use the latest recorded odometer, not background tracking or predicted mileage. Monthly tire reminders can be postponed, edited, or disabled.

No account, advertising, analytics, or internet permission. Location is requested only after you tap **Usar minha localização**. Local data, exported JSON, and the internal recovery copy do not have additional Keevo encryption. Keep backups private. Android automatic backup/device transfer is disabled.

## Build and test

Requires JDK 17 and Android SDK 35. Open `android/` in Android Studio or point `android/local.properties` to your SDK:

```properties
sdk.dir=/path/to/android-sdk
```

```sh
cd android
./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Debug APKs are written to `android/app/build/outputs/apk/debug/`. Automated Android tests use Robolectric and synthetic records. GPS, notification delivery, installation, and file pickers still need verification on physical devices.

Release signing is optional for contributors and uses private local configuration. See [distribution notes](docs/distribuicao.md). A build signed with a different key cannot update the original release. Never commit signing keys or personal backups.

## Next

CSV export, installments, recurring bills and income remain planned. Each financial event has one category and one payment method; maintenance can contain multiple internal procedures whose values sum to its single total. Fuel economy requires a consistent sequence with odometer readings; use the missed-refueling option when an entry is missing.

[Architecture](docs/arquitetura.md) · [Roadmap](docs/etapas.md) · [Verification and limitations](docs/estado.md)
