package br.app.lasttro

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.GregorianCalendar
import java.util.Calendar

internal val LocalLasttroDarkTheme = compositionLocalOf { true }
internal val Positive: Color @Composable get() = if (LocalLasttroDarkTheme.current) Color(0xFF30D881) else Color(0xFF08794C)
internal val Negative: Color @Composable get() = if (LocalLasttroDarkTheme.current) Color(0xFFFF626C) else Color(0xFFC73543)
internal val Muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal val Accent: Color @Composable get() = MaterialTheme.colorScheme.primary
internal val Balance: Color @Composable get() = MaterialTheme.colorScheme.onSurface

internal fun JSONObject.array(name: String): List<JSONObject> {
    val array = optJSONArray(name) ?: return emptyList()
    return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
}

internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
internal fun money(value: Double): String = NumberFormat.getCurrencyInstance(Locale("pt", "BR")).format(value)
internal fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
internal fun currentMonth(): String = today().substring(0, 7)
internal fun friendlyDate(date: String): String = try {
    val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { isLenient = false }.parse(date)!!
    val tomorrow = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, 1) }
    when (date) {
        today() -> "Hoje"
        SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(tomorrow.time) -> "Amanhã"
        else -> SimpleDateFormat("dd/MM", Locale.forLanguageTag("pt-BR")).format(parsed)
    }
} catch (_: Exception) { date }
internal fun monthLabel(month: String): String = try {
    val date = SimpleDateFormat("yyyy-MM", Locale.ROOT).parse(month)!!
    SimpleDateFormat("MMMM 'de' yyyy", Locale("pt", "BR")).format(date)
} catch (_: Exception) { month }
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
    OVERVIEW("Visão geral", Icons.Default.Home),
    FINANCE("Financeiro", Icons.Default.CreditCard),
    GOALS("Metas", Icons.Default.Flag),
    FACULTY("Faculdade", Icons.Default.School),
    CALENDAR("Calendário", Icons.Default.CalendarMonth),
    NOTIFICATIONS("Notificações", Icons.Default.Notifications),
    ACCOUNT("Conta", Icons.Default.AccountCircle)
}

@OptIn(ExperimentalMaterial3Api::class)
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
    darkTheme: Boolean,
    onThemeChange: (Boolean) -> Unit,
    onLogout: () -> Unit
) {
    if (!signedIn) {
        LoginScreen(loading, error, onLogin)
        return
    }
    var section by remember { mutableStateOf(Section.OVERVIEW) }
    var financeTab by remember { mutableStateOf("Resumo") }
    var newTransactionRequest by remember { mutableIntStateOf(0) }
    var valuesVisible by remember { mutableStateOf(true) }
    var showMore by remember { mutableStateOf(false) }
    val pageScroll = remember(section, financeTab) { androidx.compose.foundation.ScrollState(0) }
    val unread = alerts.objects().count { it.optString("id") !in dismissedAlerts }
    val subtitle = when (section) {
        Section.OVERVIEW, Section.FINANCE -> monthLabel(currentMonth())
        Section.GOALS -> "${dashboard?.array("metas")?.count { it.optDouble("atual") < it.optDouble("target") } ?: 0} metas em andamento"
        Section.FACULTY -> "${dashboard?.array("trabalhos")?.count { it.optString("tipo") != "Estudo" && it.optString("status") != "concluido" } ?: 0} tarefas pendentes"
        Section.CALENDAR -> SimpleDateFormat("EEEE, d 'de' MMMM", Locale("pt", "BR")).format(Date())
        Section.NOTIFICATIONS -> "$unread avisos não lidos"
        Section.ACCOUNT -> "Sua conta Lasttro"
    }
    Scaffold(
        topBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 10.dp, end = 10.dp, top = 3.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { section = Section.ACCOUNT }, modifier = Modifier.size(40.dp)) {
                        Icon(painterResource(R.mipmap.ic_maskable), contentDescription = "Abrir conta", tint = Color.Unspecified, modifier = Modifier.size(30.dp))
                    }
                    Column(Modifier.weight(1f).padding(start = 4.dp)) {
                        Text(if (section == Section.FINANCE && financeTab == "Movimentações") "Lançamentos" else if (section == Section.FINANCE && financeTab == "Planilha") "Orçamento" else section.label,
                            fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(subtitle, fontSize = 11.sp, lineHeight = 15.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (section == Section.OVERVIEW || section == Section.FINANCE || section == Section.GOALS) {
                        IconButton(onClick = { valuesVisible = !valuesVisible }, modifier = Modifier.size(40.dp)) {
                            Icon(if (valuesVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                contentDescription = if (valuesVisible) "Ocultar valores" else "Mostrar valores", modifier = Modifier.size(22.dp))
                        }
                    }
                    IconButton(onClick = { section = Section.NOTIFICATIONS; onOpenNotifications() }, modifier = Modifier.size(40.dp)) {
                        BadgedBox(badge = { if (unread > 0) Badge { Text(unread.toString()) } }) {
                            Icon(Icons.Default.Notifications, contentDescription = "Notificações", modifier = Modifier.size(22.dp))
                        }
                    }
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error != null) Text(error, color = Negative, modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp))
            }
        },
        bottomBar = {
            Surface(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 12.dp
            ) {
                Row(Modifier.fillMaxWidth().height(68.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    BottomNavItem("Início", Icons.Default.Home, section == Section.OVERVIEW, Modifier.weight(1f)) { section = Section.OVERVIEW }
                    BottomNavItem("Lançamentos", Icons.Default.ReceiptLong,
                        section == Section.FINANCE && financeTab == "Movimentações", Modifier.weight(1f)) {
                        financeTab = "Movimentações"; section = Section.FINANCE
                    }
                    Column(Modifier.weight(1f).fillMaxHeight().clickable {
                        financeTab = "Movimentações"; section = Section.FINANCE; newTransactionRequest++
                    }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Box(Modifier.size(42.dp).background(Accent, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Add, contentDescription = "Nova movimentação", tint = Color.White)
                        }
                        Text("Novo", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                    }
                    BottomNavItem("Orçamento", Icons.Default.PieChart,
                        section == Section.FINANCE && financeTab == "Planilha", Modifier.weight(1f)) {
                        financeTab = "Planilha"; section = Section.FINANCE
                    }
                    BottomNavItem("Mais", Icons.Default.MoreHoriz,
                        section !in listOf(Section.OVERVIEW, Section.FINANCE) || (section == Section.FINANCE && financeTab !in listOf("Movimentações", "Planilha")),
                        Modifier.weight(1f)) { showMore = true }
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(pageScroll).padding(horizontal = 16.dp, vertical = 10.dp)) {
            if (dashboard == null) {
                Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
                    if (loading) CircularProgressIndicator() else Text("Sem dados para mostrar.", color = Muted)
                }
            } else when (section) {
                Section.OVERVIEW -> OverviewScreen(dashboard, calendarEvents, deviceEvents, valuesVisible,
                    onOpenAccounts = { financeTab = "Conta"; section = Section.FINANCE },
                    onOpenMovements = { financeTab = "Movimentações"; section = Section.FINANCE },
                    onOpenCalendar = { section = Section.CALENDAR })
                Section.FINANCE -> FinanceScreen(dashboard, valuesVisible, financeTab, { financeTab = it },
                    newTransactionRequest, { newTransactionRequest = 0 }, onMutation, onExportStatement)
                Section.GOALS -> GoalsScreen(dashboard, valuesVisible, onMutation)
                Section.FACULTY -> FacultyScreen(dashboard, onMutation)
                Section.CALENDAR -> CalendarScreen(dashboard, calendarEvents, deviceEvents, calendarConnected,
                    onConnectCalendar, onConnectDeviceCalendar, onCalendarMonth)
                Section.NOTIFICATIONS -> NotificationsScreen(alerts, dismissedAlerts, onDismissAlert, onClearAlerts)
                Section.ACCOUNT -> AccountScreen(dashboard, onPickPhoto, onRemovePhoto, darkTheme, onThemeChange, onRefresh, onLogout)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    if (showMore) ModalBottomSheet(onDismissRequest = { showMore = false }) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text("Mais no Lasttro", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
            val options = listOf(Section.FINANCE, Section.GOALS, Section.FACULTY, Section.CALENDAR, Section.NOTIFICATIONS, Section.ACCOUNT)
            options.forEach { item ->
                ListItem(
                    headlineContent = { Text(if (item == Section.FINANCE) "Financeiro" else item.label) },
                    leadingContent = { Icon(item.icon, contentDescription = null) },
                    modifier = Modifier.clickable {
                        if (item == Section.FINANCE) financeTab = "Resumo"
                        section = item
                        if (item == Section.NOTIFICATIONS) onOpenNotifications()
                        showMore = false
                    }
                )
            }
        }
    }
}

@Composable
private fun BottomNavItem(label: String, icon: ImageVector, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val color = if (selected) Accent else Muted
    Column(modifier.fillMaxHeight().clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = color, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LoginScreen(loading: Boolean, error: String?, onLogin: () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 360.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.lasttro_wordmark), contentDescription = "Lasttro", contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().height(86.dp))
            Spacer(Modifier.height(8.dp))
            Text("Gestão pessoal", color = Muted, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(34.dp))
            Button(onClick = onLogin, enabled = !loading, shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Entrar com Google") }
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
internal fun InfoPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(8.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().then(modifier)
    ) { Column(Modifier.padding(14.dp), content = content) }
}

@Composable
internal fun ProgressTrack(progress: Float, color: Color = Accent) {
    Box(Modifier.fillMaxWidth().height(6.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(3.dp))) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(color, RoundedCornerShape(3.dp)))
    }
}

@Composable
internal fun EmptyState(label: String) {
    Text(label, color = Muted, modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp))
}

@Composable
internal fun SubTabs(items: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { item -> FilterChip(selected = selected == item, onClick = { onSelect(item) },
            shape = RoundedCornerShape(8.dp), label = { Text(item, maxLines = 1) }) }
    }
    Spacer(Modifier.height(10.dp))
}
