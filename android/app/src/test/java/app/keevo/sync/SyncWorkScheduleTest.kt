package app.keevo.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import app.keevo.core.sync.PairResult
import app.keevo.data.KeevoDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SyncWorkScheduleTest {
    @Test fun `scheduler coalesces queued work and keeps one successor while running`() {
        assertEquals(ExistingWorkPolicy.REPLACE, nextSyncWork(listOf(WorkInfo.State.SUCCEEDED)))
        assertEquals(ExistingWorkPolicy.APPEND_OR_REPLACE, nextSyncWork(listOf(WorkInfo.State.RUNNING)))
        assertNull(nextSyncWork(listOf(WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED)))
        assertNull(nextSyncWork(listOf(WorkInfo.State.ENQUEUED)))
    }

    @Test fun `foreground and edits schedule only for paired devices and batch in one request`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())
        val work = WorkManager.getInstance(context)
        suspend fun requests() = work.getWorkInfosByTagFlow(SyncWorker::class.java.name).first()
        val database = KeevoDatabase.builder(context).build()
        try {
            val journal = SyncJournal(database)
            try {
                SyncWorkSchedule.request(context, periodic = true)
                assertTrue(requests().isEmpty())
                journal.start(PairResult("synthetic-dataset", "synthetic-device", "test-only"), publish = false)
                repeat(3) { SyncWorkSchedule.request(context, periodic = true) }
                repeat(5) { SyncWorkSchedule.request(context) }
                val jobs = requests().filterNot { it.state.isFinished }
                assertEquals(2, jobs.size)
                assertEquals(1, jobs.count { it.periodicityInfo?.repeatIntervalMillis == 15 * 60_000L })
                assertEquals(1, jobs.count { it.periodicityInfo == null })
            } finally {
                journal.detach()
                SyncWorkSchedule.cancel(context)
            }
        } finally {
            database.close()
            context.deleteDatabase("keevo.db")
        }
    }
}
