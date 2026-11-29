package br.app.lasttro

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun OverviewScreen(data: JSONObject, valuesVisible: Boolean, onToggleValues: () -> Unit,
                   onOpenAccounts: () -> Unit, onOpenMovements: () -> Unit) {
    val summary = data.optJSONObject("resumo") ?: JSONObject()
    var month by remember { mutableStateOf(currentMonth()) }
    val transactions = data.array("transacoes").filter { it.optString("data").startsWith(month) }
    val income = transactions.filter { it.optString("tipo") == "entrada" }.sumOf { it.optDouble("val") }
    val expenses = transactions.filter { it.optString("tipo") == "saida" }.sumOf { -it.optDouble("val") }
    val result = income - expenses
    val show: (Double) -> String = { if (valuesVisible) money(it) else "R$ ••••" }

    PageTitle("Visão geral") {
        IconButton(onClick = onToggleValues) {
            Icon(if (valuesVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff, contentDescription = if (valuesVisible) "Ocultar valores" else "Mostrar valores")
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton(onClick = { month = shiftMonth(month, -1) }) { Icon(Icons.Default.ChevronLeft, contentDescription = "Mês anterior") }
        Text(month, style = MaterialTheme.typography.titleMedium)
        IconButton(onClick = { month = shiftMonth(month, 1) }) { Icon(Icons.Default.ChevronRight, contentDescription = "Próximo mês") }
    }
    InfoPanel {
        Text("Saldo disponível", color = Muted)
        Spacer(Modifier.height(6.dp))
        Text(show(summary.optDouble("saldo")), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("Resultado do mês  ${show(result)}", color = if (result >= 0) Positive else Negative)
    }
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) { Metric("Entradas", show(income), Positive) }
        Column(Modifier.weight(1f)) { Metric("Gastos", show(expenses), Negative) }
    }
    Spacer(Modifier.height(12.dp))
    if (income > 0) InfoPanel {
        Text("Gasto do mês", color = Muted)
        Text("${(expenses / income * 100).toInt()}% das entradas", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(progress = { (expenses / income).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
    }
    Spacer(Modifier.height(12.dp))
    InfoPanel {
        Text("Patrimônio", color = Muted)
        Text(show(summary.optDouble("patrimonio")), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    }
    Spacer(Modifier.height(22.dp))
    PageTitle("Próximos vencimentos") { TextButton(onClick = onOpenAccounts) { Text("Ver contas") } }
    val upcomingInvoices = data.array("faturas").filter { it.optLong("openCents") > 0 && it.optString("dueDate") >= today() }
        .sortedBy { it.optString("dueDate") }.take(3)
    if (upcomingInvoices.isEmpty()) EmptyState("Nenhuma fatura pendente.")
    upcomingInvoices.forEach { invoice ->
        val cardName = data.array("contasCartoes").find { it.optString("id") == invoice.optString("cardId") }?.optString("nome") ?: "Cartão"
        SimpleRow(cardName, "Vence ${invoice.optString("dueDate")}", show(invoice.optLong("openCents") / 100.0))
    }
    Spacer(Modifier.height(20.dp))
    PageTitle("Últimos lançamentos") { TextButton(onClick = onOpenMovements) { Text("Ver todos") } }
    val recent = transactions.sortedByDescending { it.optString("data") }.take(5)
    if (recent.isEmpty()) EmptyState("Nenhuma movimentação neste mês.")
    recent.forEach { item ->
        SimpleRow(
            title = item.optString("nome", "Lançamento"),
            detail = item.optString("data"),
            trailing = show(item.optDouble("val")),
            trailingColor = if (item.optDouble("val") >= 0) Positive else Negative
        )
    }
    Spacer(Modifier.height(20.dp))
    PageTitle("Faculdade")
    val upcoming = data.array("trabalhos").filter { it.optString("tipo") != "Estudo" && it.optString("status") != "concluido" }
        .sortedBy { it.optString("inicio") }.take(3)
    if (upcoming.isEmpty()) EmptyState("Nenhum prazo pendente.")
    upcoming.forEach { item -> SimpleRow(item.optString("nome"), item.optString("disciplina"), item.optString("inicio")) }
}

@Composable
internal fun Metric(label: String, value: String, color: Color) {
    InfoPanel {
        Text(label, color = Muted, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(5.dp))
        Text(value, color = color, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            minLines = 2, maxLines = 2)
    }
}

@Composable
internal fun SimpleRow(title: String, detail: String, trailing: String, trailingColor: Color = MaterialTheme.colorScheme.onSurface) {
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = 11.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Medium, maxLines = 1)
                if (detail.isNotBlank()) Text(detail, color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            Text(trailing, color = trailingColor, style = MaterialTheme.typography.bodyMedium)
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    }
}

@Composable
fun AccountScreen(data: JSONObject, onPickPhoto: () -> Unit, onRemovePhoto: () -> Unit, onLogout: () -> Unit) {
    val user = data.optJSONObject("user") ?: JSONObject()
    val avatar = user.optString("avatar")
    val context = LocalContext.current
    val appVersion = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
    val picture by produceState<Bitmap?>(null, avatar) {
        value = withContext(Dispatchers.IO) {
            try {
                when {
                    avatar.startsWith("data:image/") -> {
                        val bytes = Base64.decode(avatar.substringAfter(','), Base64.DEFAULT)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }
                    avatar.startsWith("https://") -> {
                        val connection = URL(avatar).openConnection().apply { connectTimeout = 8000; readTimeout = 8000 }
                        connection.getInputStream().use(BitmapFactory::decodeStream)
                    }
                    else -> null
                }
            } catch (_: Exception) { null }
        }
    }
    PageTitle("Conta")
    InfoPanel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (picture != null) Image(picture!!.asImageBitmap(), contentDescription = "Foto da conta",
                contentScale = ContentScale.Crop, modifier = Modifier.size(72.dp).clip(CircleShape))
            else Text("LT", style = MaterialTheme.typography.headlineMedium, color = Accent)
            Column {
                Text("Foto da conta", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onPickPhoto) { Text(if (avatar.isBlank()) "Adicionar foto" else "Trocar foto") }
            }
        }
        if (avatar.isNotBlank()) TextButton(onClick = onRemovePhoto) { Text("Remover foto", color = Negative) }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        Spacer(Modifier.height(12.dp))
        Text(user.optString("email", ""), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text("Aplicativo $appVersion", color = Muted)
        Text("Servidor ${data.optJSONObject("version")?.optString("version", "1.0.0")}", color = Muted)
    }
    Spacer(Modifier.height(20.dp))
    OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) { Text("Sair da conta") }
}
