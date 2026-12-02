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
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.json.JSONArray
import java.net.URL
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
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
    val invested = data.array("investimentosCarteira").sumOf { it.optDouble("valor") }
    val result = income - expenses
    val show: (Double) -> String = { if (valuesVisible) money(it) else "R$ ••••" }
    val accounts = data.array("contasCartoes")
    val accountsById = accounts.associateBy { it.optString("id") }
    val dueItems = buildList {
        data.array("casa").filter { it.optString("tipo") == "conta" && it.optString("status") != "feito" }.forEach {
            val date = it.optString("vencimento")
            if (validIsoDate(date)) add(OverviewDue(it.optString("nome", "Boleto"), date, it.optDouble("valor"), Icons.Default.ReceiptLong))
        }
        accounts.filter { it.optString("tipo") == "cartao" && it.optDouble("usado") > 0 }.forEach { card ->
            val dueDay = card.optString("vencimento").toIntOrNull()
            if (dueDay != null && dueDay in 1..31) add(OverviewDue(card.optString("nome", "Cartão"),
                nextCardDueDate(dueDay), card.optDouble("usado"), Icons.Default.CreditCard))
        }
        data.array("faturas").filter { it.optLong("openCents") > 0 }.forEach { invoice ->
            val date = invoice.optString("dueDate")
            val card = accounts.find { it.optString("id") == invoice.optString("cardId") }
            val name = card?.optString("nome")?.removeSuffix(" credito") ?: "Cartão"
            if (validIsoDate(date)) add(OverviewDue("$name · ${invoicePeriod(invoice.optString("month"))}", date,
                invoice.optLong("openCents") / 100.0, Icons.Default.CreditCard))
        }
    }.sortedBy { it.date }.take(3)
    val upcomingEvents = buildList {
        googleEvents.objects().forEach { add(Triple(it.optString("inicio").take(10), it.optString("nome"), "Google Agenda")) }
        deviceEvents.objects().forEach { add(Triple(it.optString("inicio").take(10), it.optString("nome"), "Calendário do aparelho")) }
        data.array("trabalhos").filter { it.optString("tipo") != "Estudo" && it.optString("status") != "concluido" }.forEach {
            add(Triple(it.optString("inicio").take(10), it.optString("nome"), "Faculdade"))
        }
    }.filter { validIsoDate(it.first) && it.first >= today() && it.second.isNotBlank() }
        .distinctBy { it.first to it.second }.sortedBy { it.first }.take(2)

    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton(onClick = { month = shiftMonth(month, -1) }, modifier = Modifier.size(38.dp)) { Icon(Icons.Default.ChevronLeft, contentDescription = "Mês anterior") }
        Text(monthLabel(month).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium)
        IconButton(onClick = { month = shiftMonth(month, 1) }, modifier = Modifier.size(38.dp)) { Icon(Icons.Default.ChevronRight, contentDescription = "Próximo mês") }
    }
    InfoPanel {
        Text("Saldo disponível", color = Muted, style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(6.dp))
        Text(show(summary.optDouble("saldo")), color = Balance, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Surface(color = if (result >= 0) Positive.copy(alpha = 0.14f) else Negative.copy(alpha = 0.14f),
            shape = RoundedCornerShape(6.dp)) {
            Text("Resultado do mês  ${if (result >= 0 && valuesVisible) "+" else ""}${show(result)}",
                color = if (result >= 0) Positive else Negative,
                style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
        }
    }
    Spacer(Modifier.height(10.dp))
    FinanceComparisonChart(income, expenses, invested, valuesVisible)
    Spacer(Modifier.height(12.dp))
    InfoPanel {
        PageTitle("Próximos vencimentos") { TextButton(onClick = onOpenAccounts) { Text("Ver contas") } }
        if (dueItems.isEmpty()) EmptyState("Nenhuma conta ou fatura pendente.")
        dueItems.forEach { item ->
            OverviewListRow(item.name, dueLabel(item.date), show(item.amount), item.icon, Accent)
        }
    }
    Spacer(Modifier.height(12.dp))
    InfoPanel {
        PageTitle("Últimos lançamentos") { TextButton(onClick = onOpenMovements) { Text("Ver todos") } }
        val recent = transactions.sortedByDescending { it.optString("data") }.take(5)
        if (recent.isEmpty()) EmptyState("Nenhuma movimentação neste mês.")
        recent.forEach { item ->
            val type = item.optString("tipo")
            val isIncome = type == "entrada"
            val isExpense = type == "saida"
            val isTransfer = type == "transferencia"
            val amount = if (type in listOf("transferencia", "pagamento_fatura"))
                item.optLong("amountCents") / 100.0 else kotlin.math.abs(item.optDouble("val"))
            val category = item.optString("cat")
            val detail = if (isTransfer) {
                val source = accountsById[item.optString("contaId")]?.optString("nome").orEmpty().ifBlank { "Origem" }
                val target = accountsById[item.optString("toAccountId")]?.optString("nome").orEmpty().ifBlank { "Destino" }
                "$source → $target · ${friendlyDate(item.optString("data"))}"
            } else "${friendlyDate(item.optString("data"))} · $category"
            OverviewListRow(item.optString("nome").ifBlank { if (isTransfer) "Transferência" else "Lançamento" },
                detail, "${if (valuesVisible && isIncome) "+" else if (valuesVisible && isExpense) "-" else ""}${show(amount)}",
                when { isTransfer -> Icons.Default.SwapHoriz; isIncome -> Icons.Default.TrendingUp; else -> transactionIcon(category) },
                when { isTransfer -> Transfer; isIncome -> Positive; isExpense -> Negative; else -> Muted })
        }
    }
    Spacer(Modifier.height(12.dp))
    InfoPanel {
        PageTitle("Calendário") { TextButton(onClick = onOpenCalendar) { Text("Ver todos") } }
        if (upcomingEvents.isEmpty()) EmptyState("Nenhum evento próximo.")
        upcomingEvents.forEach { (date, title, source) ->
            OverviewListRow(title, source, friendlyDate(date), Icons.Default.CalendarMonth, Accent)
        }
    }
}

@Composable
private fun FinanceComparisonChart(income: Double, expenses: Double, invested: Double, valuesVisible: Boolean) {
    val slices = listOf(
        Triple("Entradas", income.coerceAtLeast(0.0), Positive),
        Triple("Saídas", expenses.coerceAtLeast(0.0), Negative),
        Triple("Investimentos", invested.coerceAtLeast(0.0), Accent)
    )
    val total = slices.sumOf { it.second }
    val emptyColor = MaterialTheme.colorScheme.outlineVariant
    InfoPanel {
        Text("Visão financeira", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(3.dp))
        Text("Entradas e saídas do mês · carteira atual", color = Muted, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(18.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth >= 480.dp
            val chart: @Composable () -> Unit = {
                Canvas(Modifier.size(if (wide) 184.dp else 170.dp)) {
                    if (!valuesVisible || total <= 0.0) {
                        drawCircle(emptyColor)
                    } else {
                        var start = -90f
                        slices.forEach { (_, value, color) ->
                            if (value > 0) {
                                val sweep = (value / total * 360.0).toFloat()
                                drawArc(color, start, sweep, useCenter = true)
                                start += sweep
                            }
                        }
                    }
                }
            }
            val legend: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth()) {
                    slices.forEach { (label, value, color) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).background(color, RoundedCornerShape(2.dp)))
                            Text(label, modifier = Modifier.weight(1f).padding(start = 10.dp),
                                style = MaterialTheme.typography.bodyMedium)
                            Text(if (valuesVisible) money(value) else "R$ ••••", color = color,
                                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            if (wide) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    chart()
                    Box(Modifier.weight(1f)) { legend() }
                }
            } else {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    chart()
                    Spacer(Modifier.height(14.dp))
                    legend()
                }
            }
        }
    }
}

private data class OverviewDue(val name: String, val date: String, val amount: Double, val icon: ImageVector)

private fun invoicePeriod(month: String): String = try {
    val date = SimpleDateFormat("yyyy-MM", Locale.ROOT).apply { isLenient = false }.parse(month)!!
    SimpleDateFormat("MMM/yy", Locale.forLanguageTag("pt-BR")).format(date)
} catch (_: Exception) { month }

private fun nextCardDueDate(day: Int): String {
    val calendar = Calendar.getInstance()
    val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
    calendar.set(Calendar.DAY_OF_MONTH, day.coerceAtMost(calendar.getActualMaximum(Calendar.DAY_OF_MONTH)))
    if (formatter.format(calendar.time) < today()) {
        calendar.add(Calendar.MONTH, 1)
        calendar.set(Calendar.DAY_OF_MONTH, day.coerceAtMost(calendar.getActualMaximum(Calendar.DAY_OF_MONTH)))
    }
    return formatter.format(calendar.time)
}

private fun dueLabel(date: String): String {
    val parser = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { isLenient = false }
    val days = try { (parser.parse(date)!!.time - parser.parse(today())!!.time) / 86_400_000 } catch (_: Exception) { return date }
    return when {
        days < 0 -> "venceu há ${-days} ${if (days == -1L) "dia" else "dias"}"
        days == 0L -> "vence hoje"
        else -> "vence em $days ${if (days == 1L) "dia" else "dias"}"
    }
}

private fun transactionIcon(category: String): ImageVector = when {
    category.contains("aliment", true) || category.contains("mercado", true) -> Icons.Default.ShoppingCart
    category.contains("saude", true) || category.contains("saúde", true) -> Icons.Default.Favorite
    category.contains("educ", true) || category.contains("faculdade", true) -> Icons.Default.School
    else -> Icons.Default.Payments
}

@Composable
private fun OverviewListRow(title: String, detail: String, trailing: String, icon: ImageVector, color: Color) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).background(color.copy(alpha = 0.14f), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(19.dp))
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, color = Muted, style = MaterialTheme.typography.bodySmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(trailing, color = color, style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
                  darkTheme: Boolean, onThemeChange: (Boolean) -> Unit,
                  biometricEnabled: Boolean, onBiometricChange: (Boolean) -> Unit,
                  onRefresh: () -> Unit, onLogout: () -> Unit) {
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
                        connection.getInputStream().use { input ->
                            val bytes = ByteArrayOutputStream()
                            val chunk = ByteArray(8192)
                            while (bytes.size() <= 1_000_000) {
                                val count = input.read(chunk)
                                if (count < 0) break
                                bytes.write(chunk, 0, count)
                            }
                            if (bytes.size() > 1_000_000) null
                            else BitmapFactory.decodeByteArray(bytes.toByteArray(), 0, bytes.size())
                        }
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
    Spacer(Modifier.height(14.dp))
    InfoPanel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Desbloquear com digital", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Switch(checked = biometricEnabled, onCheckedChange = onBiometricChange)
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
