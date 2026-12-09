package app.keevo.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume

sealed interface PositionResult {
    data class Captured(val latitude: Double, val longitude: Double) : PositionResult
    data object Denied : PositionResult
    data object Unavailable : PositionResult
}
/** Test/platform boundary. Android permission dialogs and sensors remain device validation. */
fun interface PositionAccess { suspend fun capture(): PositionResult }
val LocalPositionAccess = staticCompositionLocalOf<PositionAccess?> { null }
data class PositionCapture(val request: () -> Unit, val busy: Boolean, val error: String?)

@Suppress("DEPRECATION", "MissingPermission")
private suspend fun locate(context: Context): PositionResult.Captured = withTimeout(20_000) {
    suspendCancellableCoroutine { continuation ->
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val precise = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val provider = (if (precise) listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER) else listOf(LocationManager.NETWORK_PROVIDER)).firstOrNull { manager.isProviderEnabled(it) }
        if (provider == null) { continuation.resumeWith(Result.failure(IllegalStateException("Localização indisponível."))); return@suspendCancellableCoroutine }
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) { manager.removeUpdates(this); if (continuation.isActive) continuation.resume(PositionResult.Captured(location.latitude, location.longitude)) }
            override fun onProviderDisabled(provider: String) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }
        continuation.invokeOnCancellation { manager.removeUpdates(listener) }
        try { manager.requestSingleUpdate(provider, listener, Looper.getMainLooper()) } catch (e: Exception) { if (continuation.isActive) continuation.resumeWith(Result.failure(e)) }
    }
}
@Composable fun rememberPositionCapture(onCaptured: (Double, Double) -> Unit): PositionCapture {
    val context = LocalContext.current
    val override = LocalPositionAccess.current
    val scope = rememberCoroutineScope()
    val captured by rememberUpdatedState(onCaptured)
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun apply(result: PositionResult) {
        when (result) {
            is PositionResult.Captured -> { captured(result.latitude, result.longitude); error = null }
            PositionResult.Denied -> error = "Localização não autorizada. Você pode salvar sem ela."
            PositionResult.Unavailable -> error = "Localização indisponível. Você pode salvar sem ela."
        }
    }
    fun capture() {
        if (!busy) scope.launch {
            busy = true
            try { apply(override?.capture() ?: locate(context)) }
            catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e; apply(PositionResult.Unavailable) }
            finally { busy = false }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result -> if (result.values.any { it }) capture() else apply(PositionResult.Denied) }
    return PositionCapture({
        if (!busy) {
            if (override != null || context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED || context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) capture()
            else permission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
        }
    }, busy, error)
}
@Composable fun PositionButton(capture: PositionCapture, hasPosition: Boolean, onClear: (() -> Unit)? = null) {
    var menu by remember { mutableStateOf(false) }
    Box {
        IconButton(enabled = !capture.busy, onClick = { if (hasPosition && onClear != null) menu = true else capture.request() }) {
            Icon(if (hasPosition) Icons.Rounded.LocationOn else Icons.Rounded.MyLocation, if (capture.busy) "Obtendo localização" else if (hasPosition && onClear != null) "Gerenciar localização" else "Usar localização atual", tint = if (hasPosition) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(text = { Text("Usar localização atual") }, onClick = { menu = false; capture.request() })
            DropdownMenuItem(text = { Text("Remover localização") }, onClick = { menu = false; onClear?.invoke() })
        }
    }
}
