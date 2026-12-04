package app.keevo.core

import kotlinx.serialization.Serializable
import java.math.BigDecimal

@Serializable enum class VehicleType { UNSPECIFIED, CAR, MOTORCYCLE, TRUCK, UTILITY, OTHER }
@Serializable enum class Propulsion { UNSPECIFIED, COMBUSTION, FLEX, HYBRID, ELECTRIC }
@Serializable enum class DistanceUnit(val symbol: String) { KM("km"), MI("mi") }
@Serializable enum class FuelUnit(val symbol: String) { LITER("L"), KG("kg"), CUBIC_METER("m³"), KWH("kWh") }
@Serializable enum class FuelCategory { LIQUID, GAS, ELECTRIC, OTHER }
@Serializable data class Driver(val id: String = newId(), val name: String, val archived: Boolean = false, val note: String = "", val updatedAt: String = now())
@Serializable data class Fuel(val id: String = newId(), val name: String, val category: FuelCategory = FuelCategory.LIQUID, val unit: FuelUnit = FuelUnit.LITER, val archived: Boolean = false, val updatedAt: String = now())
@Serializable enum class MerchantKind { GENERAL, STATION, WORKSHOP }
@Serializable data class ServiceType(val id: String = newId(), val name: String, val archived: Boolean = false)
@Serializable data class Reason(val id: String = newId(), val name: String, val archived: Boolean = false)
@Serializable data class ServiceItem(val id: String = newId(), val serviceTypeId: String? = null, val name: String, val amountCents: Long, val sourceId: String? = null)
@Serializable data class ExternalSource(val provider: String = "drivvo", val kind: String, val recordId: String, val vehicleId: String, val scope: String = "local", val fingerprint: String, val originalUniqueId: String? = null, val originalDate: String? = null, val suppliedVolume: String? = null, val suppliedTotal: String? = null, val suppliedPrice: String? = null, val volumeDerived: Boolean = false, val importedAt: String = now(), val sourceModifiedAt: String? = null, val originalPayment: String? = null, val originalDriver: String? = null, val originalRecordId: String? = null) {
    val key: String get() = "$provider:$scope:$kind:$vehicleId:$recordId"
}
@Serializable data class VehicleMapping(val provider: String = "drivvo", val externalVehicleId: String, val vehicleId: String, val scope: String = "local")
fun defaultFuels(): List<Fuel> = listOf(
    Fuel(id = "gasoline", name = "Gasolina"), Fuel(id = "gasoline-additive", name = "Gasolina aditivada"), Fuel(id = "gasoline-premium", name = "Gasolina premium"),
    Fuel(id = "ethanol", name = "Etanol"), Fuel(id = "diesel", name = "Diesel"), Fuel(id = "diesel-s10", name = "Diesel S10"),
    Fuel(id = "cng", name = "GNV", category = FuelCategory.GAS, unit = FuelUnit.CUBIC_METER), Fuel(id = "lpg", name = "GLP", category = FuelCategory.GAS, unit = FuelUnit.KG),
    Fuel(id = "electricity", name = "Eletricidade", category = FuelCategory.ELECTRIC, unit = FuelUnit.KWH)
)
fun defaultServices(): List<ServiceType> = listOf("Óleo", "Filtro de óleo", "Filtro de ar", "Filtro de combustível", "Freios", "Bateria", "Correias", "Pneus", "Suspensão", "Ar-condicionado", "Inspeção").mapIndexed { i, s -> ServiceType(id = "service-$i", name = s) }
fun fuelAlias(name: String): String = when (normalized(name)) {
    "gasoline", "gasolina", "petrol" -> "gasoline"
    "ethanol", "etanol", "alcool" -> "ethanol"
    "diesel" -> "diesel"; "diesels10" -> "diesel-s10"
    "gasolinepremium", "gaspremium", "gasolinapremium" -> "gasoline-premium"
    "gasolineadditive", "gasgrade", "gasolinaaditivada" -> "gasoline-additive"
    "cng", "gnv" -> "cng"; "lpg", "glp" -> "lpg"; "electric", "electricity", "eletricidade" -> "electricity"
    else -> normalized(name)
}
object Automotive {
    fun selectVehicle(ledger: Ledger, id: String): Ledger {
        require(ledger.vehicles.any { it.id == id && !it.archived }) { "Selecione um veículo ativo." }
        return ledger.copy(preferences = ledger.preferences.copy(selectedVehicleId = id), filters = if (ledger.filters.space == Space.CAR) ledger.filters.copy(vehicleIds = setOf(id)) else ledger.filters)
    }
    fun effectiveFilters(ledger: Ledger, filters: Filters = ledger.filters): Filters {
        if (filters.space != Space.CAR || filters.vehicleIds.isNotEmpty()) return filters
        val id = ledger.preferences.selectedVehicleId?.takeIf { selected -> ledger.vehicles.any { it.id == selected && !it.archived } }
            ?: ledger.vehicles.firstOrNull { !it.archived }?.id
        return filters.copy(vehicleIds = setOf(id ?: "no-active-vehicle"))
    }
    fun archiveVehicle(ledger: Ledger, id: String, archived: Boolean): Ledger {
        val vehicles = ledger.vehicles.map { if (it.id == id) it.copy(archived = archived, updatedAt = now()) else it }
        val next = if (ledger.preferences.selectedVehicleId == id && archived) vehicles.firstOrNull { !it.archived }?.id else ledger.preferences.selectedVehicleId
        return ledger.copy(vehicles = vehicles, preferences = ledger.preferences.copy(selectedVehicleId = next), filters = ledger.filters.copy(vehicleIds = if (ledger.filters.vehicleIds == setOf(id) && archived) next?.let { setOf(it) } ?: emptySet() else ledger.filters.vehicleIds))
    }
    fun validateItems(items: List<ServiceItem>, total: Long) {
        if (items.isEmpty()) return
        require(items.map { it.id }.toSet().size == items.size) { "Procedimentos duplicados." }
        require(items.all { it.name.isNotBlank() && it.name.length <= 120 && it.amountCents in 0..MAX_CENTS }) { "Procedimento inválido." }
        require(items.fold(0L) { a, item -> Math.addExact(a, item.amountCents) } == total) { "A soma dos procedimentos deve ser igual ao total." }
    }
    fun findMerchant(ledger: Ledger, name: String, address: String = "", latitude: Double? = null, longitude: Double? = null, sourceId: String? = null): Merchant? = ledger.merchants.firstOrNull { m ->
        if (sourceId != null) m.sourceId == sourceId && m.origin == "drivvo"
        else normalized(m.name) == normalized(name) && normalized(m.address) == normalized(address) && m.latitude == latitude && m.longitude == longitude
    }
}
