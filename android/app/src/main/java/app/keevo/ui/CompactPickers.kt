package app.keevo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.keevo.core.*

fun compactDriverName(drivers: List<Driver>, id: String): String {
    val driver = drivers.find { it.id == id } ?: return "Motorista"
    val first = driver.name.trim().substringBefore(' ')
    return if (drivers.count { it.name.trim().substringBefore(' ').equals(first, true) } > 1) driver.name else first
}
fun compactPayment(payment: PaymentMethod?): String = when (payment?.type) {
    PaymentType.CARD -> payment.lastFour.takeIf { it.isNotBlank() }?.let { "•• $it" } ?: payment.name
    PaymentType.PIX -> "Pix"
    PaymentType.CASH -> "Dinheiro"
    else -> payment?.name ?: "Pagamento"
}
fun paymentIcon(payment: PaymentMethod?): ImageVector = when (payment?.type) {
    PaymentType.CARD -> Icons.Rounded.CreditCard
    PaymentType.PIX -> Icons.Rounded.Diamond
    PaymentType.CASH -> Icons.Rounded.Payments
    else -> Icons.Rounded.AccountBalanceWallet
}
@Composable fun CompactPicker(label: String, display: String, icon: ImageVector, options: List<Pair<String, String>>, onSelect: (String) -> Unit, modifier: Modifier = Modifier, onManage: (() -> Unit)? = null) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        TextButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = "$label: $display" }, contentPadding = PaddingValues(horizontal = 4.dp)) {
            Icon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(display, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Rounded.ExpandMore, null, Modifier.size(16.dp))
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { (id, title) -> DropdownMenuItem(text = { Text(title) }, onClick = { open = false; onSelect(id) }) }
            if (onManage != null) DropdownMenuItem(text = { Text("Gerenciar motoristas") }, onClick = { open = false; onManage() })
        }
    }
}

@Composable fun PaymentPicker(ledger: Ledger, selectedId: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val selected = ledger.payments.find { it.id == selectedId }
    val missing = EntryPayments.isMissing(selected)
    Row(modifier, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        CompactPicker("Pagamento", if (missing) "Não informado" else compactPayment(selected), paymentIcon(selected), ledger.payments.filter { !it.archived && !EntryPayments.isMissing(it) }.map { it.id to it.label }, onSelect, Modifier.weight(1f))
        if (!missing) IconButton(onClick = { onSelect(EntryPayments.missingId) }, modifier = Modifier.size(40.dp)) { Icon(Icons.Rounded.Close, "Limpar pagamento", Modifier.size(18.dp)) }
    }
}

@Composable fun ValuePaymentRow(ledger: Ledger, amount: String, onAmount: (String) -> Unit, paymentId: String, onPayment: (String) -> Unit, computedTotal: String?, amountModifier: Modifier = Modifier) {
    val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        @Composable fun Value(modifier: Modifier) {
            if (computedTotal != null) Text("Total: $computedTotal", modifier, style = MaterialTheme.typography.titleMedium)
            else OutlinedTextField(amount, onAmount, label = { Text("Valor (R$)") }, singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal), modifier = modifier.then(amountModifier))
        }
        if (maxWidth < 320.dp || scale > 1.3f) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Value(Modifier.fillMaxWidth())
            PaymentPicker(ledger, paymentId, onPayment, Modifier.fillMaxWidth())
        } else Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Value(Modifier.weight(.62f))
            PaymentPicker(ledger, paymentId, onPayment, Modifier.weight(.38f))
        }
    }
}
