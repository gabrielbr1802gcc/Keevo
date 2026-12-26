package app.keevo.core.sync

import app.keevo.core.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

const val SYNC_PROTOCOL_VERSION = 1
const val SYNC_MAX_BYTES = 8 * 1024 * 1024
const val SYNC_MAX_MUTATIONS = 20_000
const val SYNC_MAX_AGGREGATE_BYTES = 256 * 1024
val syncJson = Json { encodeDefaults = true }

@Serializable enum class AggregateKind { CATEGORY, PAYMENT, VEHICLE, MERCHANT, EXPENSE, REMINDER, DRIVER, FUEL, SERVICE_TYPE, REASON, VEHICLE_MAPPING }
@Serializable data class AggregateKey(val kind: AggregateKind, val id: String)
@Serializable data class AggregateValue(val position: Int, val body: JsonObject)
/** A null value is a deletion. A null base revision means the key has never existed. */
@Serializable data class Mutation(val key: AggregateKey, val baseRevision: Long?, val value: AggregateValue?)
@Serializable data class VersionedAggregate(val key: AggregateKey, val revision: Long, val value: AggregateValue?)
@Serializable data class ChangeBatch(val cursor: Long, val aggregates: List<VersionedAggregate>, val deviceId: String, val operationId: String)
@Serializable data class PushRequest(val operationId: String, val mutations: List<Mutation>, val requireEmpty: Boolean = false)
@Serializable data class PushResult(val cursor: Long)
@Serializable data class PullResult(val cursor: Long, val batches: List<ChangeBatch>, val hasMore: Boolean)
@Serializable data class PairRequest(val invitation: String, val deviceName: String)
@Serializable data class PairResult(val datasetId: String, val deviceId: String, val token: String)
@Serializable data class ConflictResult(val conflicts: List<AggregateKey>)
@Serializable data class SyncError(val code: String)

/** Converts existing domain entities, never the backup envelope or local settings. */
object SharedLedger {
    fun project(ledger: Ledger): Map<AggregateKey, AggregateValue> = buildMap {
        fun putRows(kind: AggregateKind, rows: List<Pair<String, JsonObject>>) {
            rows.forEachIndexed { position, (id, value) -> put(AggregateKey(kind, id), AggregateValue(position, value)) }
        }
        putRows(AggregateKind.CATEGORY, rows(ledger.categories, Category::id))
        putRows(AggregateKind.PAYMENT, rows(ledger.payments, PaymentMethod::id))
        putRows(AggregateKind.VEHICLE, rows(ledger.vehicles, Vehicle::id))
        putRows(AggregateKind.MERCHANT, rows(ledger.merchants, Merchant::id))
        putRows(AggregateKind.EXPENSE, rows(ledger.expenses, Expense::id))
        putRows(AggregateKind.REMINDER, rows(ledger.reminders, Reminder::id))
        putRows(AggregateKind.DRIVER, rows(ledger.drivers, Driver::id))
        putRows(AggregateKind.FUEL, rows(ledger.fuels, Fuel::id))
        putRows(AggregateKind.SERVICE_TYPE, rows(ledger.serviceTypes, ServiceType::id))
        putRows(AggregateKind.REASON, rows(ledger.reasons, Reason::id))
        putRows(AggregateKind.VEHICLE_MAPPING, rows(ledger.vehicleMappings, ::mappingKey))
    }
    private inline fun <reified T> rows(values: List<T>, id: (T) -> String) =
        values.map { id(it) to syncJson.encodeToJsonElement(it).jsonObject }
    private fun mappingKey(value: VehicleMapping) = syncJson.encodeToString(listOf(value.provider, value.scope, value.externalVehicleId))

    fun assemble(rows: Map<AggregateKey, AggregateValue>, local: Ledger? = null): Ledger {
        val grouped = rows.entries.groupBy { it.key.kind }
        val shared = Ledger(
            categories = decode(grouped[AggregateKind.CATEGORY], Category::id),
            payments = decode(grouped[AggregateKind.PAYMENT], PaymentMethod::id),
            vehicles = decode(grouped[AggregateKind.VEHICLE], Vehicle::id),
            merchants = decode(grouped[AggregateKind.MERCHANT], Merchant::id),
            expenses = decode(grouped[AggregateKind.EXPENSE], Expense::id),
            reminders = decode(grouped[AggregateKind.REMINDER], Reminder::id),
            drivers = decode(grouped[AggregateKind.DRIVER], Driver::id),
            fuels = decode(grouped[AggregateKind.FUEL], Fuel::id),
            serviceTypes = decode(grouped[AggregateKind.SERVICE_TYPE], ServiceType::id),
            reasons = decode(grouped[AggregateKind.REASON], Reason::id),
            vehicleMappings = decode(grouped[AggregateKind.VEHICLE_MAPPING], ::mappingKey)
        )
        if (local == null) return shared.also(Backups::validate)
        val knownVehicleIds = shared.vehicles.map { it.id }.toSet()
        val driverIds = shared.drivers.map { it.id }.toSet()
        val knownCategoryIds = shared.categories.map { it.id }.toSet()
        val knownPaymentIds = shared.payments.map { it.id }.toSet()
        val knownMerchantIds = shared.merchants.map { it.id }.toSet()
        fun Filters.validReferences() = copy(
            categoryIds = this.categoryIds.intersect(knownCategoryIds), paymentIds = this.paymentIds.intersect(knownPaymentIds),
            merchantIds = this.merchantIds.intersect(knownMerchantIds + "none"), vehicleIds = this.vehicleIds.intersect(knownVehicleIds + "none")
        )
        return shared.copy(
            preferences = local.preferences.copy(
                selectedVehicleId = local.preferences.selectedVehicleId?.takeIf(knownVehicleIds::contains),
                defaultDriverId = local.preferences.defaultDriverId?.takeIf(driverIds::contains)
            ),
            filters = local.filters.validReferences(),
            presets = local.presets.map { it.copy(filters = it.filters.validReferences()) }
        ).also(Backups::validate)
    }

    private inline fun <reified T> decode(entries: List<Map.Entry<AggregateKey, AggregateValue>>?, id: (T) -> String): List<T> =
        entries.orEmpty().sortedWith(compareBy({ it.value.position }, { it.key.id })).map { (key, value) ->
            require(value.position in 0..100_000)
            // A fully populated canonical payload avoids generated IDs/timestamps and omitted defaults.
            val entity = syncJson.decodeFromJsonElement<T>(value.body)
            require(id(entity) == key.id && syncJson.encodeToJsonElement(entity) == value.body)
            entity
        }
}
