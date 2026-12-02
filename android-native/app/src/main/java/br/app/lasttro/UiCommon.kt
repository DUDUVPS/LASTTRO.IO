package br.app.lasttro

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ReceiptLong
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
import androidx.compose.ui.text.input.KeyboardType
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
import java.util.TimeZone

internal val LocalLasttroDarkTheme = compositionLocalOf { true }
internal val Positive: Color @Composable get() = if (LocalLasttroDarkTheme.current) Color(0xFF30D881) else Color(0xFF08794C)
internal val Negative: Color @Composable get() = if (LocalLasttroDarkTheme.current) Color(0xFFFF626C) else Color(0xFFC73543)
internal val Transfer: Color @Composable get() = if (LocalLasttroDarkTheme.current) Color(0xFF69B9FF) else Color(0xFF176EAE)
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

class MutationActions(private val send: (String, String, JSONObject?, ((Boolean) -> Unit)?) -> Unit) {
    operator fun invoke(method: String, path: String, body: JSONObject?) = send(method, path, body, null)
    fun confirm(method: String, path: String, body: JSONObject?, onResult: (Boolean) -> Unit) =
        send(method, path, body, onResult)
}

internal enum class Section(val label: String, val icon: ImageVector) {
    OVERVIEW("Visão geral", Icons.Default.Home),
    FINANCE("Financeiro", Icons.Default.CreditCard),
    GOALS("Metas", Icons.Default.Flag),
    FACULTY("Faculdade", Icons.Default.School),
    CALENDAR("Calendário", Icons.Default.CalendarMonth),
    MORE("Mais", Icons.Default.MoreHoriz),
    NOTIFICATIONS("Notificações", Icons.Default.Notifications),
    ACCOUNT("Conta", Icons.Default.AccountCircle)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LasttroRoot(
    signedIn: Boolean,
    locked: Boolean,
    biometricEnabled: Boolean,
    biometricError: String?,
    dashboard: JSONObject?,
    calendarEvents: JSONArray,
    deviceEvents: JSONArray,
    alerts: JSONArray,
    dismissedAlerts: Set<String>,
    calendarConnected: Boolean,
    loading: Boolean,
    error: String?,
    onLogin: () -> Unit,
    onUnlock: () -> Unit,
    onBiometricChange: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onMutation: MutationActions,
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
    var section by remember(signedIn) { mutableStateOf(Section.OVERVIEW) }
    var financeTab by remember(signedIn) { mutableStateOf("Resumo") }
    var newTransactionRequest by remember(signedIn) { mutableIntStateOf(0) }
    var newBankRequest by remember(signedIn) { mutableIntStateOf(0) }
    var newInvestmentRequest by remember(signedIn) { mutableIntStateOf(0) }
    var newGoalRequest by remember(signedIn) { mutableIntStateOf(0) }
    var newFacultyRequest by remember(signedIn) { mutableIntStateOf(0) }
    var valuesVisible by remember(signedIn) { mutableStateOf(true) }
    if (!signedIn) {
        LoginScreen(loading, error, onLogin)
        return
    }
    if (locked) {
        LockScreen(biometricError, onUnlock, onLogout)
        return
    }
    val pageScroll = remember(section, financeTab) { androidx.compose.foundation.ScrollState(0) }
    val unread = alerts.objects().count { it.optString("id") !in dismissedAlerts }
    val subtitle = when (section) {
        Section.OVERVIEW, Section.FINANCE -> monthLabel(currentMonth())
        Section.GOALS -> "${dashboard?.array("metas")?.count { it.optDouble("atual") < it.optDouble("target") } ?: 0} metas em andamento"
        Section.FACULTY -> {
            val count = dashboard?.array("trabalhos")?.count { it.optString("tipo") != "Estudo" && it.optString("status") != "concluido" } ?: 0
            "$count ${if (count == 1) "item" else "itens"} em aberto"
        }
        Section.CALENDAR -> SimpleDateFormat("EEEE, d 'de' MMMM", Locale("pt", "BR")).format(Date())
        Section.MORE -> "Seu espaço no Lasttro"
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
                        Text(if (section == Section.FINANCE && financeTab == "Movimentações") "Lançamentos" else section.label,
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
                    BottomNavItem("Financeiro", Icons.Default.CreditCard,
                        section == Section.FINANCE, Modifier.weight(1f)) {
                        financeTab = "Resumo"; section = Section.FINANCE
                    }
                    Column(Modifier.weight(1f).fillMaxHeight().clickable {
                        financeTab = "Movimentações"; section = Section.FINANCE; newTransactionRequest++
                    }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Box(Modifier.size(42.dp).background(Accent, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Add, contentDescription = "Nova movimentação", tint = Color.White)
                        }
                        Text("Lançar", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                    }
                    BottomNavItem("Calendário", Icons.Default.CalendarMonth,
                        section == Section.CALENDAR, Modifier.weight(1f)) {
                        section = Section.CALENDAR
                    }
                    BottomNavItem("Mais", Icons.Default.MoreHoriz,
                        section !in listOf(Section.OVERVIEW, Section.FINANCE, Section.CALENDAR),
                        Modifier.weight(1f)) { section = Section.MORE }
                }
            }
        },
        floatingActionButton = {
            val addLabel = when {
                section == Section.FINANCE && financeTab == "Conta" -> "Novo banco"
                section == Section.FINANCE && financeTab == "Investimentos" -> "Novo investimento"
                section == Section.GOALS -> "Nova meta"
                section == Section.FACULTY -> "Novo registro"
                else -> null
            }
            if (dashboard != null && addLabel != null) {
                FloatingActionButton(onClick = {
                    when {
                        section == Section.FINANCE && financeTab == "Conta" -> newBankRequest++
                        section == Section.FINANCE && financeTab == "Investimentos" -> newInvestmentRequest++
                        section == Section.GOALS -> newGoalRequest++
                        section == Section.FACULTY -> newFacultyRequest++
                    }
                }, shape = RoundedCornerShape(14.dp), containerColor = Accent, contentColor = Color.White) {
                    Icon(Icons.Default.Add, contentDescription = addLabel)
                }
            }
        }
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            val contentWidth = if (maxWidth >= 720.dp) Modifier.width(680.dp) else Modifier.fillMaxWidth()
            Column(contentWidth.verticalScroll(pageScroll).padding(horizontal = 16.dp, vertical = 10.dp)) {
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
                    newTransactionRequest, { newTransactionRequest = 0 },
                    newBankRequest, { newBankRequest = 0 },
                    newInvestmentRequest, { newInvestmentRequest = 0 }, onMutation, onExportStatement)
                Section.GOALS -> GoalsScreen(dashboard, valuesVisible, newGoalRequest, { newGoalRequest = 0 }, onMutation)
                Section.FACULTY -> FacultyScreen(dashboard, newFacultyRequest, { newFacultyRequest = 0 }, onMutation)
                Section.CALENDAR -> CalendarScreen(dashboard, calendarEvents, deviceEvents, calendarConnected,
                    onConnectCalendar, onConnectDeviceCalendar, onCalendarMonth)
                Section.MORE -> MoreScreen(onSection = { destination ->
                    section = destination
                    if (destination == Section.NOTIFICATIONS) onOpenNotifications()
                }, onFinanceTab = { destination -> financeTab = destination; section = Section.FINANCE })
                Section.NOTIFICATIONS -> NotificationsScreen(alerts, dismissedAlerts, onDismissAlert, onClearAlerts)
                Section.ACCOUNT -> AccountScreen(dashboard, onPickPhoto, onRemovePhoto, darkTheme, onThemeChange,
                    biometricEnabled, onBiometricChange, onRefresh, onLogout)
            }
            Spacer(Modifier.height(72.dp))
            }
        }
    }
}

@Composable
private fun MoreScreen(onSection: (Section) -> Unit, onFinanceTab: (String) -> Unit) {
    Text("Organização", color = Muted, style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 8.dp))
    MoreLink("Metas", "Objetivos e progresso", Icons.Default.Flag) { onSection(Section.GOALS) }
    MoreLink("Faculdade", "Provas, trabalhos e anotações", Icons.Default.School) { onSection(Section.FACULTY) }
    Spacer(Modifier.height(18.dp))
    Text("Dinheiro", color = Muted, style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.padding(start = 12.dp, bottom = 8.dp))
    MoreLink("Lançamentos", "Entradas e saídas do mês", Icons.Default.ReceiptLong) { onFinanceTab("Movimentações") }
    MoreLink("Contas e cartões", "Saldos e faturas", Icons.Default.CreditCard) { onFinanceTab("Conta") }
    MoreLink("Extrato", "PDF do mês anterior", Icons.Default.ReceiptLong) { onFinanceTab("Extrato") }
    Spacer(Modifier.height(18.dp))
    Text("Sua conta", color = Muted, style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.padding(start = 12.dp, bottom = 8.dp))
    MoreLink("Notificações", "Avisos do Lasttro", Icons.Default.Notifications) { onSection(Section.NOTIFICATIONS) }
    MoreLink("Perfil e ajustes", "Aparência, digital e sessão", Icons.Default.AccountCircle) { onSection(Section.ACCOUNT) }
}

@Composable
private fun MoreLink(title: String, detail: String, icon: ImageVector, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title, fontWeight = FontWeight.SemiBold) },
        supportingContent = { Text(detail, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingContent = { Icon(icon, contentDescription = null, tint = Accent) },
        trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Muted) },
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    )
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
private fun LockScreen(error: String?, onUnlock: () -> Unit, onLogout: () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 360.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.lasttro_wordmark), contentDescription = "Lasttro", contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().height(86.dp))
            Spacer(Modifier.height(24.dp))
            Icon(Icons.Default.Fingerprint, contentDescription = null, tint = Accent, modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(20.dp))
            Button(onClick = onUnlock, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Desbloquear com digital") }
            if (error != null) { Spacer(Modifier.height(12.dp)); Text(error, color = Negative) }
            TextButton(onClick = onLogout) { Text("Entrar com outra conta") }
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
internal fun NumericField(value: String, onValueChange: (String) -> Unit, label: String, integer: Boolean = false) {
    OutlinedTextField(value, onValueChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (integer) KeyboardType.Number else KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth())
}

@Composable
internal fun OptionField(label: String, selected: String, options: List<String>, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                Text(label, color = Muted, style = MaterialTheme.typography.labelSmall)
                Text(selected.ifBlank { "Selecionar" }, color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.distinct().forEach { option ->
                DropdownMenuItem(text = { Text(option) }, onClick = { onSelect(option); expanded = false })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateField(label: String, value: String, onValueChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
        Text(label, color = Muted, modifier = Modifier.weight(1f))
        Text(value.ifBlank { "Selecionar" })
        Spacer(Modifier.width(8.dp))
        Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
    }
    if (open) {
        val utc = TimeZone.getTimeZone("UTC")
        val parser = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { isLenient = false; timeZone = utc }
        val initial = try { parser.parse(value)?.time } catch (_: Exception) { null }
        val state = rememberDatePickerState(initialSelectedDateMillis = initial)
        DatePickerDialog(onDismissRequest = { open = false }, confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onValueChange(parser.format(Date(it))) }
                open = false
            }) { Text("Selecionar") }
        }, dismissButton = { TextButton(onClick = { open = false }) { Text("Cancelar") } }) {
            DatePicker(state = state)
        }
    }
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
