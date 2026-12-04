package app.keevo.reminders

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.TestListenableWorkerBuilder
import app.keevo.core.*
import app.keevo.data.LedgerStore
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ReminderWorkerTest {
    private lateinit var context: Context
    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("keevo.db")
        context.getSharedPreferences("reminder-delivery", Context.MODE_PRIVATE).edit().clear().commit()
    }
    @After fun cleanup() { context.deleteDatabase("keevo.db") }
    private suspend fun seed(enabled: Boolean) {
        val store = LedgerStore.create(context)
        try { store.update { it.copy(preferences = it.preferences.copy(notificationsEnabled = enabled), reminders = listOf(Reminder(id = "example", title = "Detalhe privado de teste", space = Space.HOME, dueDate = "2020-01-01"))) } } finally { store.close() }
    }
    @Test fun `disabled notifications never post`() = runBlocking {
        seed(false)
        TestListenableWorkerBuilder<ReminderWorker>(context).build().doWork()
        val manager = shadowOf(context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
        assertEquals(0, manager.allNotifications.size)
    }
    @Test fun `due reminder posts once with private generic text`() = runBlocking {
        seed(true)
        TestListenableWorkerBuilder<ReminderWorker>(context).build().doWork()
        val manager = shadowOf(context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
        assertEquals(1, manager.allNotifications.size)
        assertEquals("Lembrete do Keevo", manager.allNotifications.single().extras.getString("android.title"))
        assertFalse(manager.allNotifications.single().extras.getString("android.text")!!.contains("Detalhe privado"))
        assertTrue(context.getSharedPreferences("reminder-delivery", Context.MODE_PRIVATE).getBoolean("example:2020-01-01:null", false))
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancelAll()
        TestListenableWorkerBuilder<ReminderWorker>(context).build().doWork()
        assertEquals(0, manager.allNotifications.size)
    }
}
