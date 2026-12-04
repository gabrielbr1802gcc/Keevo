package app.keevo

import android.app.Application
import androidx.work.Configuration

/** Supports default initialization and safe on-demand reminder initialization. */
class KeevoApplication : Application(), Configuration.Provider {
    override val workManagerConfiguration: Configuration get() = Configuration.Builder().build()
}
