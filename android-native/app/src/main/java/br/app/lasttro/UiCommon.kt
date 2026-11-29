package br.app.lasttro

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.GregorianCalendar
import java.util.Calendar

internal val Positive = Color(0xFF34D399)
internal val Negative = Color(0xFFFF6B7A)
internal val Muted = Color(0xFFA3A1AE)
internal val Accent = Color(0xFFA873FF)

internal fun JSONObject.array(name: String): List<JSONObject> {
    val array = optJSONArray(name) ?: return emptyList()
    return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
}

internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
internal fun money(value: Double): String = NumberFormat.getCurrencyInstance(Locale("pt", "BR")).format(value)
internal fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
internal fun currentMonth(): String = today().substring(0, 7)
internal fun shiftMonth(month: String, offset: Int): String {
    val calendar = GregorianCalendar(month.take(4).toInt(), month.takeLast(2).toInt() - 1, 1)
    calendar.add(Calendar.MONTH, offset)
    return SimpleDateFormat("yyyy-MM", Locale.ROOT).format(calendar.time)
}
internal fun numberInput(value: String): Double? {
    val trimmed = value.trim()
    val cleaned = if (trimmed.contains(',')) trimmed.replace(".", "").replace(',', '.') else trimmed
    return cleaned.toDoubleOrNull()?.takeIf { it.isFinite() }
}
internal fun moneyInputCents(value: String): Long? {
    val raw = value.trim()
    val normalized = if (raw.contains(',')) raw.replace(".", "").replace(',', '.') else raw
    if (!Regex("\\d+(\\.\\d{1,2})?").matches(normalized)) return null
    return try { java.math.BigDecimal(normalized).movePointRight(2).longValueExact() } catch (_: Exception) { null }
}
internal fun validIsoDate(value: String): Boolean = try {
    val parser = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { isLenient = false }
    parser.format(parser.parse(value)!!) == value
} catch (_: Exception) { false }

internal enum class Section(val label: String, val icon: ImageVector) {
    OVERVIEW("Início", Icons.Default.Home),
    FINANCE("Financeiro", Icons.Default.CreditCard),
    GOALS("Metas", Icons.Default.Flag),
    FACULTY("Faculdade", Icons.Default.School),
    CALENDAR("Calendário", Icons.Default.CalendarMonth),
    NOTIFICATIONS("Notificações", Icons.Default.Notifications),
    ACCOUNT("Conta", Icons.Default.AccountCircle)
}

@Composable
fun LasttroRoot(
    signedIn: Boolean,
    dashboard: JSONObject?,
    calendarEvents: JSONArray,
    deviceEvents: JSONArray,
    alerts: JSONArray,
    dismissedAlerts: Set<String>,
    calendarConnected: Boolean,
    loading: Boolean,
    error: String?,
    onLogin: () -> Unit,
    onRefresh: () -> Unit,
    onMutation: (String, String, JSONObject?) -> Unit,
    onConnectCalendar: () -> Unit,
    onCalendarMonth: (String) -> Unit,
    onConnectDeviceCalendar: () -> Unit,
    onExportStatement: (String, JSONObject) -> Unit,
    onOpenNotifications: () -> Unit,
    onDismissAlert: (String) -> Unit,
    onClearAlerts: () -> Unit,
    onPickPhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
    onLogout: () -> Unit
) {
    if (!signedIn) {
        LoginScreen(loading, error, onLogin)
        return
    }
    var section by remember { mutableStateOf(Section.OVERVIEW) }
    var financeTab by remember { mutableStateOf("Conta") }
    var newTransactionRequest by remember { mutableIntStateOf(0) }
    var valuesVisible by remember { mutableStateOf(true) }
    val unread = alerts.objects().count { it.optString("id") !in dismissedAlerts }
    Scaffold(
        topBar = {
            Column {
                Row(
                    Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(section.label, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, contentDescription = "Atualizar") }
                    IconButton(onClick = { section = Section.NOTIFICATIONS; onOpenNotifications() }) {
                        BadgedBox(badge = { if (unread > 0) Badge { Text(unread.toString()) } }) {
                            Icon(Icons.Default.Notifications, contentDescription = "Notificações")
                        }
                    }
                    IconButton(onClick = { section = Section.ACCOUNT }) { Icon(Icons.Default.AccountCircle, contentDescription = "Conta") }
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error != null) Text(error, color = Negative, modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp))
            }
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                Section.entries.filter { it != Section.ACCOUNT && it != Section.NOTIFICATIONS }.forEach { item ->
                    NavigationBarItem(
                        selected = section == item,
                        onClick = { section = item },
                        icon = { Icon(item.icon, contentDescription = null) },
                        label = { Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }
        },
        floatingActionButton = {
            if (dashboard != null && section != Section.ACCOUNT && section != Section.NOTIFICATIONS) FloatingActionButton(onClick = {
                financeTab = "Movimentações"
                section = Section.FINANCE
                newTransactionRequest++
            }) { Icon(Icons.Default.Add, contentDescription = "Nova movimentação") }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp)) {
            if (dashboard == null) {
                Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
                    if (loading) CircularProgressIndicator() else Text("Sem dados para mostrar.", color = Muted)
                }
            } else when (section) {
                Section.OVERVIEW -> OverviewScreen(dashboard, valuesVisible, onToggleValues = { valuesVisible = !valuesVisible },
                    onOpenAccounts = { financeTab = "Conta"; section = Section.FINANCE },
                    onOpenMovements = { financeTab = "Movimentações"; section = Section.FINANCE })
                Section.FINANCE -> FinanceScreen(dashboard, valuesVisible, financeTab, { financeTab = it },
                    newTransactionRequest, { newTransactionRequest = 0 }, onMutation, onExportStatement)
                Section.GOALS -> GoalsScreen(dashboard, onMutation)
                Section.FACULTY -> FacultyScreen(dashboard, onMutation)
                Section.CALENDAR -> CalendarScreen(dashboard, calendarEvents, deviceEvents, calendarConnected,
                    onConnectCalendar, onConnectDeviceCalendar, onCalendarMonth)
                Section.NOTIFICATIONS -> NotificationsScreen(alerts, dismissedAlerts, onDismissAlert, onClearAlerts)
                Section.ACCOUNT -> AccountScreen(dashboard, onPickPhoto, onRemovePhoto, onLogout)
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun LoginScreen(loading: Boolean, error: String?, onLogin: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(painterResource(R.mipmap.ic_maskable), contentDescription = null, tint = Color.Unspecified, modifier = Modifier.size(88.dp))
            Spacer(Modifier.height(22.dp))
            Text("LASTTRO", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Gestão pessoal", color = Muted)
            Spacer(Modifier.height(32.dp))
            Button(onClick = onLogin, enabled = !loading, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Entrar com Google") }
            if (loading) { Spacer(Modifier.height(16.dp)); CircularProgressIndicator() }
            if (error != null) { Spacer(Modifier.height(16.dp)); Text(error, color = Negative) }
        }
    }
}

@Composable
internal fun PageTitle(title: String, trailing: @Composable (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
internal fun InfoPanel(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
        modifier = Modifier.fillMaxWidth()
    ) { Column(Modifier.padding(16.dp), content = content) }
}

@Composable
internal fun EmptyState(label: String) {
    Text(label, color = Muted, modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp))
}

@Composable
internal fun SubTabs(items: List<String>, selected: String, onSelect: (String) -> Unit) {
    ScrollableTabRow(selectedTabIndex = items.indexOf(selected).coerceAtLeast(0), edgePadding = 0.dp, containerColor = Color.Transparent) {
        items.forEach { item -> Tab(selected = selected == item, onClick = { onSelect(item) }, text = { Text(item, maxLines = 1) }) }
    }
    Spacer(Modifier.height(16.dp))
}
