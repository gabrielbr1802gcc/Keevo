package app.keevo.data

import androidx.room.*
import app.keevo.core.*

@Dao
abstract class LedgerDao {
    @Query("SELECT EXISTS(SELECT 1 FROM storage_slots WHERE id = :slot)")
    abstract suspend fun hasSlot(slot: Int): Boolean
    @Upsert abstract suspend fun putSlot(row: StorageSlotRow)
    @Query("SELECT * FROM legacy_ledger WHERE id = 1")
    abstract suspend fun legacy(): LegacyLedgerRow?
    @Query("SELECT * FROM categories WHERE slotId = :slot ORDER BY position")
    abstract suspend fun categories(slot: Int): List<CategoryRow>
    @Upsert abstract suspend fun putCategoryRow(rows: List<CategoryRow>)
    @Delete abstract suspend fun deleteCategoryRow(rows: List<CategoryRow>)
    @Query("SELECT * FROM payments WHERE slotId = :slot ORDER BY position")
    abstract suspend fun payments(slot: Int): List<PaymentRow>
    @Upsert abstract suspend fun putPaymentRow(rows: List<PaymentRow>)
    @Delete abstract suspend fun deletePaymentRow(rows: List<PaymentRow>)
    @Query("SELECT * FROM fuels WHERE slotId = :slot ORDER BY position")
    abstract suspend fun fuels(slot: Int): List<FuelRow>
    @Upsert abstract suspend fun putFuelRow(rows: List<FuelRow>)
    @Delete abstract suspend fun deleteFuelRow(rows: List<FuelRow>)
    @Query("SELECT * FROM drivers WHERE slotId = :slot ORDER BY position")
    abstract suspend fun drivers(slot: Int): List<DriverRow>
    @Upsert abstract suspend fun putDriverRow(rows: List<DriverRow>)
    @Delete abstract suspend fun deleteDriverRow(rows: List<DriverRow>)
    @Query("SELECT * FROM service_types WHERE slotId = :slot ORDER BY position")
    abstract suspend fun serviceTypes(slot: Int): List<ServiceTypeRow>
    @Upsert abstract suspend fun putServiceTypeRow(rows: List<ServiceTypeRow>)
    @Delete abstract suspend fun deleteServiceTypeRow(rows: List<ServiceTypeRow>)
    @Query("SELECT * FROM reasons WHERE slotId = :slot ORDER BY position")
    abstract suspend fun reasons(slot: Int): List<ReasonRow>
    @Upsert abstract suspend fun putReasonRow(rows: List<ReasonRow>)
    @Delete abstract suspend fun deleteReasonRow(rows: List<ReasonRow>)
    @Query("SELECT * FROM vehicles WHERE slotId = :slot ORDER BY position")
    abstract suspend fun vehicles(slot: Int): List<VehicleRow>
    @Upsert abstract suspend fun putVehicleRow(rows: List<VehicleRow>)
    @Delete abstract suspend fun deleteVehicleRow(rows: List<VehicleRow>)
    @Query("SELECT * FROM vehicle_fuels WHERE slotId = :slot ORDER BY position")
    abstract suspend fun vehicleFuels(slot: Int): List<VehicleFuelRow>
    @Upsert abstract suspend fun putVehicleFuelRow(rows: List<VehicleFuelRow>)
    @Delete abstract suspend fun deleteVehicleFuelRow(rows: List<VehicleFuelRow>)
    @Query("SELECT * FROM vehicle_tanks WHERE slotId = :slot ORDER BY position")
    abstract suspend fun vehicleTanks(slot: Int): List<VehicleTankRow>
    @Upsert abstract suspend fun putVehicleTankRow(rows: List<VehicleTankRow>)
    @Delete abstract suspend fun deleteVehicleTankRow(rows: List<VehicleTankRow>)
    @Query("SELECT * FROM merchants WHERE slotId = :slot ORDER BY position")
    abstract suspend fun merchants(slot: Int): List<MerchantRow>
    @Upsert abstract suspend fun putMerchantRow(rows: List<MerchantRow>)
    @Delete abstract suspend fun deleteMerchantRow(rows: List<MerchantRow>)
    @Query("SELECT * FROM merchant_sectors WHERE slotId = :slot ORDER BY position")
    abstract suspend fun merchantSectors(slot: Int): List<MerchantSectorRow>
    @Upsert abstract suspend fun putMerchantSectorRow(rows: List<MerchantSectorRow>)
    @Delete abstract suspend fun deleteMerchantSectorRow(rows: List<MerchantSectorRow>)
    @Query("SELECT * FROM expenses WHERE slotId = :slot ORDER BY position")
    abstract suspend fun expenses(slot: Int): List<ExpenseRow>
    @Upsert abstract suspend fun putExpenseRow(rows: List<ExpenseRow>)
    @Delete abstract suspend fun deleteExpenseRow(rows: List<ExpenseRow>)
    @Query("SELECT * FROM service_items WHERE slotId = :slot ORDER BY position")
    abstract suspend fun serviceItems(slot: Int): List<ServiceItemRow>
    @Upsert abstract suspend fun putServiceItemRow(rows: List<ServiceItemRow>)
    @Delete abstract suspend fun deleteServiceItemRow(rows: List<ServiceItemRow>)
    @Query("SELECT * FROM external_sources WHERE slotId = :slot ORDER BY `slotId`, `expenseId`")
    abstract suspend fun externalSources(slot: Int): List<ExternalSourceRow>
    @Upsert abstract suspend fun putExternalSourceRow(rows: List<ExternalSourceRow>)
    @Delete abstract suspend fun deleteExternalSourceRow(rows: List<ExternalSourceRow>)
    @Query("SELECT * FROM reminders WHERE slotId = :slot ORDER BY position")
    abstract suspend fun reminders(slot: Int): List<ReminderRow>
    @Upsert abstract suspend fun putReminderRow(rows: List<ReminderRow>)
    @Delete abstract suspend fun deleteReminderRow(rows: List<ReminderRow>)
    @Query("SELECT * FROM vehicle_mappings WHERE slotId = :slot ORDER BY position")
    abstract suspend fun vehicleMappings(slot: Int): List<VehicleMappingRow>
    @Upsert abstract suspend fun putVehicleMappingRow(rows: List<VehicleMappingRow>)
    @Delete abstract suspend fun deleteVehicleMappingRow(rows: List<VehicleMappingRow>)
    @Query("SELECT * FROM local_preferences WHERE slotId = :slot ORDER BY `slotId`")
    abstract suspend fun localPreferences(slot: Int): List<PreferencesRow>
    @Upsert abstract suspend fun putPreferencesRow(rows: List<PreferencesRow>)
    @Delete abstract suspend fun deletePreferencesRow(rows: List<PreferencesRow>)
    @Query("SELECT * FROM local_filters WHERE slotId = :slot ORDER BY `slotId`, `owner`")
    abstract suspend fun localFilters(slot: Int): List<FilterRow>
    @Upsert abstract suspend fun putFilterRow(rows: List<FilterRow>)
    @Delete abstract suspend fun deleteFilterRow(rows: List<FilterRow>)
    @Query("SELECT * FROM filter_categories WHERE slotId = :slot ORDER BY position")
    abstract suspend fun filterCategories(slot: Int): List<FilterCategoryRow>
    @Upsert abstract suspend fun putFilterCategoryRow(rows: List<FilterCategoryRow>)
    @Delete abstract suspend fun deleteFilterCategoryRow(rows: List<FilterCategoryRow>)
    @Query("SELECT * FROM filter_payments WHERE slotId = :slot ORDER BY position")
    abstract suspend fun filterPayments(slot: Int): List<FilterPaymentRow>
    @Upsert abstract suspend fun putFilterPaymentRow(rows: List<FilterPaymentRow>)
    @Delete abstract suspend fun deleteFilterPaymentRow(rows: List<FilterPaymentRow>)
    @Query("SELECT * FROM filter_merchants WHERE slotId = :slot ORDER BY position")
    abstract suspend fun filterMerchants(slot: Int): List<FilterMerchantRow>
    @Upsert abstract suspend fun putFilterMerchantRow(rows: List<FilterMerchantRow>)
    @Delete abstract suspend fun deleteFilterMerchantRow(rows: List<FilterMerchantRow>)
    @Query("SELECT * FROM filter_vehicles WHERE slotId = :slot ORDER BY position")
    abstract suspend fun filterVehicles(slot: Int): List<FilterVehicleRow>
    @Upsert abstract suspend fun putFilterVehicleRow(rows: List<FilterVehicleRow>)
    @Delete abstract suspend fun deleteFilterVehicleRow(rows: List<FilterVehicleRow>)
    @Query("SELECT * FROM report_presets WHERE slotId = :slot ORDER BY position")
    abstract suspend fun reportPresets(slot: Int): List<PresetRow>
    @Upsert abstract suspend fun putPresetRow(rows: List<PresetRow>)
    @Delete abstract suspend fun deletePresetRow(rows: List<PresetRow>)

    @Transaction
    open suspend fun readRows(slot: Int): LedgerRows = LedgerRows(
        categories = categories(slot),
        payments = payments(slot),
        fuels = fuels(slot),
        drivers = drivers(slot),
        serviceTypes = serviceTypes(slot),
        reasons = reasons(slot),
        vehicles = vehicles(slot),
        vehicleFuels = vehicleFuels(slot),
        vehicleTanks = vehicleTanks(slot),
        merchants = merchants(slot),
        merchantSectors = merchantSectors(slot),
        expenses = expenses(slot),
        serviceItems = serviceItems(slot),
        externalSources = externalSources(slot),
        reminders = reminders(slot),
        vehicleMappings = vehicleMappings(slot),
        localPreferences = localPreferences(slot),
        localFilters = localFilters(slot),
        filterCategories = filterCategories(slot),
        filterPayments = filterPayments(slot),
        filterMerchants = filterMerchants(slot),
        filterVehicles = filterVehicles(slot),
        reportPresets = reportPresets(slot)
    )

    /** Must run inside the caller's transaction, including validation before commit. */
    internal suspend fun writeRows(old: LedgerRows?, next: LedgerRows) {
        val oldCategoryRow = old?.categories.orEmpty().associateBy { listOf(it.slotId, it.id) }
        val newCategoryRow = next.categories.associateBy { listOf(it.slotId, it.id) }
        val oldPaymentRow = old?.payments.orEmpty().associateBy { listOf(it.slotId, it.id) }
        val newPaymentRow = next.payments.associateBy { listOf(it.slotId, it.id) }
        val oldFuelRow = old?.fuels.orEmpty().associateBy { listOf(it.slotId, it.id) }
        val newFuelRow = next.fuels.associateBy { listOf(it.slotId, it.id) }
        val oldDriverRow = old?.drivers.orEmpty().associateBy { listOf(it.slotId, it.id) }
        val newDriverRow = next.drivers.associateBy { listOf(it.slotId, it.id) }
        val oldServiceTypeRow = old?.serviceTypes.orEmpty().associateBy { listOf(it.slotId, it.id) }
        val newServiceTypeRow = next.serviceTypes.associateBy { listOf(it.slotId, it.id) }
        val oldReasonRow = old?.reasons.orEmpty().associateBy { listOf(it.slotId, it.id) }
        val newReasonRow = next.reasons.associateBy { listOf(it.slotId, it.id) }
        val oldVehicleRow = old?.vehicles.orEmpty().associateBy { listOf(it.slotId, it.id) }
        val newVehicleRow = next.vehicles.associateBy { listOf(it.slotId, it.id) }
        val oldVehicleFuelRow = old?.vehicleFuels.orEmpty().associateBy { listOf(it.slotId, it.vehicleId, it.fuelId) }
        val newVehicleFuelRow = next.vehicleFuels.associateBy { listOf(it.slotId, it.vehicleId, it.fuelId) }
        val oldVehicleTankRow = old?.vehicleTanks.orEmpty().associateBy { listOf(it.slotId, it.vehicleId, it.position) }
        val newVehicleTankRow = next.vehicleTanks.associateBy { listOf(it.slotId, it.vehicleId, it.position) }
        val oldMerchantRow = old?.merchants.orEmpty().associateBy { listOf(it.slotId, it.id) }
        val newMerchantRow = next.merchants.associateBy { listOf(it.slotId, it.id) }
        val oldMerchantSectorRow = old?.merchantSectors.orEmpty().associateBy { listOf(it.slotId, it.merchantId, it.sector) }
        val newMerchantSectorRow = next.merchantSectors.associateBy { listOf(it.slotId, it.merchantId, it.sector) }
        val oldExpenseRow = old?.expenses.orEmpty().associateBy { listOf(it.slotId, it.id) }
        val newExpenseRow = next.expenses.associateBy { listOf(it.slotId, it.id) }
        val oldServiceItemRow = old?.serviceItems.orEmpty().associateBy { listOf(it.slotId, it.expenseId, it.position) }
        val newServiceItemRow = next.serviceItems.associateBy { listOf(it.slotId, it.expenseId, it.position) }
        val oldExternalSourceRow = old?.externalSources.orEmpty().associateBy { listOf(it.slotId, it.expenseId) }
        val newExternalSourceRow = next.externalSources.associateBy { listOf(it.slotId, it.expenseId) }
        val oldReminderRow = old?.reminders.orEmpty().associateBy { listOf(it.slotId, it.id) }
        val newReminderRow = next.reminders.associateBy { listOf(it.slotId, it.id) }
        val oldVehicleMappingRow = old?.vehicleMappings.orEmpty().associateBy { listOf(it.slotId, it.provider, it.scope, it.externalVehicleId) }
        val newVehicleMappingRow = next.vehicleMappings.associateBy { listOf(it.slotId, it.provider, it.scope, it.externalVehicleId) }
        val oldPreferencesRow = old?.localPreferences.orEmpty().associateBy { listOf(it.slotId) }
        val newPreferencesRow = next.localPreferences.associateBy { listOf(it.slotId) }
        val oldFilterRow = old?.localFilters.orEmpty().associateBy { listOf(it.slotId, it.owner) }
        val newFilterRow = next.localFilters.associateBy { listOf(it.slotId, it.owner) }
        val oldFilterCategoryRow = old?.filterCategories.orEmpty().associateBy { listOf(it.slotId, it.owner, it.categoryId) }
        val newFilterCategoryRow = next.filterCategories.associateBy { listOf(it.slotId, it.owner, it.categoryId) }
        val oldFilterPaymentRow = old?.filterPayments.orEmpty().associateBy { listOf(it.slotId, it.owner, it.paymentId) }
        val newFilterPaymentRow = next.filterPayments.associateBy { listOf(it.slotId, it.owner, it.paymentId) }
        val oldFilterMerchantRow = old?.filterMerchants.orEmpty().associateBy { listOf(it.slotId, it.owner, it.merchantId) }
        val newFilterMerchantRow = next.filterMerchants.associateBy { listOf(it.slotId, it.owner, it.merchantId) }
        val oldFilterVehicleRow = old?.filterVehicles.orEmpty().associateBy { listOf(it.slotId, it.owner, it.vehicleId) }
        val newFilterVehicleRow = next.filterVehicles.associateBy { listOf(it.slotId, it.owner, it.vehicleId) }
        val oldPresetRow = old?.reportPresets.orEmpty().associateBy { listOf(it.slotId, it.id) }
        val newPresetRow = next.reportPresets.associateBy { listOf(it.slotId, it.id) }
        oldPresetRow.filter { it.key !in newPresetRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deletePresetRow(it) }
        oldFilterVehicleRow.filter { it.key !in newFilterVehicleRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteFilterVehicleRow(it) }
        oldFilterMerchantRow.filter { it.key !in newFilterMerchantRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteFilterMerchantRow(it) }
        oldFilterPaymentRow.filter { it.key !in newFilterPaymentRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteFilterPaymentRow(it) }
        oldFilterCategoryRow.filter { it.key !in newFilterCategoryRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteFilterCategoryRow(it) }
        oldFilterRow.filter { it.key !in newFilterRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteFilterRow(it) }
        oldPreferencesRow.filter { it.key !in newPreferencesRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deletePreferencesRow(it) }
        oldVehicleMappingRow.filter { it.key !in newVehicleMappingRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteVehicleMappingRow(it) }
        oldReminderRow.filter { it.key !in newReminderRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteReminderRow(it) }
        oldExternalSourceRow.filter { it.key !in newExternalSourceRow || newExternalSourceRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteExternalSourceRow(it) }
        oldServiceItemRow.filter { it.key !in newServiceItemRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteServiceItemRow(it) }
        oldExpenseRow.filter { it.key !in newExpenseRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteExpenseRow(it) }
        oldMerchantSectorRow.filter { it.key !in newMerchantSectorRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteMerchantSectorRow(it) }
        oldMerchantRow.filter { it.key !in newMerchantRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteMerchantRow(it) }
        oldVehicleTankRow.filter { it.key !in newVehicleTankRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteVehicleTankRow(it) }
        oldVehicleFuelRow.filter { it.key !in newVehicleFuelRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteVehicleFuelRow(it) }
        oldVehicleRow.filter { it.key !in newVehicleRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteVehicleRow(it) }
        oldReasonRow.filter { it.key !in newReasonRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteReasonRow(it) }
        oldServiceTypeRow.filter { it.key !in newServiceTypeRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteServiceTypeRow(it) }
        oldDriverRow.filter { it.key !in newDriverRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteDriverRow(it) }
        oldFuelRow.filter { it.key !in newFuelRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteFuelRow(it) }
        oldPaymentRow.filter { it.key !in newPaymentRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deletePaymentRow(it) }
        oldCategoryRow.filter { it.key !in newCategoryRow }.values.toList().takeIf { it.isNotEmpty() }?.let { deleteCategoryRow(it) }
        newCategoryRow.filter { oldCategoryRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putCategoryRow(it) }
        newPaymentRow.filter { oldPaymentRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putPaymentRow(it) }
        newFuelRow.filter { oldFuelRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putFuelRow(it) }
        newDriverRow.filter { oldDriverRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putDriverRow(it) }
        newServiceTypeRow.filter { oldServiceTypeRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putServiceTypeRow(it) }
        newReasonRow.filter { oldReasonRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putReasonRow(it) }
        newVehicleRow.filter { oldVehicleRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putVehicleRow(it) }
        newVehicleFuelRow.filter { oldVehicleFuelRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putVehicleFuelRow(it) }
        newVehicleTankRow.filter { oldVehicleTankRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putVehicleTankRow(it) }
        newMerchantRow.filter { oldMerchantRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putMerchantRow(it) }
        newMerchantSectorRow.filter { oldMerchantSectorRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putMerchantSectorRow(it) }
        newExpenseRow.filter { oldExpenseRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putExpenseRow(it) }
        newServiceItemRow.filter { oldServiceItemRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putServiceItemRow(it) }
        newExternalSourceRow.filter { oldExternalSourceRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putExternalSourceRow(it) }
        newReminderRow.filter { oldReminderRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putReminderRow(it) }
        newVehicleMappingRow.filter { oldVehicleMappingRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putVehicleMappingRow(it) }
        newPreferencesRow.filter { oldPreferencesRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putPreferencesRow(it) }
        newFilterRow.filter { oldFilterRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putFilterRow(it) }
        newFilterCategoryRow.filter { oldFilterCategoryRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putFilterCategoryRow(it) }
        newFilterPaymentRow.filter { oldFilterPaymentRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putFilterPaymentRow(it) }
        newFilterMerchantRow.filter { oldFilterMerchantRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putFilterMerchantRow(it) }
        newFilterVehicleRow.filter { oldFilterVehicleRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putFilterVehicleRow(it) }
        newPresetRow.filter { oldPresetRow[it.key] != it.value }.values.toList().takeIf { it.isNotEmpty() }?.let { putPresetRow(it) }
    }
}
