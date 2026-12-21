package app.keevo.ui

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** ARGB stays opaque and compatible with existing PaymentMethod.color. */
@Composable fun PaymentColorPicker(initial: Long, onCancel: () -> Unit, onConfirm: (Long) -> Unit) {
    val hsv = remember(initial) { FloatArray(3).also { AndroidColor.colorToHSV(initial.toInt(), it) } }
    var hue by rememberSaveable { mutableFloatStateOf(hsv[0]) }
    var saturation by rememberSaveable { mutableFloatStateOf(hsv[1]) }
    var brightness by rememberSaveable { mutableFloatStateOf(hsv[2]) }
    var selected by rememberSaveable { mutableLongStateOf(initial) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var hex by rememberSaveable { mutableStateOf(initial.toString(16).takeLast(6).uppercase()) }
    fun change(h: Float = hue, s: Float = saturation, v: Float = brightness) {
        hue = h; saturation = s; brightness = v
        selected = AndroidColor.HSVToColor(floatArrayOf(h, s, v)).toLong() and 0xFFFFFFFFL
        hex = selected.toString(16).takeLast(6).uppercase()
    }
    fun choose(value: Long) {
        val values = FloatArray(3); AndroidColor.colorToHSV(value.toInt(), values)
        hue = values[0]; saturation = values[1]; brightness = values[2]
        selected = value; hex = value.toString(16).takeLast(6).uppercase()
    }
    AlertDialog(onDismissRequest = onCancel, title = { Text("Cor do pagamento") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val outline = MaterialTheme.colorScheme.outline
            val point: (androidx.compose.ui.geometry.Offset, androidx.compose.ui.geometry.Size) -> Unit = { p, size ->
                change(s = (p.x / size.width).coerceIn(0f, 1f), v = 1f - (p.y / size.height).coerceIn(0f, 1f))
            }
            Canvas(Modifier.fillMaxWidth().height(130.dp).semantics { contentDescription = "Paleta de saturação e luminosidade" }
                .pointerInput(hue) { detectTapGestures { point(it, androidx.compose.ui.geometry.Size(size.width.toFloat(), size.height.toFloat())) } }
                .pointerInput(hue) { detectDragGestures { change, _ -> point(change.position, androidx.compose.ui.geometry.Size(size.width.toFloat(), size.height.toFloat())); change.consume() } }) {
                drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hue, 1f, 1f))))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                val center = androidx.compose.ui.geometry.Offset(saturation * size.width, (1f - brightness) * size.height)
                drawCircle(Color.Black, 8.dp.toPx(), center); drawCircle(Color.White, 6.dp.toPx(), center, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                drawRect(outline, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            }
            Text("Tonalidade", style = MaterialTheme.typography.labelMedium)
            Slider(hue, { change(h = it) }, valueRange = 0f..359.9f, modifier = Modifier.semantics { contentDescription = "Tonalidade" })
            // Sliders also expose the two-dimensional palette to accessibility services.
            Text("Saturação", style = MaterialTheme.typography.labelMedium)
            Slider(saturation, { change(s = it) }, modifier = Modifier.semantics { contentDescription = "Saturação" })
            Text("Luminosidade", style = MaterialTheme.typography.labelMedium)
            Slider(brightness, { change(v = it) }, modifier = Modifier.semantics { contentDescription = "Luminosidade" })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf(0xFFB8B2FFL, 0xFF6ED7B5L, 0xFF87CEEBL, 0xFFFFBD80L, 0xFFFF8FA3L).forEachIndexed { index, value ->
                    Box(Modifier.size(44.dp).background(Color(value), CircleShape).border(1.dp, outline, CircleShape).clickable { choose(value) }.semantics { contentDescription = "Cor sugerida ${index + 1}" })
                }
            }
            Surface(color = Color(selected), contentColor = if (brightness > .7f && saturation < .5f) Color.Black else Color.White, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) {
                Box(Modifier.height(40.dp).semantics { contentDescription = "Prévia da cor escolhida" })
            }
            TextButton(onClick = { advanced = !advanced }) { Text("Hexadecimal (avançado)") }
            if (advanced) TextEntry(hex, { input -> hex = input.removePrefix("#").take(6).uppercase(); if (hex.matches(Regex("[0-9A-F]{6}"))) choose(0xFF000000 or hex.toLong(16)) }, "Cor hexadecimal")
        }
    }, confirmButton = { TextButton(enabled = !advanced || hex.matches(Regex("[0-9A-F]{6}")), onClick = { onConfirm(selected) }) { Text("Confirmar cor") } }, dismissButton = { TextButton(onClick = onCancel) { Text("Cancelar") } })
}
