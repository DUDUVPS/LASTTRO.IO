package br.app.lasttro

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.json.JSONArray
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun OverviewScreen(data: JSONObject, googleEvents: JSONArray, deviceEvents: JSONArray, valuesVisible: Boolean,
                   onOpenAccounts: () -> Unit, onOpenMovements: () -> Unit, onOpenCalendar: () -> Unit) {
    val summary = data.optJSONObject("resumo") ?: JSONObject()
    var month by remember { mutableStateOf(currentMonth()) }
    val transactions = data.array("transacoes").filter { it.optString("data").startsWith(month) }
    val income = transactions.filter { it.optString("tipo") == "entrada" }.sumOf { it.optDouble("val") }
    val expenses = transactions.filter { it.optString("tipo") == "saida" }.sumOf { kotlin.math.abs(it.optDouble("val")) }
    val result = income - expenses
    val show: (Double) -> String = { if (valuesVisible) money(it) else "R$ ••••" }
    val upcoming = buildList {
        googleEvents.objects().forEach { add(Triple(it.optString("inicio").take(10), it.optString("nome"), "Google Agenda")) }
        deviceEvents.objects().forEach { add(Triple(it.optString("inicio").take(10), it.optString("nome"), "Calendário do aparelho")) }
        data.array("trabalhos").filter { it.optString("tipo") != "Estudo" && it.optString("status") != "concluido" }.forEach {
            add(Triple(it.optString("inicio").take(10), it.optString("nome"), "Faculdade"))
        }
    }.filter { it.first >= today() && it.second.isNotBlank() }.distinctBy { it.first to it.second }.sortedBy { it.first }.take(2)

    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton(onClick = { month = shiftMonth(month, -1) }, modifier = Modifier.size(38.dp)) { Icon(Icons.Default.ChevronLeft, contentDescription = "Mês anterior") }
        Text(monthLabel(month).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium)
        IconButton(onClick = { month = shiftMonth(month, 1) }, modifier = Modifier.size(38.dp)) { Icon(Icons.Default.ChevronRight, contentDescription = "Próximo mês") }
    }
    InfoPanel {
        Text("SALDO DISPONÍVEL", color = Muted, style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(6.dp))
        Text(show(summary.optDouble("saldo")), color = Balance, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(18.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OverviewAmount("↑ Entradas", show(income), Accent, Modifier.weight(1f))
            OverviewAmount("↓ Gastos", show(expenses), Negative, Modifier.weight(1f))
            OverviewAmount("Resultado", show(result), if (result >= 0) Positive else Negative, Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(14.dp))
    InfoPanel {
        PageTitle("Próximos compromissos") { TextButton(onClick = onOpenCalendar) { Text("Ver agenda") } }
        if (upcoming.isEmpty()) EmptyState("Nenhum compromisso próximo.")
        upcoming.forEach { (date, title, source) -> SimpleRow(title, source, friendlyDate(date)) }
    }
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OverviewStat("DESPESAS", show(expenses), "este mês", Negative, Modifier.weight(1f))
        val goals = data.array("metas")
        OverviewStat("METAS ATIVAS", goals.count { it.optDouble("atual") < it.optDouble("target") }.toString(),
            "${goals.count { it.optDouble("atual") >= it.optDouble("target") }} concluídas", Balance, Modifier.weight(1f))
        OverviewStat("FACULDADE", data.array("trabalhos").count { it.optString("tipo") != "Estudo" && it.optString("status") != "concluido" }.toString(),
            "pendentes", Balance, Modifier.weight(1f))
    }
    Spacer(Modifier.height(14.dp))
    InfoPanel {
        PageTitle("Saídas e investimentos")
        val expenseGroups = transactions.filter { it.optString("tipo") == "saida" }
            .groupBy { it.optString("cat").ifBlank { "Outros" } }
            .mapValues { (_, items) -> items.sumOf { kotlin.math.abs(it.optDouble("val")) } }
        Distribution("SAÍDAS", expenseGroups, valuesVisible)
        Spacer(Modifier.height(18.dp))
        val investmentGroups = data.array("investimentosCarteira").groupBy { it.optString("tipo").ifBlank { "Outros" } }
            .mapValues { (_, items) -> items.sumOf { it.optDouble("valor") } }
        Distribution("INVESTIMENTOS", investmentGroups, valuesVisible)
    }
    Spacer(Modifier.height(14.dp))
    InfoPanel {
        PageTitle("Últimos lançamentos") { TextButton(onClick = onOpenMovements) { Text("Ver todos") } }
        val recent = transactions.sortedByDescending { it.optString("data") }.take(4)
        if (recent.isEmpty()) EmptyState("Nenhuma movimentação neste mês.")
        recent.forEach { item -> SimpleRow(item.optString("nome", "Lançamento"), item.optString("cat"),
            show(kotlin.math.abs(item.optDouble("val"))), if (item.optString("tipo") == "entrada") Positive else Negative) }
    }
    Spacer(Modifier.height(14.dp))
    InfoPanel {
        PageTitle("Conta e cartão") { TextButton(onClick = onOpenAccounts) { Text("Ver contas") } }
        val invoices = data.array("faturas").filter { it.optLong("openCents") > 0 }.sortedBy { it.optString("dueDate") }.take(2)
        if (invoices.isEmpty()) EmptyState("Nenhuma fatura pendente.")
        invoices.forEach { invoice -> SimpleRow("Fatura", "Vence ${invoice.optString("dueDate")}", show(invoice.optLong("openCents") / 100.0)) }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        SimpleRow("Patrimônio", "Contas, Lasttro Bank e investimentos", show(summary.optDouble("patrimonio")), Balance)
    }
}

@Composable
private fun OverviewAmount(label: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier) {
        Text(label, color = Muted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        Text(value, color = color, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 2)
    }
}

@Composable
private fun OverviewStat(label: String, value: String, detail: String, color: Color, modifier: Modifier) {
    Column(modifier) {
        InfoPanel {
            Text(label, color = Muted, style = MaterialTheme.typography.labelSmall, maxLines = 2, minLines = 2)
            Spacer(Modifier.height(7.dp))
            Text(value, color = color, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2)
            Text(detail, color = Muted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

private val chartColors = listOf(Color(0xFFFF7845), Color(0xFF9660FA), Color(0xFF31C9D0), Color(0xFFFFBD36), Color(0xFF57D89F))

@Composable
private fun Distribution(label: String, groups: Map<String, Double>, valuesVisible: Boolean) {
    Text(label, color = Muted, style = MaterialTheme.typography.labelMedium)
    val entries = groups.entries.filter { it.value > 0 }.sortedByDescending { it.value }.take(5)
    if (entries.isEmpty()) { EmptyState("Nenhum valor registrado."); return }
    val total = entries.sumOf { it.value }
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Canvas(Modifier.size(126.dp)) {
            var start = -90f
            entries.forEachIndexed { index, entry ->
                val sweep = (entry.value / total * 360).toFloat()
                drawArc(chartColors[index], start, (sweep - 2f).coerceAtLeast(0.5f), false,
                    style = Stroke(width = 18.dp.toPx(), cap = StrokeCap.Butt))
                start += sweep
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            entries.forEachIndexed { index, entry ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(8.dp).background(chartColors[index], RoundedCornerShape(2.dp)))
                    Text(entry.key, color = Muted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f), maxLines = 1)
                    Text(if (valuesVisible) money(entry.value) else "••••", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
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
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
fun AccountScreen(data: JSONObject, onPickPhoto: () -> Unit, onRemovePhoto: () -> Unit,
                  darkTheme: Boolean, onThemeChange: (Boolean) -> Unit, onRefresh: () -> Unit, onLogout: () -> Unit) {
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
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(12.dp))
        Text(user.optString("email", ""), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text("Aplicativo $appVersion", color = Muted)
        Text("Servidor ${data.optJSONObject("version")?.optString("version", "1.0.0")}", color = Muted)
    }
    Spacer(Modifier.height(14.dp))
    InfoPanel {
        Text("Aparência", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !darkTheme, onClick = { onThemeChange(false) }, label = { Text("Claro") })
            FilterChip(selected = darkTheme, onClick = { onThemeChange(true) }, label = { Text("Escuro") })
        }
    }
    Spacer(Modifier.height(20.dp))
    OutlinedButton(onClick = onRefresh, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Default.Refresh, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("Atualizar dados")
    }
    Spacer(Modifier.height(8.dp))
    OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) { Text("Sair da conta") }
}
