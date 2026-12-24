package app.keevo.data

import androidx.room.*
import app.keevo.core.*

/** Room-only scalar rows. Domain IDs are preserved inside each active/recovery slot. */
@Entity(tableName = "storage_slots", primaryKeys = ["id"])
data class StorageSlotRow(
    val id: Int
)

@Entity(tableName = "legacy_ledger", primaryKeys = ["id"])
data class LegacyLedgerRow(
    val id: Int,
    val json: String
)

@Entity(tableName = "categories", primaryKeys = ["slotId", "id"], foreignKeys = [
    ForeignKey(entity = StorageSlotRow::class, parentColumns = ["id"], childColumns = ["slotId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
], indices = [Index(value = ["slotId", "id", "space"], unique = true)])
data class CategoryRow(
    val slotId: Int,
    val id: String,
    val space: Space,
    val group: String,
    val name: String,
    val archived: Boolean,
    val updatedAt: String,
    val position: Int
)

@Entity(tableName = "payments", primaryKeys = ["slotId", "id"], foreignKeys = [
    ForeignKey(entity = StorageSlotRow::class, parentColumns = ["id"], childColumns = ["slotId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
])
data class PaymentRow(
    val slotId: Int,
    val id: String,
    val type: PaymentType,
    val name: String,
    val color: Long,
    val lastFour: String,
    val archived: Boolean,
    val updatedAt: String,
    val position: Int
)

@Entity(tableName = "fuels", primaryKeys = ["slotId", "id"], foreignKeys = [
    ForeignKey(entity = StorageSlotRow::class, parentColumns = ["id"], childColumns = ["slotId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
])
data class FuelRow(
    val slotId: Int,
    val id: String,
    val name: String,
    val category: FuelCategory,
    val unit: FuelUnit,
    val archived: Boolean,
    val updatedAt: String,
    val position: Int
)

@Entity(tableName = "drivers", primaryKeys = ["slotId", "id"], foreignKeys = [
    ForeignKey(entity = StorageSlotRow::class, parentColumns = ["id"], childColumns = ["slotId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
])
data class DriverRow(
    val slotId: Int,
    val id: String,
    val name: String,
    val archived: Boolean,
    val note: String,
    val updatedAt: String,
    val position: Int
)

@Entity(tableName = "service_types", primaryKeys = ["slotId", "id"], foreignKeys = [
    ForeignKey(entity = StorageSlotRow::class, parentColumns = ["id"], childColumns = ["slotId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
])
data class ServiceTypeRow(
    val slotId: Int,
    val id: String,
    val name: String,
    val archived: Boolean,
    val position: Int
)

@Entity(tableName = "reasons", primaryKeys = ["slotId", "id"], foreignKeys = [
    ForeignKey(entity = StorageSlotRow::class, parentColumns = ["id"], childColumns = ["slotId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
])
data class ReasonRow(
    val slotId: Int,
    val id: String,
    val name: String,
    val archived: Boolean,
    val position: Int
)

@Entity(tableName = "vehicles", primaryKeys = ["slotId", "id"], foreignKeys = [
    ForeignKey(entity = StorageSlotRow::class, parentColumns = ["id"], childColumns = ["slotId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
])
data class VehicleRow(
    val slotId: Int,
    val id: String,
    val name: String,
    val archived: Boolean,
    val updatedAt: String,
    val type: VehicleType,
    val brand: String,
    val model: String,
    val manufactureYear: Int?,
    val modelYear: Int?,
    val propulsion: Propulsion,
    val tankCapacity: String?,
    val distanceUnit: DistanceUnit,
    val initialOdometer: String?,
    val plate: String,
    val vin: String,
    val renavam: String,
    val acquisitionCents: Long?,
    val saleCents: Long?,
    val acquisitionDate: String?,
    val saleDate: String?,
    val note: String,
    val speedLimit: Int?,
    val position: Int
)

@Entity(tableName = "vehicle_fuels", primaryKeys = ["slotId", "vehicleId", "fuelId"], foreignKeys = [
    ForeignKey(entity = VehicleRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "vehicleId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true),
    ForeignKey(entity = FuelRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "fuelId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
], indices = [Index(value = ["slotId", "fuelId"])])
data class VehicleFuelRow(
    val slotId: Int,
    val vehicleId: String,
    val fuelId: String,
    val position: Int
)

@Entity(tableName = "vehicle_tanks", primaryKeys = ["slotId", "vehicleId", "position"], foreignKeys = [
    ForeignKey(entity = VehicleRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "vehicleId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
])
data class VehicleTankRow(
    val slotId: Int,
    val vehicleId: String,
    val position: Int,
    val capacity: String
)

@Entity(tableName = "merchants", primaryKeys = ["slotId", "id"], foreignKeys = [
    ForeignKey(entity = StorageSlotRow::class, parentColumns = ["id"], childColumns = ["slotId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
])
data class MerchantRow(
    val slotId: Int,
    val id: String,
    val name: String,
    val updatedAt: String,
    val kind: MerchantKind,
    val address: String,
    val latitude: String?,
    val longitude: String?,
    val origin: String,
    val sourceId: String?,
    val archived: Boolean,
    val position: Int
)

@Entity(tableName = "merchant_sectors", primaryKeys = ["slotId", "merchantId", "sector"], foreignKeys = [
    ForeignKey(entity = MerchantRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "merchantId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
])
data class MerchantSectorRow(
    val slotId: Int,
    val merchantId: String,
    val sector: EntryKind,
    val position: Int
)

@Entity(tableName = "expenses", primaryKeys = ["slotId", "id"], foreignKeys = [
    ForeignKey(entity = StorageSlotRow::class, parentColumns = ["id"], childColumns = ["slotId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true),
    ForeignKey(entity = CategoryRow::class, parentColumns = ["slotId", "id", "space"], childColumns = ["slotId", "categoryId", "space"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true),
    ForeignKey(entity = PaymentRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "paymentId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true),
    ForeignKey(entity = MerchantRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "merchantId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true),
    ForeignKey(entity = VehicleRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "vehicleId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true),
    ForeignKey(entity = DriverRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "driverId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true),
    ForeignKey(entity = FuelRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "fuelId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true),
    ForeignKey(entity = ReasonRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "reasonId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
], indices = [Index(value = ["slotId", "occurredAt"]), Index(value = ["slotId", "vehicleId", "occurredAt"]), Index(value = ["slotId", "importKey"]), Index(value = ["slotId", "categoryId", "space"]), Index(value = ["slotId", "paymentId"]), Index(value = ["slotId", "merchantId"]), Index(value = ["slotId", "driverId"]), Index(value = ["slotId", "fuelId"]), Index(value = ["slotId", "reasonId"])])
data class ExpenseRow(
    val slotId: Int,
    val id: String,
    val space: Space,
    val categoryId: String,
    val amountCents: Long,
    val currency: String,
    val occurredAt: String,
    val zoneId: String,
    val paymentId: String,
    val merchantId: String?,
    val vehicleId: String?,
    val note: String,
    val place: String,
    val latitude: String?,
    val longitude: String?,
    val fuelLiters: String?,
    val odometer: String?,
    val fuelType: String,
    val fullTank: Boolean,
    val createdAt: String,
    val updatedAt: String,
    val entryKind: EntryKind?,
    val unitPrice: String?,
    val missedPrevious: Boolean,
    val importKey: String?,
    val driverId: String?,
    val fuelId: String?,
    val fuelUnit: FuelUnit,
    val distanceUnit: DistanceUnit,
    val discountCents: Long,
    val reasonId: String?,
    val timeKnown: Boolean,
    val description: String,
    val position: Int
)

@Entity(tableName = "service_items", primaryKeys = ["slotId", "expenseId", "position"], foreignKeys = [
    ForeignKey(entity = ExpenseRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "expenseId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true),
    ForeignKey(entity = ServiceTypeRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "serviceTypeId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
], indices = [Index(value = ["slotId", "serviceTypeId"])])
data class ServiceItemRow(
    val slotId: Int,
    val expenseId: String,
    val position: Int,
    val id: String,
    val serviceTypeId: String?,
    val name: String,
    val amountCents: Long,
    val sourceId: String?
)

@Entity(tableName = "external_sources", primaryKeys = ["slotId", "expenseId"], foreignKeys = [
    ForeignKey(entity = ExpenseRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "expenseId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
], indices = [Index(value = ["slotId", "sourceKey"], unique = true)])
data class ExternalSourceRow(
    val slotId: Int,
    val expenseId: String,
    val provider: String,
    val kind: String,
    val recordId: String,
    val vehicleId: String,
    val scope: String,
    val fingerprint: String,
    val originalUniqueId: String?,
    val originalDate: String?,
    val suppliedVolume: String?,
    val suppliedTotal: String?,
    val suppliedPrice: String?,
    val volumeDerived: Boolean,
    val importedAt: String,
    val sourceModifiedAt: String?,
    val originalPayment: String?,
    val originalDriver: String?,
    val originalRecordId: String?,
    val sourceKey: String
)

@Entity(tableName = "reminders", primaryKeys = ["slotId", "id"], foreignKeys = [
    ForeignKey(entity = StorageSlotRow::class, parentColumns = ["id"], childColumns = ["slotId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true),
    ForeignKey(entity = VehicleRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "vehicleId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
], indices = [Index(value = ["slotId", "vehicleId"])])
data class ReminderRow(
    val slotId: Int,
    val id: String,
    val title: String,
    val space: Space,
    val vehicleId: String?,
    val dueDate: String?,
    val dueOdometer: String?,
    val distanceUnit: DistanceUnit,
    val repeatDays: Int?,
    val completed: Boolean,
    val createdAt: String,
    val position: Int
)

@Entity(tableName = "vehicle_mappings", primaryKeys = ["slotId", "provider", "scope", "externalVehicleId"], foreignKeys = [
    ForeignKey(entity = VehicleRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "vehicleId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
], indices = [Index(value = ["slotId", "vehicleId"])])
data class VehicleMappingRow(
    val slotId: Int,
    val provider: String,
    val externalVehicleId: String,
    val vehicleId: String,
    val scope: String,
    val position: Int
)

@Entity(tableName = "local_preferences", primaryKeys = ["slotId"], foreignKeys = [
    ForeignKey(entity = StorageSlotRow::class, parentColumns = ["id"], childColumns = ["slotId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true),
    ForeignKey(entity = VehicleRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "selectedVehicleId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true),
    ForeignKey(entity = DriverRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "defaultDriverId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
], indices = [Index(value = ["slotId", "selectedVehicleId"]), Index(value = ["slotId", "defaultDriverId"])])
data class PreferencesRow(
    val slotId: Int,
    val theme: String,
    val startScreen: String,
    val defaultSpace: Space,
    val hideAmounts: Boolean,
    val showMerchant: Boolean,
    val showPayment: Boolean,
    val showTime: Boolean,
    val newestFirst: Boolean,
    val selectedVehicleId: String?,
    val notificationsEnabled: Boolean,
    val defaultDriverId: String?,
    val showDriver: Boolean,
    val reminderLeadDays: Int,
    val reminderLeadDistance: String
)

@Entity(tableName = "local_filters", primaryKeys = ["slotId", "owner"], foreignKeys = [
    ForeignKey(entity = StorageSlotRow::class, parentColumns = ["id"], childColumns = ["slotId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
])
data class FilterRow(
    val slotId: Int,
    val owner: String,
    val space: Space?,
    val from: String,
    val until: String,
    val merchantNone: Boolean,
    val vehicleNone: Boolean
)

@Entity(tableName = "filter_categories", primaryKeys = ["slotId", "owner", "categoryId"], foreignKeys = [
    ForeignKey(entity = FilterRow::class, parentColumns = ["slotId", "owner"], childColumns = ["slotId", "owner"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true),
    ForeignKey(entity = CategoryRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "categoryId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
], indices = [Index(value = ["slotId", "categoryId"])])
data class FilterCategoryRow(
    val slotId: Int,
    val owner: String,
    val categoryId: String,
    val position: Int
)

@Entity(tableName = "filter_payments", primaryKeys = ["slotId", "owner", "paymentId"], foreignKeys = [
    ForeignKey(entity = FilterRow::class, parentColumns = ["slotId", "owner"], childColumns = ["slotId", "owner"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true),
    ForeignKey(entity = PaymentRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "paymentId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
], indices = [Index(value = ["slotId", "paymentId"])])
data class FilterPaymentRow(
    val slotId: Int,
    val owner: String,
    val paymentId: String,
    val position: Int
)

@Entity(tableName = "filter_merchants", primaryKeys = ["slotId", "owner", "merchantId"], foreignKeys = [
    ForeignKey(entity = FilterRow::class, parentColumns = ["slotId", "owner"], childColumns = ["slotId", "owner"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true),
    ForeignKey(entity = MerchantRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "merchantId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
], indices = [Index(value = ["slotId", "merchantId"])])
data class FilterMerchantRow(
    val slotId: Int,
    val owner: String,
    val merchantId: String,
    val position: Int
)

@Entity(tableName = "filter_vehicles", primaryKeys = ["slotId", "owner", "vehicleId"], foreignKeys = [
    ForeignKey(entity = FilterRow::class, parentColumns = ["slotId", "owner"], childColumns = ["slotId", "owner"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true),
    ForeignKey(entity = VehicleRow::class, parentColumns = ["slotId", "id"], childColumns = ["slotId", "vehicleId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
], indices = [Index(value = ["slotId", "vehicleId"])])
data class FilterVehicleRow(
    val slotId: Int,
    val owner: String,
    val vehicleId: String,
    val position: Int
)

@Entity(tableName = "report_presets", primaryKeys = ["slotId", "id"], foreignKeys = [
    ForeignKey(entity = StorageSlotRow::class, parentColumns = ["id"], childColumns = ["slotId"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true),
    ForeignKey(entity = FilterRow::class, parentColumns = ["slotId", "owner"], childColumns = ["slotId", "filterOwner"], onDelete = ForeignKey.NO_ACTION, onUpdate = ForeignKey.NO_ACTION, deferred = true)
], indices = [Index(value = ["slotId", "filterOwner"])])
data class PresetRow(
    val slotId: Int,
    val id: String,
    val name: String,
    val grouping: String,
    val metric: String,
    val filterOwner: String,
    val position: Int
)
