package app.keevo.core

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class LegacyDefaultsTest {
    @Test fun `omitted legacy fuel catalog is deterministic and explicit metadata is unchanged`() {
        val ledger = initialLedger()
        val original = Json.parseToJsonElement(Backups.encode(ledger)).jsonObject
        val stamp = "2024-01-01T12:00:00Z"
        for (version in listOf(1, 2)) {
            val data = JsonObject(original.getValue("data").jsonObject.toMutableMap().apply { remove("fuels") })
            val envelope = JsonObject(original.toMutableMap().apply { put("schemaVersion", JsonPrimitive(version)); put("exportedAt", JsonPrimitive(stamp)); put("data", data) }).toString()
            val a = Backups.decode(envelope); val b = Backups.decode(envelope)
            assertEquals(a, b)
            assertTrue(a.fuels.all { it.updatedAt == stamp })
            assertEquals(ledger.fuels.map { it.id }, a.fuels.map { it.id })
        }
        assertEquals(ledger.fuels, Backups.decode(Backups.encode(ledger)).fuels)
    }
}
