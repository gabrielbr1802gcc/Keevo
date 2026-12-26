package app.keevo.core.sync

import kotlinx.serialization.Serializable

enum class DevicePermission(val code: Char, val bit: Int) {
    READ('r', 1), CREATE('c', 2), UPDATE('u', 4), DELETE('d', 8)
}

@JvmInline
value class SyncPermissions(val mask: Int) {
    init { require(mask in 0..15) { "Invalid device permissions" } }

    operator fun contains(permission: DevicePermission): Boolean = mask and permission.bit != 0
    fun codes(): String = DevicePermission.entries.filter { it in this }.joinToString("") { it.code.toString() }.ifEmpty { "-" }

    companion object {
        val ALL = SyncPermissions(15)
        val NONE = SyncPermissions(0)

        fun parse(value: String): SyncPermissions {
            if (value == "-") return NONE
            require(value.isNotEmpty() && value.toSet().size == value.length &&
                value.all { code -> DevicePermission.entries.any { it.code == code } }) { "Use any of rcud, or - for no permissions" }
            return SyncPermissions(DevicePermission.entries.filter { it.code in value }.sumOf { it.bit })
        }
    }
}

@Serializable data class PermissionsResult(val permissions: String)
const val SYNC_PERMISSIONS_HEADER = "Keevo-Permissions"

// The backend verifies the base revision against SQLite before accepting a mutation.
fun Mutation.requiredPermission(): DevicePermission = when {
    value == null -> DevicePermission.DELETE
    baseRevision == null -> DevicePermission.CREATE
    else -> DevicePermission.UPDATE
}
