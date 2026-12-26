package app.keevo

import android.app.Application
import androidx.work.Configuration
import java.io.File

/** Supports default initialization and safe on-demand reminder initialization. */
class KeevoApplication : Application(), Configuration.Provider {
    override val workManagerConfiguration: Configuration get() = Configuration.Builder().build()

    // Accessed on the I/O dispatcher. After a process restart no previous preview can use these files.
    internal val archiveStaging: File by lazy {
        val directory = File(filesDir, "archive-staging")
        check(directory.deleteRecursively() && directory.mkdirs()) {
            "Não foi possível preparar o espaço temporário do backup completo."
        }
        directory
    }
}
