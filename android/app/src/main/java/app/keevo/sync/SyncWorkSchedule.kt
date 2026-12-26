package app.keevo.sync

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

internal object SyncWorkSchedule {
    private const val PERIODIC = "keevo-private-sync-periodic"
    private const val IMMEDIATE = "keevo-private-sync-immediate"
    private val scheduling = Mutex()

    suspend fun request(context: Context, periodic: Boolean = false, delay: Long = 4) = scheduling.withLock {
        val session = PrivateSync.status(context) ?: return@withLock
        if (session.blocked !in setOf(null, "permissions") && !(delay == 0L && session.blocked == "conflict")) return@withLock
        val work = WorkManager.getInstance(context)
        if (periodic) {
            // CONNECTED can require internet validation even on an otherwise usable LAN.
            val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setInitialDelay(15, TimeUnit.MINUTES).build()
            work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request).await()
        }
        val states = work.getWorkInfosForUniqueWorkFlow(IMMEDIATE).first().map { it.state }
        val policy = nextSyncWork(states) ?: return@withLock
        val request = OneTimeWorkRequestBuilder<SyncWorker>().setInitialDelay(delay, TimeUnit.SECONDS).build()
        work.enqueueUniqueWork(IMMEDIATE, policy, request).await()
    }

    suspend fun cancel(context: Context) = scheduling.withLock {
        val work = WorkManager.getInstance(context)
        work.cancelUniqueWork(PERIODIC).await()
        work.cancelUniqueWork(IMMEDIATE).await()
    }
}

internal fun nextSyncWork(states: List<WorkInfo.State>): ExistingWorkPolicy? = when {
    WorkInfo.State.ENQUEUED in states || WorkInfo.State.BLOCKED in states -> null
    WorkInfo.State.RUNNING in states -> ExistingWorkPolicy.APPEND_OR_REPLACE
    else -> ExistingWorkPolicy.REPLACE
}
