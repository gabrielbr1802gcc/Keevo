package app.keevo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.getValue
import app.keevo.ui.*
import app.keevo.sync.PrivateSync
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        lifecycleScope.launch { PrivateSync.requestAutomatic(applicationContext, periodic = true) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: KeevoViewModel = viewModel()
            val ledger by vm.ledger.collectAsStateWithLifecycle()
            KeevoTheme(ledger?.preferences?.theme ?: "dark") { KeevoApp(vm, ledger, intent?.getBooleanExtra("showReminders", false) == true) }
        }
    }
}
