package app.keevo.data

import androidx.room.*
import app.keevo.core.*
import app.keevo.sync.*
import app.keevo.attachment.*

@Database(entities = [
    StorageSlotRow::class,
    LegacyLedgerRow::class,
    CategoryRow::class,
    PaymentRow::class,
    FuelRow::class,
    DriverRow::class,
    ServiceTypeRow::class,
    ReasonRow::class,
    VehicleRow::class,
    VehicleFuelRow::class,
    VehicleTankRow::class,
    MerchantRow::class,
    MerchantSectorRow::class,
    ExpenseRow::class,
    ServiceItemRow::class,
    ExternalSourceRow::class,
    ReminderRow::class,
    VehicleMappingRow::class,
    PreferencesRow::class,
    FilterRow::class,
    FilterCategoryRow::class,
    FilterPaymentRow::class,
    FilterMerchantRow::class,
    FilterVehicleRow::class,
    PresetRow::class,
    SyncSession::class,
    RemoteAggregate::class,
    OutboxKey::class,
    PendingChunk::class,
    ConflictChunk::class,
    AttachmentRow::class,
    AttachmentCursor::class,
    RecoveryAttachment::class,
    AttachmentRecoveryState::class
], version = 7, exportSchema = true)
abstract class KeevoDatabase : RoomDatabase() {
    abstract fun ledger(): LedgerDao
    internal abstract fun sync(): SyncDao
    internal abstract fun attachments(): AttachmentDao
    companion object {
        fun builder(context: android.content.Context, name: String = "keevo.db") =
            Room.databaseBuilder(context, KeevoDatabase::class.java, name).addMigrations(NormalizationMigration(), SyncMigration, SyncPermissionsMigration, SyncRecoveryMigration, AttachmentMigration, ArchiveRecoveryMigration).addCallback(object : Callback() {
                override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    Schema2Sql.installChecks(db)
                    db.execSQL("INSERT INTO storage_slots(id) VALUES (?)", arrayOf(ACTIVE_SLOT))
                    Schema2Sql.insertSnapshot(db, LedgerRows.from(initialLedger(), ACTIVE_SLOT))
                    Schema2Sql.checkReferences(db)
                }
            })
    }
}
