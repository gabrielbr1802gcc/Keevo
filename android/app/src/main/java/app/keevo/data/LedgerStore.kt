package app.keevo.data

import android.content.Context
import androidx.room.*
import app.keevo.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

@Entity(tableName = "ledger")
data class LedgerRow(@PrimaryKey val id: Int = 1, val json: String)
@Dao interface LedgerDao {
    @Query("SELECT * FROM ledger WHERE id = 1") suspend fun read(): LedgerRow?
    @Upsert suspend fun write(row: LedgerRow)
}
@Database(entities = [LedgerRow::class], version = 1, exportSchema = true)
abstract class KeevoDatabase : RoomDatabase() { abstract fun ledger(): LedgerDao }

class LedgerStore(private val context: Context, private val db: KeevoDatabase) : java.io.Closeable {
    override fun close() = db.close()
    private val mutex = Mutex()
    suspend fun load(): Ledger = withContext(Dispatchers.IO) { mutex.withLock {
        db.withTransaction {
            db.ledger().read()?.let { Backups.decode(it.json) } ?: initialLedger().also { db.ledger().write(LedgerRow(json = Backups.encode(it))) }
        }
    } }
    suspend fun update(transform: (Ledger) -> Ledger): Ledger = withContext(Dispatchers.IO) { mutex.withLock {
        db.withTransaction {
            val old = db.ledger().read()?.let { Backups.decode(it.json) } ?: initialLedger()
            transform(old).also { db.ledger().write(LedgerRow(json = Backups.encode(it))) }
        }
    } }
    suspend fun restore(replacement: Ledger): Ledger = withContext(Dispatchers.IO) { mutex.withLock {
        val encoded = Backups.encode(replacement)
        db.withTransaction {
            db.ledger().read()?.let { previous ->
                val target = File(context.noBackupFilesDir, "before-restore.json")
                val temp = File(context.noBackupFilesDir, "before-restore.tmp")
                temp.outputStream().use { stream -> stream.write(previous.json.toByteArray()); stream.fd.sync() }
                check(temp.renameTo(target)) { "Não foi possível preservar a cópia de segurança. Restauração cancelada." }
            }
            db.ledger().write(LedgerRow(json = encoded))
        }
        replacement
    } }
    suspend fun recovery(): Ledger = withContext(Dispatchers.IO) {
        val file = File(context.noBackupFilesDir, "before-restore.json")
        require(file.exists()) { "Não há cópia anterior a uma restauração." }
        Backups.decode(file.readText())
    }
    companion object {
        fun create(context: Context): LedgerStore = LedgerStore(context, Room.databaseBuilder(context, KeevoDatabase::class.java, "keevo.db").build())
    }
}
