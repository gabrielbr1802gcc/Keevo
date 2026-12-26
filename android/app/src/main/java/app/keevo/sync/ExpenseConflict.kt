package app.keevo.sync

import app.keevo.core.sync.*

internal enum class ConflictChoice { LOCAL, SERVER }

internal data class ExpenseConflict(
    val key: AggregateKey,
    val revision: Long,
    val local: AggregateValue?,
    val server: AggregateValue?,
    val localAllowed: Boolean
)

internal data class ConflictPreview(
    val datasetId: String,
    val deviceId: String,
    val cursor: Long,
    val expenses: List<ExpenseConflict>
)

internal fun VersionedAggregate.compareExpense(local: AggregateValue?, permissions: SyncPermissions): ExpenseConflict {
    val needed = when {
        local == null -> DevicePermission.DELETE
        value == null -> DevicePermission.CREATE
        else -> DevicePermission.UPDATE
    }
    return ExpenseConflict(key, revision, local, value, needed in permissions)
}
