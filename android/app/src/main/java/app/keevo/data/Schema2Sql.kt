package app.keevo.data

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import app.keevo.core.*

/** Frozen schema-2 DDL. Do not derive historical migration SQL from future entity changes. */
internal object Schema2Sql {
    val createStatements = listOf(
        "CREATE TABLE IF NOT EXISTS `storage_slots` (`id` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `legacy_ledger` (`id` INTEGER NOT NULL, `json` TEXT NOT NULL, PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `categories` (`slotId` INTEGER NOT NULL, `id` TEXT NOT NULL, `space` TEXT NOT NULL, `group` TEXT NOT NULL, `name` TEXT NOT NULL, `archived` INTEGER NOT NULL, `updatedAt` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `id`), FOREIGN KEY(`slotId`) REFERENCES `storage_slots`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_slotId_id_space` ON `categories` (`slotId`, `id`, `space`)",
        "CREATE TABLE IF NOT EXISTS `payments` (`slotId` INTEGER NOT NULL, `id` TEXT NOT NULL, `type` TEXT NOT NULL, `name` TEXT NOT NULL, `color` INTEGER NOT NULL, `lastFour` TEXT NOT NULL, `archived` INTEGER NOT NULL, `updatedAt` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `id`), FOREIGN KEY(`slotId`) REFERENCES `storage_slots`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE TABLE IF NOT EXISTS `fuels` (`slotId` INTEGER NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, `category` TEXT NOT NULL, `unit` TEXT NOT NULL, `archived` INTEGER NOT NULL, `updatedAt` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `id`), FOREIGN KEY(`slotId`) REFERENCES `storage_slots`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE TABLE IF NOT EXISTS `drivers` (`slotId` INTEGER NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, `archived` INTEGER NOT NULL, `note` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `id`), FOREIGN KEY(`slotId`) REFERENCES `storage_slots`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE TABLE IF NOT EXISTS `service_types` (`slotId` INTEGER NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, `archived` INTEGER NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `id`), FOREIGN KEY(`slotId`) REFERENCES `storage_slots`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE TABLE IF NOT EXISTS `reasons` (`slotId` INTEGER NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, `archived` INTEGER NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `id`), FOREIGN KEY(`slotId`) REFERENCES `storage_slots`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE TABLE IF NOT EXISTS `vehicles` (`slotId` INTEGER NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, `archived` INTEGER NOT NULL, `updatedAt` TEXT NOT NULL, `type` TEXT NOT NULL, `brand` TEXT NOT NULL, `model` TEXT NOT NULL, `manufactureYear` INTEGER, `modelYear` INTEGER, `propulsion` TEXT NOT NULL, `tankCapacity` TEXT, `distanceUnit` TEXT NOT NULL, `initialOdometer` TEXT, `plate` TEXT NOT NULL, `vin` TEXT NOT NULL, `renavam` TEXT NOT NULL, `acquisitionCents` INTEGER, `saleCents` INTEGER, `acquisitionDate` TEXT, `saleDate` TEXT, `note` TEXT NOT NULL, `speedLimit` INTEGER, `position` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `id`), FOREIGN KEY(`slotId`) REFERENCES `storage_slots`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE TABLE IF NOT EXISTS `vehicle_fuels` (`slotId` INTEGER NOT NULL, `vehicleId` TEXT NOT NULL, `fuelId` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `vehicleId`, `fuelId`), FOREIGN KEY(`slotId`, `vehicleId`) REFERENCES `vehicles`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`slotId`, `fuelId`) REFERENCES `fuels`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE INDEX IF NOT EXISTS `index_vehicle_fuels_slotId_fuelId` ON `vehicle_fuels` (`slotId`, `fuelId`)",
        "CREATE TABLE IF NOT EXISTS `vehicle_tanks` (`slotId` INTEGER NOT NULL, `vehicleId` TEXT NOT NULL, `position` INTEGER NOT NULL, `capacity` TEXT NOT NULL, PRIMARY KEY(`slotId`, `vehicleId`, `position`), FOREIGN KEY(`slotId`, `vehicleId`) REFERENCES `vehicles`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE TABLE IF NOT EXISTS `merchants` (`slotId` INTEGER NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, `kind` TEXT NOT NULL, `address` TEXT NOT NULL, `latitude` TEXT, `longitude` TEXT, `origin` TEXT NOT NULL, `sourceId` TEXT, `archived` INTEGER NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `id`), FOREIGN KEY(`slotId`) REFERENCES `storage_slots`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE TABLE IF NOT EXISTS `merchant_sectors` (`slotId` INTEGER NOT NULL, `merchantId` TEXT NOT NULL, `sector` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `merchantId`, `sector`), FOREIGN KEY(`slotId`, `merchantId`) REFERENCES `merchants`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE TABLE IF NOT EXISTS `expenses` (`slotId` INTEGER NOT NULL, `id` TEXT NOT NULL, `space` TEXT NOT NULL, `categoryId` TEXT NOT NULL, `amountCents` INTEGER NOT NULL, `currency` TEXT NOT NULL, `occurredAt` TEXT NOT NULL, `zoneId` TEXT NOT NULL, `paymentId` TEXT NOT NULL, `merchantId` TEXT, `vehicleId` TEXT, `note` TEXT NOT NULL, `place` TEXT NOT NULL, `latitude` TEXT, `longitude` TEXT, `fuelLiters` TEXT, `odometer` TEXT, `fuelType` TEXT NOT NULL, `fullTank` INTEGER NOT NULL, `createdAt` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, `entryKind` TEXT, `unitPrice` TEXT, `missedPrevious` INTEGER NOT NULL, `importKey` TEXT, `driverId` TEXT, `fuelId` TEXT, `fuelUnit` TEXT NOT NULL, `distanceUnit` TEXT NOT NULL, `discountCents` INTEGER NOT NULL, `reasonId` TEXT, `timeKnown` INTEGER NOT NULL, `description` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `id`), FOREIGN KEY(`slotId`) REFERENCES `storage_slots`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`slotId`, `categoryId`, `space`) REFERENCES `categories`(`slotId`, `id`, `space`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`slotId`, `paymentId`) REFERENCES `payments`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`slotId`, `merchantId`) REFERENCES `merchants`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`slotId`, `vehicleId`) REFERENCES `vehicles`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`slotId`, `driverId`) REFERENCES `drivers`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`slotId`, `fuelId`) REFERENCES `fuels`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`slotId`, `reasonId`) REFERENCES `reasons`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE INDEX IF NOT EXISTS `index_expenses_slotId_occurredAt` ON `expenses` (`slotId`, `occurredAt`)",
        "CREATE INDEX IF NOT EXISTS `index_expenses_slotId_vehicleId_occurredAt` ON `expenses` (`slotId`, `vehicleId`, `occurredAt`)",
        "CREATE INDEX IF NOT EXISTS `index_expenses_slotId_importKey` ON `expenses` (`slotId`, `importKey`)",
        "CREATE INDEX IF NOT EXISTS `index_expenses_slotId_categoryId_space` ON `expenses` (`slotId`, `categoryId`, `space`)",
        "CREATE INDEX IF NOT EXISTS `index_expenses_slotId_paymentId` ON `expenses` (`slotId`, `paymentId`)",
        "CREATE INDEX IF NOT EXISTS `index_expenses_slotId_merchantId` ON `expenses` (`slotId`, `merchantId`)",
        "CREATE INDEX IF NOT EXISTS `index_expenses_slotId_driverId` ON `expenses` (`slotId`, `driverId`)",
        "CREATE INDEX IF NOT EXISTS `index_expenses_slotId_fuelId` ON `expenses` (`slotId`, `fuelId`)",
        "CREATE INDEX IF NOT EXISTS `index_expenses_slotId_reasonId` ON `expenses` (`slotId`, `reasonId`)",
        "CREATE TABLE IF NOT EXISTS `service_items` (`slotId` INTEGER NOT NULL, `expenseId` TEXT NOT NULL, `position` INTEGER NOT NULL, `id` TEXT NOT NULL, `serviceTypeId` TEXT, `name` TEXT NOT NULL, `amountCents` INTEGER NOT NULL, `sourceId` TEXT, PRIMARY KEY(`slotId`, `expenseId`, `position`), FOREIGN KEY(`slotId`, `expenseId`) REFERENCES `expenses`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`slotId`, `serviceTypeId`) REFERENCES `service_types`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE INDEX IF NOT EXISTS `index_service_items_slotId_serviceTypeId` ON `service_items` (`slotId`, `serviceTypeId`)",
        "CREATE TABLE IF NOT EXISTS `external_sources` (`slotId` INTEGER NOT NULL, `expenseId` TEXT NOT NULL, `provider` TEXT NOT NULL, `kind` TEXT NOT NULL, `recordId` TEXT NOT NULL, `vehicleId` TEXT NOT NULL, `scope` TEXT NOT NULL, `fingerprint` TEXT NOT NULL, `originalUniqueId` TEXT, `originalDate` TEXT, `suppliedVolume` TEXT, `suppliedTotal` TEXT, `suppliedPrice` TEXT, `volumeDerived` INTEGER NOT NULL, `importedAt` TEXT NOT NULL, `sourceModifiedAt` TEXT, `originalPayment` TEXT, `originalDriver` TEXT, `originalRecordId` TEXT, `sourceKey` TEXT NOT NULL, PRIMARY KEY(`slotId`, `expenseId`), FOREIGN KEY(`slotId`, `expenseId`) REFERENCES `expenses`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_external_sources_slotId_sourceKey` ON `external_sources` (`slotId`, `sourceKey`)",
        "CREATE TABLE IF NOT EXISTS `reminders` (`slotId` INTEGER NOT NULL, `id` TEXT NOT NULL, `title` TEXT NOT NULL, `space` TEXT NOT NULL, `vehicleId` TEXT, `dueDate` TEXT, `dueOdometer` TEXT, `distanceUnit` TEXT NOT NULL, `repeatDays` INTEGER, `completed` INTEGER NOT NULL, `createdAt` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `id`), FOREIGN KEY(`slotId`) REFERENCES `storage_slots`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`slotId`, `vehicleId`) REFERENCES `vehicles`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE INDEX IF NOT EXISTS `index_reminders_slotId_vehicleId` ON `reminders` (`slotId`, `vehicleId`)",
        "CREATE TABLE IF NOT EXISTS `vehicle_mappings` (`slotId` INTEGER NOT NULL, `provider` TEXT NOT NULL, `externalVehicleId` TEXT NOT NULL, `vehicleId` TEXT NOT NULL, `scope` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `provider`, `scope`, `externalVehicleId`), FOREIGN KEY(`slotId`, `vehicleId`) REFERENCES `vehicles`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE INDEX IF NOT EXISTS `index_vehicle_mappings_slotId_vehicleId` ON `vehicle_mappings` (`slotId`, `vehicleId`)",
        "CREATE TABLE IF NOT EXISTS `local_preferences` (`slotId` INTEGER NOT NULL, `theme` TEXT NOT NULL, `startScreen` TEXT NOT NULL, `defaultSpace` TEXT NOT NULL, `hideAmounts` INTEGER NOT NULL, `showMerchant` INTEGER NOT NULL, `showPayment` INTEGER NOT NULL, `showTime` INTEGER NOT NULL, `newestFirst` INTEGER NOT NULL, `selectedVehicleId` TEXT, `notificationsEnabled` INTEGER NOT NULL, `defaultDriverId` TEXT, `showDriver` INTEGER NOT NULL, `reminderLeadDays` INTEGER NOT NULL, `reminderLeadDistance` TEXT NOT NULL, PRIMARY KEY(`slotId`), FOREIGN KEY(`slotId`) REFERENCES `storage_slots`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`slotId`, `selectedVehicleId`) REFERENCES `vehicles`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`slotId`, `defaultDriverId`) REFERENCES `drivers`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE INDEX IF NOT EXISTS `index_local_preferences_slotId_selectedVehicleId` ON `local_preferences` (`slotId`, `selectedVehicleId`)",
        "CREATE INDEX IF NOT EXISTS `index_local_preferences_slotId_defaultDriverId` ON `local_preferences` (`slotId`, `defaultDriverId`)",
        "CREATE TABLE IF NOT EXISTS `local_filters` (`slotId` INTEGER NOT NULL, `owner` TEXT NOT NULL, `space` TEXT, `from` TEXT NOT NULL, `until` TEXT NOT NULL, `merchantNone` INTEGER NOT NULL, `vehicleNone` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `owner`), FOREIGN KEY(`slotId`) REFERENCES `storage_slots`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE TABLE IF NOT EXISTS `filter_categories` (`slotId` INTEGER NOT NULL, `owner` TEXT NOT NULL, `categoryId` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `owner`, `categoryId`), FOREIGN KEY(`slotId`, `owner`) REFERENCES `local_filters`(`slotId`, `owner`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`slotId`, `categoryId`) REFERENCES `categories`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE INDEX IF NOT EXISTS `index_filter_categories_slotId_categoryId` ON `filter_categories` (`slotId`, `categoryId`)",
        "CREATE TABLE IF NOT EXISTS `filter_payments` (`slotId` INTEGER NOT NULL, `owner` TEXT NOT NULL, `paymentId` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `owner`, `paymentId`), FOREIGN KEY(`slotId`, `owner`) REFERENCES `local_filters`(`slotId`, `owner`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`slotId`, `paymentId`) REFERENCES `payments`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE INDEX IF NOT EXISTS `index_filter_payments_slotId_paymentId` ON `filter_payments` (`slotId`, `paymentId`)",
        "CREATE TABLE IF NOT EXISTS `filter_merchants` (`slotId` INTEGER NOT NULL, `owner` TEXT NOT NULL, `merchantId` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `owner`, `merchantId`), FOREIGN KEY(`slotId`, `owner`) REFERENCES `local_filters`(`slotId`, `owner`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`slotId`, `merchantId`) REFERENCES `merchants`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE INDEX IF NOT EXISTS `index_filter_merchants_slotId_merchantId` ON `filter_merchants` (`slotId`, `merchantId`)",
        "CREATE TABLE IF NOT EXISTS `filter_vehicles` (`slotId` INTEGER NOT NULL, `owner` TEXT NOT NULL, `vehicleId` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `owner`, `vehicleId`), FOREIGN KEY(`slotId`, `owner`) REFERENCES `local_filters`(`slotId`, `owner`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`slotId`, `vehicleId`) REFERENCES `vehicles`(`slotId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE INDEX IF NOT EXISTS `index_filter_vehicles_slotId_vehicleId` ON `filter_vehicles` (`slotId`, `vehicleId`)",
        "CREATE TABLE IF NOT EXISTS `report_presets` (`slotId` INTEGER NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, `grouping` TEXT NOT NULL, `metric` TEXT NOT NULL, `filterOwner` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`slotId`, `id`), FOREIGN KEY(`slotId`) REFERENCES `storage_slots`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`slotId`, `filterOwner`) REFERENCES `local_filters`(`slotId`, `owner`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)",
        "CREATE INDEX IF NOT EXISTS `index_report_presets_slotId_filterOwner` ON `report_presets` (`slotId`, `filterOwner`)"
    )
    // SQLite's INTEGER affinity alone accepts fractional REAL values. Enforce current
    // monetary invariants on both fresh and migrated databases without custom Room types.
    private val monetaryChecks = listOf(
        "CREATE TRIGGER IF NOT EXISTS money_expenses_insert BEFORE INSERT ON `expenses` WHEN typeof(NEW.amountCents) != 'integer' OR NEW.amountCents < 1 OR NEW.amountCents > 999999999999 OR typeof(NEW.discountCents) != 'integer' OR NEW.discountCents < 0 OR NEW.discountCents > 999999999999 OR NEW.currency != 'BRL' BEGIN SELECT RAISE(ABORT, 'Invalid monetary value'); END",
        "CREATE TRIGGER IF NOT EXISTS money_expenses_update BEFORE UPDATE ON `expenses` WHEN typeof(NEW.amountCents) != 'integer' OR NEW.amountCents < 1 OR NEW.amountCents > 999999999999 OR typeof(NEW.discountCents) != 'integer' OR NEW.discountCents < 0 OR NEW.discountCents > 999999999999 OR NEW.currency != 'BRL' BEGIN SELECT RAISE(ABORT, 'Invalid monetary value'); END",
        "CREATE TRIGGER IF NOT EXISTS money_service_items_insert BEFORE INSERT ON `service_items` WHEN typeof(NEW.amountCents) != 'integer' OR NEW.amountCents < 0 OR NEW.amountCents > 999999999999 BEGIN SELECT RAISE(ABORT, 'Invalid monetary value'); END",
        "CREATE TRIGGER IF NOT EXISTS money_service_items_update BEFORE UPDATE ON `service_items` WHEN typeof(NEW.amountCents) != 'integer' OR NEW.amountCents < 0 OR NEW.amountCents > 999999999999 BEGIN SELECT RAISE(ABORT, 'Invalid monetary value'); END",
        "CREATE TRIGGER IF NOT EXISTS money_vehicles_insert BEFORE INSERT ON `vehicles` WHEN (NEW.acquisitionCents IS NOT NULL AND (typeof(NEW.acquisitionCents) != 'integer' OR NEW.acquisitionCents < 0 OR NEW.acquisitionCents > 999999999999)) OR (NEW.saleCents IS NOT NULL AND (typeof(NEW.saleCents) != 'integer' OR NEW.saleCents < 0 OR NEW.saleCents > 999999999999)) BEGIN SELECT RAISE(ABORT, 'Invalid monetary value'); END",
        "CREATE TRIGGER IF NOT EXISTS money_vehicles_update BEFORE UPDATE ON `vehicles` WHEN (NEW.acquisitionCents IS NOT NULL AND (typeof(NEW.acquisitionCents) != 'integer' OR NEW.acquisitionCents < 0 OR NEW.acquisitionCents > 999999999999)) OR (NEW.saleCents IS NOT NULL AND (typeof(NEW.saleCents) != 'integer' OR NEW.saleCents < 0 OR NEW.saleCents > 999999999999)) BEGIN SELECT RAISE(ABORT, 'Invalid monetary value'); END"
    )
    fun installChecks(db: SupportSQLiteDatabase) { monetaryChecks.forEach(db::execSQL) }
    fun create(db: SupportSQLiteDatabase) { createStatements.forEach(db::execSQL); installChecks(db) }
    fun checkReferences(db: SupportSQLiteDatabase) {
        db.query("PRAGMA foreign_key_check").use { check(!it.moveToFirst()) { "Integridade referencial inválida; operação cancelada." } }
    }
    private fun insert(db: SupportSQLiteDatabase, sql: String, values: Array<Any?>) = db.execSQL(sql, values)
    fun insertSnapshot(db: SupportSQLiteDatabase, rows: LedgerRows) {
        rows.categories.forEach { insert(db, "INSERT INTO `categories` (`slotId`, `id`, `space`, `group`, `name`, `archived`, `updatedAt`, `position`) VALUES (?, ?, ?, ?, ?, ?, ?, ?)", arrayOf(it.slotId, it.id, it.space.name, it.group, it.name, if (it.archived) 1 else 0, it.updatedAt, it.position)) }
        rows.payments.forEach { insert(db, "INSERT INTO `payments` (`slotId`, `id`, `type`, `name`, `color`, `lastFour`, `archived`, `updatedAt`, `position`) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", arrayOf(it.slotId, it.id, it.type.name, it.name, it.color, it.lastFour, if (it.archived) 1 else 0, it.updatedAt, it.position)) }
        rows.fuels.forEach { insert(db, "INSERT INTO `fuels` (`slotId`, `id`, `name`, `category`, `unit`, `archived`, `updatedAt`, `position`) VALUES (?, ?, ?, ?, ?, ?, ?, ?)", arrayOf(it.slotId, it.id, it.name, it.category.name, it.unit.name, if (it.archived) 1 else 0, it.updatedAt, it.position)) }
        rows.drivers.forEach { insert(db, "INSERT INTO `drivers` (`slotId`, `id`, `name`, `archived`, `note`, `updatedAt`, `position`) VALUES (?, ?, ?, ?, ?, ?, ?)", arrayOf(it.slotId, it.id, it.name, if (it.archived) 1 else 0, it.note, it.updatedAt, it.position)) }
        rows.serviceTypes.forEach { insert(db, "INSERT INTO `service_types` (`slotId`, `id`, `name`, `archived`, `position`) VALUES (?, ?, ?, ?, ?)", arrayOf(it.slotId, it.id, it.name, if (it.archived) 1 else 0, it.position)) }
        rows.reasons.forEach { insert(db, "INSERT INTO `reasons` (`slotId`, `id`, `name`, `archived`, `position`) VALUES (?, ?, ?, ?, ?)", arrayOf(it.slotId, it.id, it.name, if (it.archived) 1 else 0, it.position)) }
        rows.vehicles.forEach { insert(db, "INSERT INTO `vehicles` (`slotId`, `id`, `name`, `archived`, `updatedAt`, `type`, `brand`, `model`, `manufactureYear`, `modelYear`, `propulsion`, `tankCapacity`, `distanceUnit`, `initialOdometer`, `plate`, `vin`, `renavam`, `acquisitionCents`, `saleCents`, `acquisitionDate`, `saleDate`, `note`, `speedLimit`, `position`) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", arrayOf(it.slotId, it.id, it.name, if (it.archived) 1 else 0, it.updatedAt, it.type.name, it.brand, it.model, it.manufactureYear, it.modelYear, it.propulsion.name, it.tankCapacity, it.distanceUnit.name, it.initialOdometer, it.plate, it.vin, it.renavam, it.acquisitionCents, it.saleCents, it.acquisitionDate, it.saleDate, it.note, it.speedLimit, it.position)) }
        rows.vehicleFuels.forEach { insert(db, "INSERT INTO `vehicle_fuels` (`slotId`, `vehicleId`, `fuelId`, `position`) VALUES (?, ?, ?, ?)", arrayOf(it.slotId, it.vehicleId, it.fuelId, it.position)) }
        rows.vehicleTanks.forEach { insert(db, "INSERT INTO `vehicle_tanks` (`slotId`, `vehicleId`, `position`, `capacity`) VALUES (?, ?, ?, ?)", arrayOf(it.slotId, it.vehicleId, it.position, it.capacity)) }
        rows.merchants.forEach { insert(db, "INSERT INTO `merchants` (`slotId`, `id`, `name`, `updatedAt`, `kind`, `address`, `latitude`, `longitude`, `origin`, `sourceId`, `archived`, `position`) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", arrayOf(it.slotId, it.id, it.name, it.updatedAt, it.kind.name, it.address, it.latitude, it.longitude, it.origin, it.sourceId, if (it.archived) 1 else 0, it.position)) }
        rows.merchantSectors.forEach { insert(db, "INSERT INTO `merchant_sectors` (`slotId`, `merchantId`, `sector`, `position`) VALUES (?, ?, ?, ?)", arrayOf(it.slotId, it.merchantId, it.sector.name, it.position)) }
        rows.expenses.forEach { insert(db, "INSERT INTO `expenses` (`slotId`, `id`, `space`, `categoryId`, `amountCents`, `currency`, `occurredAt`, `zoneId`, `paymentId`, `merchantId`, `vehicleId`, `note`, `place`, `latitude`, `longitude`, `fuelLiters`, `odometer`, `fuelType`, `fullTank`, `createdAt`, `updatedAt`, `entryKind`, `unitPrice`, `missedPrevious`, `importKey`, `driverId`, `fuelId`, `fuelUnit`, `distanceUnit`, `discountCents`, `reasonId`, `timeKnown`, `description`, `position`) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", arrayOf(it.slotId, it.id, it.space.name, it.categoryId, it.amountCents, it.currency, it.occurredAt, it.zoneId, it.paymentId, it.merchantId, it.vehicleId, it.note, it.place, it.latitude, it.longitude, it.fuelLiters, it.odometer, it.fuelType, if (it.fullTank) 1 else 0, it.createdAt, it.updatedAt, it.entryKind?.name, it.unitPrice, if (it.missedPrevious) 1 else 0, it.importKey, it.driverId, it.fuelId, it.fuelUnit.name, it.distanceUnit.name, it.discountCents, it.reasonId, if (it.timeKnown) 1 else 0, it.description, it.position)) }
        rows.serviceItems.forEach { insert(db, "INSERT INTO `service_items` (`slotId`, `expenseId`, `position`, `id`, `serviceTypeId`, `name`, `amountCents`, `sourceId`) VALUES (?, ?, ?, ?, ?, ?, ?, ?)", arrayOf(it.slotId, it.expenseId, it.position, it.id, it.serviceTypeId, it.name, it.amountCents, it.sourceId)) }
        rows.externalSources.forEach { insert(db, "INSERT INTO `external_sources` (`slotId`, `expenseId`, `provider`, `kind`, `recordId`, `vehicleId`, `scope`, `fingerprint`, `originalUniqueId`, `originalDate`, `suppliedVolume`, `suppliedTotal`, `suppliedPrice`, `volumeDerived`, `importedAt`, `sourceModifiedAt`, `originalPayment`, `originalDriver`, `originalRecordId`, `sourceKey`) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", arrayOf(it.slotId, it.expenseId, it.provider, it.kind, it.recordId, it.vehicleId, it.scope, it.fingerprint, it.originalUniqueId, it.originalDate, it.suppliedVolume, it.suppliedTotal, it.suppliedPrice, if (it.volumeDerived) 1 else 0, it.importedAt, it.sourceModifiedAt, it.originalPayment, it.originalDriver, it.originalRecordId, it.sourceKey)) }
        rows.reminders.forEach { insert(db, "INSERT INTO `reminders` (`slotId`, `id`, `title`, `space`, `vehicleId`, `dueDate`, `dueOdometer`, `distanceUnit`, `repeatDays`, `completed`, `createdAt`, `position`) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", arrayOf(it.slotId, it.id, it.title, it.space.name, it.vehicleId, it.dueDate, it.dueOdometer, it.distanceUnit.name, it.repeatDays, if (it.completed) 1 else 0, it.createdAt, it.position)) }
        rows.vehicleMappings.forEach { insert(db, "INSERT INTO `vehicle_mappings` (`slotId`, `provider`, `externalVehicleId`, `vehicleId`, `scope`, `position`) VALUES (?, ?, ?, ?, ?, ?)", arrayOf(it.slotId, it.provider, it.externalVehicleId, it.vehicleId, it.scope, it.position)) }
        rows.localPreferences.forEach { insert(db, "INSERT INTO `local_preferences` (`slotId`, `theme`, `startScreen`, `defaultSpace`, `hideAmounts`, `showMerchant`, `showPayment`, `showTime`, `newestFirst`, `selectedVehicleId`, `notificationsEnabled`, `defaultDriverId`, `showDriver`, `reminderLeadDays`, `reminderLeadDistance`) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", arrayOf(it.slotId, it.theme, it.startScreen, it.defaultSpace.name, if (it.hideAmounts) 1 else 0, if (it.showMerchant) 1 else 0, if (it.showPayment) 1 else 0, if (it.showTime) 1 else 0, if (it.newestFirst) 1 else 0, it.selectedVehicleId, if (it.notificationsEnabled) 1 else 0, it.defaultDriverId, if (it.showDriver) 1 else 0, it.reminderLeadDays, it.reminderLeadDistance)) }
        rows.localFilters.forEach { insert(db, "INSERT INTO `local_filters` (`slotId`, `owner`, `space`, `from`, `until`, `merchantNone`, `vehicleNone`) VALUES (?, ?, ?, ?, ?, ?, ?)", arrayOf(it.slotId, it.owner, it.space?.name, it.from, it.until, if (it.merchantNone) 1 else 0, if (it.vehicleNone) 1 else 0)) }
        rows.filterCategories.forEach { insert(db, "INSERT INTO `filter_categories` (`slotId`, `owner`, `categoryId`, `position`) VALUES (?, ?, ?, ?)", arrayOf(it.slotId, it.owner, it.categoryId, it.position)) }
        rows.filterPayments.forEach { insert(db, "INSERT INTO `filter_payments` (`slotId`, `owner`, `paymentId`, `position`) VALUES (?, ?, ?, ?)", arrayOf(it.slotId, it.owner, it.paymentId, it.position)) }
        rows.filterMerchants.forEach { insert(db, "INSERT INTO `filter_merchants` (`slotId`, `owner`, `merchantId`, `position`) VALUES (?, ?, ?, ?)", arrayOf(it.slotId, it.owner, it.merchantId, it.position)) }
        rows.filterVehicles.forEach { insert(db, "INSERT INTO `filter_vehicles` (`slotId`, `owner`, `vehicleId`, `position`) VALUES (?, ?, ?, ?)", arrayOf(it.slotId, it.owner, it.vehicleId, it.position)) }
        rows.reportPresets.forEach { insert(db, "INSERT INTO `report_presets` (`slotId`, `id`, `name`, `grouping`, `metric`, `filterOwner`, `position`) VALUES (?, ?, ?, ?, ?, ?, ?)", arrayOf(it.slotId, it.id, it.name, it.grouping, it.metric, it.filterOwner, it.position)) }
    }
    fun readSnapshot(db: SupportSQLiteDatabase, slot: Int): LedgerRows = LedgerRows(
        categories = query(db, "SELECT `slotId`, `id`, `space`, `group`, `name`, `archived`, `updatedAt`, `position` FROM `categories` WHERE slotId = ? ORDER BY position", slot) { c -> CategoryRow(
            slotId = c.getInt(0),
            id = c.getString(1),
            space = Space.valueOf(c.getString(2)),
            group = c.getString(3),
            name = c.getString(4),
            archived = (c.getInt(5) != 0),
            updatedAt = c.getString(6),
            position = c.getInt(7)
        ) },
        payments = query(db, "SELECT `slotId`, `id`, `type`, `name`, `color`, `lastFour`, `archived`, `updatedAt`, `position` FROM `payments` WHERE slotId = ? ORDER BY position", slot) { c -> PaymentRow(
            slotId = c.getInt(0),
            id = c.getString(1),
            type = PaymentType.valueOf(c.getString(2)),
            name = c.getString(3),
            color = c.getLong(4),
            lastFour = c.getString(5),
            archived = (c.getInt(6) != 0),
            updatedAt = c.getString(7),
            position = c.getInt(8)
        ) },
        fuels = query(db, "SELECT `slotId`, `id`, `name`, `category`, `unit`, `archived`, `updatedAt`, `position` FROM `fuels` WHERE slotId = ? ORDER BY position", slot) { c -> FuelRow(
            slotId = c.getInt(0),
            id = c.getString(1),
            name = c.getString(2),
            category = FuelCategory.valueOf(c.getString(3)),
            unit = FuelUnit.valueOf(c.getString(4)),
            archived = (c.getInt(5) != 0),
            updatedAt = c.getString(6),
            position = c.getInt(7)
        ) },
        drivers = query(db, "SELECT `slotId`, `id`, `name`, `archived`, `note`, `updatedAt`, `position` FROM `drivers` WHERE slotId = ? ORDER BY position", slot) { c -> DriverRow(
            slotId = c.getInt(0),
            id = c.getString(1),
            name = c.getString(2),
            archived = (c.getInt(3) != 0),
            note = c.getString(4),
            updatedAt = c.getString(5),
            position = c.getInt(6)
        ) },
        serviceTypes = query(db, "SELECT `slotId`, `id`, `name`, `archived`, `position` FROM `service_types` WHERE slotId = ? ORDER BY position", slot) { c -> ServiceTypeRow(
            slotId = c.getInt(0),
            id = c.getString(1),
            name = c.getString(2),
            archived = (c.getInt(3) != 0),
            position = c.getInt(4)
        ) },
        reasons = query(db, "SELECT `slotId`, `id`, `name`, `archived`, `position` FROM `reasons` WHERE slotId = ? ORDER BY position", slot) { c -> ReasonRow(
            slotId = c.getInt(0),
            id = c.getString(1),
            name = c.getString(2),
            archived = (c.getInt(3) != 0),
            position = c.getInt(4)
        ) },
        vehicles = query(db, "SELECT `slotId`, `id`, `name`, `archived`, `updatedAt`, `type`, `brand`, `model`, `manufactureYear`, `modelYear`, `propulsion`, `tankCapacity`, `distanceUnit`, `initialOdometer`, `plate`, `vin`, `renavam`, `acquisitionCents`, `saleCents`, `acquisitionDate`, `saleDate`, `note`, `speedLimit`, `position` FROM `vehicles` WHERE slotId = ? ORDER BY position", slot) { c -> VehicleRow(
            slotId = c.getInt(0),
            id = c.getString(1),
            name = c.getString(2),
            archived = (c.getInt(3) != 0),
            updatedAt = c.getString(4),
            type = VehicleType.valueOf(c.getString(5)),
            brand = c.getString(6),
            model = c.getString(7),
            manufactureYear = if (c.isNull(8)) null else c.getInt(8),
            modelYear = if (c.isNull(9)) null else c.getInt(9),
            propulsion = Propulsion.valueOf(c.getString(10)),
            tankCapacity = if (c.isNull(11)) null else c.getString(11),
            distanceUnit = DistanceUnit.valueOf(c.getString(12)),
            initialOdometer = if (c.isNull(13)) null else c.getString(13),
            plate = c.getString(14),
            vin = c.getString(15),
            renavam = c.getString(16),
            acquisitionCents = if (c.isNull(17)) null else c.getLong(17),
            saleCents = if (c.isNull(18)) null else c.getLong(18),
            acquisitionDate = if (c.isNull(19)) null else c.getString(19),
            saleDate = if (c.isNull(20)) null else c.getString(20),
            note = c.getString(21),
            speedLimit = if (c.isNull(22)) null else c.getInt(22),
            position = c.getInt(23)
        ) },
        vehicleFuels = query(db, "SELECT `slotId`, `vehicleId`, `fuelId`, `position` FROM `vehicle_fuels` WHERE slotId = ? ORDER BY position", slot) { c -> VehicleFuelRow(
            slotId = c.getInt(0),
            vehicleId = c.getString(1),
            fuelId = c.getString(2),
            position = c.getInt(3)
        ) },
        vehicleTanks = query(db, "SELECT `slotId`, `vehicleId`, `position`, `capacity` FROM `vehicle_tanks` WHERE slotId = ? ORDER BY position", slot) { c -> VehicleTankRow(
            slotId = c.getInt(0),
            vehicleId = c.getString(1),
            position = c.getInt(2),
            capacity = c.getString(3)
        ) },
        merchants = query(db, "SELECT `slotId`, `id`, `name`, `updatedAt`, `kind`, `address`, `latitude`, `longitude`, `origin`, `sourceId`, `archived`, `position` FROM `merchants` WHERE slotId = ? ORDER BY position", slot) { c -> MerchantRow(
            slotId = c.getInt(0),
            id = c.getString(1),
            name = c.getString(2),
            updatedAt = c.getString(3),
            kind = MerchantKind.valueOf(c.getString(4)),
            address = c.getString(5),
            latitude = if (c.isNull(6)) null else c.getString(6),
            longitude = if (c.isNull(7)) null else c.getString(7),
            origin = c.getString(8),
            sourceId = if (c.isNull(9)) null else c.getString(9),
            archived = (c.getInt(10) != 0),
            position = c.getInt(11)
        ) },
        merchantSectors = query(db, "SELECT `slotId`, `merchantId`, `sector`, `position` FROM `merchant_sectors` WHERE slotId = ? ORDER BY position", slot) { c -> MerchantSectorRow(
            slotId = c.getInt(0),
            merchantId = c.getString(1),
            sector = EntryKind.valueOf(c.getString(2)),
            position = c.getInt(3)
        ) },
        expenses = query(db, "SELECT `slotId`, `id`, `space`, `categoryId`, `amountCents`, `currency`, `occurredAt`, `zoneId`, `paymentId`, `merchantId`, `vehicleId`, `note`, `place`, `latitude`, `longitude`, `fuelLiters`, `odometer`, `fuelType`, `fullTank`, `createdAt`, `updatedAt`, `entryKind`, `unitPrice`, `missedPrevious`, `importKey`, `driverId`, `fuelId`, `fuelUnit`, `distanceUnit`, `discountCents`, `reasonId`, `timeKnown`, `description`, `position` FROM `expenses` WHERE slotId = ? ORDER BY position", slot) { c -> ExpenseRow(
            slotId = c.getInt(0),
            id = c.getString(1),
            space = Space.valueOf(c.getString(2)),
            categoryId = c.getString(3),
            amountCents = c.getLong(4),
            currency = c.getString(5),
            occurredAt = c.getString(6),
            zoneId = c.getString(7),
            paymentId = c.getString(8),
            merchantId = if (c.isNull(9)) null else c.getString(9),
            vehicleId = if (c.isNull(10)) null else c.getString(10),
            note = c.getString(11),
            place = c.getString(12),
            latitude = if (c.isNull(13)) null else c.getString(13),
            longitude = if (c.isNull(14)) null else c.getString(14),
            fuelLiters = if (c.isNull(15)) null else c.getString(15),
            odometer = if (c.isNull(16)) null else c.getString(16),
            fuelType = c.getString(17),
            fullTank = (c.getInt(18) != 0),
            createdAt = c.getString(19),
            updatedAt = c.getString(20),
            entryKind = if (c.isNull(21)) null else EntryKind.valueOf(c.getString(21)),
            unitPrice = if (c.isNull(22)) null else c.getString(22),
            missedPrevious = (c.getInt(23) != 0),
            importKey = if (c.isNull(24)) null else c.getString(24),
            driverId = if (c.isNull(25)) null else c.getString(25),
            fuelId = if (c.isNull(26)) null else c.getString(26),
            fuelUnit = FuelUnit.valueOf(c.getString(27)),
            distanceUnit = DistanceUnit.valueOf(c.getString(28)),
            discountCents = c.getLong(29),
            reasonId = if (c.isNull(30)) null else c.getString(30),
            timeKnown = (c.getInt(31) != 0),
            description = c.getString(32),
            position = c.getInt(33)
        ) },
        serviceItems = query(db, "SELECT `slotId`, `expenseId`, `position`, `id`, `serviceTypeId`, `name`, `amountCents`, `sourceId` FROM `service_items` WHERE slotId = ? ORDER BY position", slot) { c -> ServiceItemRow(
            slotId = c.getInt(0),
            expenseId = c.getString(1),
            position = c.getInt(2),
            id = c.getString(3),
            serviceTypeId = if (c.isNull(4)) null else c.getString(4),
            name = c.getString(5),
            amountCents = c.getLong(6),
            sourceId = if (c.isNull(7)) null else c.getString(7)
        ) },
        externalSources = query(db, "SELECT `slotId`, `expenseId`, `provider`, `kind`, `recordId`, `vehicleId`, `scope`, `fingerprint`, `originalUniqueId`, `originalDate`, `suppliedVolume`, `suppliedTotal`, `suppliedPrice`, `volumeDerived`, `importedAt`, `sourceModifiedAt`, `originalPayment`, `originalDriver`, `originalRecordId`, `sourceKey` FROM `external_sources` WHERE slotId = ? ORDER BY `slotId`, `expenseId`", slot) { c -> ExternalSourceRow(
            slotId = c.getInt(0),
            expenseId = c.getString(1),
            provider = c.getString(2),
            kind = c.getString(3),
            recordId = c.getString(4),
            vehicleId = c.getString(5),
            scope = c.getString(6),
            fingerprint = c.getString(7),
            originalUniqueId = if (c.isNull(8)) null else c.getString(8),
            originalDate = if (c.isNull(9)) null else c.getString(9),
            suppliedVolume = if (c.isNull(10)) null else c.getString(10),
            suppliedTotal = if (c.isNull(11)) null else c.getString(11),
            suppliedPrice = if (c.isNull(12)) null else c.getString(12),
            volumeDerived = (c.getInt(13) != 0),
            importedAt = c.getString(14),
            sourceModifiedAt = if (c.isNull(15)) null else c.getString(15),
            originalPayment = if (c.isNull(16)) null else c.getString(16),
            originalDriver = if (c.isNull(17)) null else c.getString(17),
            originalRecordId = if (c.isNull(18)) null else c.getString(18),
            sourceKey = c.getString(19)
        ) },
        reminders = query(db, "SELECT `slotId`, `id`, `title`, `space`, `vehicleId`, `dueDate`, `dueOdometer`, `distanceUnit`, `repeatDays`, `completed`, `createdAt`, `position` FROM `reminders` WHERE slotId = ? ORDER BY position", slot) { c -> ReminderRow(
            slotId = c.getInt(0),
            id = c.getString(1),
            title = c.getString(2),
            space = Space.valueOf(c.getString(3)),
            vehicleId = if (c.isNull(4)) null else c.getString(4),
            dueDate = if (c.isNull(5)) null else c.getString(5),
            dueOdometer = if (c.isNull(6)) null else c.getString(6),
            distanceUnit = DistanceUnit.valueOf(c.getString(7)),
            repeatDays = if (c.isNull(8)) null else c.getInt(8),
            completed = (c.getInt(9) != 0),
            createdAt = c.getString(10),
            position = c.getInt(11)
        ) },
        vehicleMappings = query(db, "SELECT `slotId`, `provider`, `externalVehicleId`, `vehicleId`, `scope`, `position` FROM `vehicle_mappings` WHERE slotId = ? ORDER BY position", slot) { c -> VehicleMappingRow(
            slotId = c.getInt(0),
            provider = c.getString(1),
            externalVehicleId = c.getString(2),
            vehicleId = c.getString(3),
            scope = c.getString(4),
            position = c.getInt(5)
        ) },
        localPreferences = query(db, "SELECT `slotId`, `theme`, `startScreen`, `defaultSpace`, `hideAmounts`, `showMerchant`, `showPayment`, `showTime`, `newestFirst`, `selectedVehicleId`, `notificationsEnabled`, `defaultDriverId`, `showDriver`, `reminderLeadDays`, `reminderLeadDistance` FROM `local_preferences` WHERE slotId = ? ORDER BY `slotId`", slot) { c -> PreferencesRow(
            slotId = c.getInt(0),
            theme = c.getString(1),
            startScreen = c.getString(2),
            defaultSpace = Space.valueOf(c.getString(3)),
            hideAmounts = (c.getInt(4) != 0),
            showMerchant = (c.getInt(5) != 0),
            showPayment = (c.getInt(6) != 0),
            showTime = (c.getInt(7) != 0),
            newestFirst = (c.getInt(8) != 0),
            selectedVehicleId = if (c.isNull(9)) null else c.getString(9),
            notificationsEnabled = (c.getInt(10) != 0),
            defaultDriverId = if (c.isNull(11)) null else c.getString(11),
            showDriver = (c.getInt(12) != 0),
            reminderLeadDays = c.getInt(13),
            reminderLeadDistance = c.getString(14)
        ) },
        localFilters = query(db, "SELECT `slotId`, `owner`, `space`, `from`, `until`, `merchantNone`, `vehicleNone` FROM `local_filters` WHERE slotId = ? ORDER BY `slotId`, `owner`", slot) { c -> FilterRow(
            slotId = c.getInt(0),
            owner = c.getString(1),
            space = if (c.isNull(2)) null else Space.valueOf(c.getString(2)),
            from = c.getString(3),
            until = c.getString(4),
            merchantNone = (c.getInt(5) != 0),
            vehicleNone = (c.getInt(6) != 0)
        ) },
        filterCategories = query(db, "SELECT `slotId`, `owner`, `categoryId`, `position` FROM `filter_categories` WHERE slotId = ? ORDER BY position", slot) { c -> FilterCategoryRow(
            slotId = c.getInt(0),
            owner = c.getString(1),
            categoryId = c.getString(2),
            position = c.getInt(3)
        ) },
        filterPayments = query(db, "SELECT `slotId`, `owner`, `paymentId`, `position` FROM `filter_payments` WHERE slotId = ? ORDER BY position", slot) { c -> FilterPaymentRow(
            slotId = c.getInt(0),
            owner = c.getString(1),
            paymentId = c.getString(2),
            position = c.getInt(3)
        ) },
        filterMerchants = query(db, "SELECT `slotId`, `owner`, `merchantId`, `position` FROM `filter_merchants` WHERE slotId = ? ORDER BY position", slot) { c -> FilterMerchantRow(
            slotId = c.getInt(0),
            owner = c.getString(1),
            merchantId = c.getString(2),
            position = c.getInt(3)
        ) },
        filterVehicles = query(db, "SELECT `slotId`, `owner`, `vehicleId`, `position` FROM `filter_vehicles` WHERE slotId = ? ORDER BY position", slot) { c -> FilterVehicleRow(
            slotId = c.getInt(0),
            owner = c.getString(1),
            vehicleId = c.getString(2),
            position = c.getInt(3)
        ) },
        reportPresets = query(db, "SELECT `slotId`, `id`, `name`, `grouping`, `metric`, `filterOwner`, `position` FROM `report_presets` WHERE slotId = ? ORDER BY position", slot) { c -> PresetRow(
            slotId = c.getInt(0),
            id = c.getString(1),
            name = c.getString(2),
            grouping = c.getString(3),
            metric = c.getString(4),
            filterOwner = c.getString(5),
            position = c.getInt(6)
        ) }
    )
    private inline fun <T> query(db: SupportSQLiteDatabase, sql: String, slot: Int, row: (Cursor) -> T): List<T> =
        db.query(sql, arrayOf(slot)).use { cursor -> buildList { while (cursor.moveToNext()) add(row(cursor)) } }
}
