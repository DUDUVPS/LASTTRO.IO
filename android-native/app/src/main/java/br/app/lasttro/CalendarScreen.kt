package br.app.lasttro

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

@Composable
fun CalendarScreen(
    data: JSONObject, googleEvents: JSONArray, deviceEvents: JSONArray, connected: Boolean,
    onConnect: () -> Unit, onConnectDevice: () -> Unit, onMonthChanged: (String) -> Unit
) {
    val pt = Locale("pt", "BR")
    val month = remember { Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) } }
    var monthKey by remember { mutableStateOf(SimpleDateFormat("yyyy-MM", Locale.ROOT).format(month.time)) }
    var selectedDate by remember { mutableStateOf(today()) }
    val events = (data.array("trabalhos").filter { it.optString("tipo") != "Estudo" && it.optString("status") != "concluido" }.map {
        Triple(it.optString("inicio").take(10), it.optString("nome"), "Faculdade")
    } + googleEvents.objects().map { Triple(it.optString("inicio").take(10), it.optString("nome"), "Google Agenda") } +
        deviceEvents.objects().map { Triple(it.optString("inicio").take(10), it.optString("nome"), "Calendário do aparelho") }).distinctBy { it.first to it.second }
    InfoPanel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(SimpleDateFormat("MMMM 'de' yyyy", pt).format(month.time).replaceFirstChar { it.uppercase() },
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { month.timeInMillis = System.currentTimeMillis(); month.set(Calendar.DAY_OF_MONTH, 1)
                monthKey = currentMonth(); selectedDate = today(); onMonthChanged(monthKey) }) { Text("Hoje") }
            IconButton(onClick = { month.add(Calendar.MONTH, -1); monthKey = SimpleDateFormat("yyyy-MM", Locale.ROOT).format(month.time)
                selectedDate = "$monthKey-01"; onMonthChanged(monthKey) }) { Icon(Icons.Default.ChevronLeft, contentDescription = "Mês anterior") }
            IconButton(onClick = { month.add(Calendar.MONTH, 1); monthKey = SimpleDateFormat("yyyy-MM", Locale.ROOT).format(month.time)
                selectedDate = "$monthKey-01"; onMonthChanged(monthKey) }) { Icon(Icons.Default.ChevronRight, contentDescription = "Próximo mês") }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            listOf("D", "S", "T", "Q", "Q", "S", "S").forEach { day ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text(day, color = Muted, style = MaterialTheme.typography.bodySmall) }
            }
        }
        Spacer(Modifier.height(8.dp))
        val firstDay = month.get(Calendar.DAY_OF_WEEK) - 1
        val days = month.getActualMaximum(Calendar.DAY_OF_MONTH)
        val cellCount = ((firstDay + days + 6) / 7) * 7
        repeat(cellCount / 7) { week ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { weekday ->
                    val dayNumber = week * 7 + weekday - firstDay + 1
                    val date = if (dayNumber in 1..days) "$monthKey-${dayNumber.toString().padStart(2, '0')}" else ""
                    val hasEvents = events.any { it.first == date }
                    val selected = date.isNotEmpty() && date == selectedDate
                    Surface(
                        color = if (selected) Accent else Color.Transparent,
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).height(46.dp).clickable(enabled = date.isNotEmpty()) { selectedDate = date }
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            if (date.isNotEmpty()) Text(dayNumber.toString(), fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                            if (hasEvents) Text("•", color = if (selected) Color.White else Balance)
                        }
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    InfoPanel {
        Text("AGENDA", color = Muted, style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(5.dp))
        PageTitle("Próximos compromissos")
        val upcoming = events.filter { it.first >= today() }.sortedBy { it.first }.take(5)
        if (upcoming.isEmpty()) EmptyState("Nenhum compromisso próximo.")
        upcoming.forEach { (day, title, source) -> SimpleRow(title, source, friendlyDate(day)) }
    }
    Spacer(Modifier.height(14.dp))
    InfoPanel {
        PageTitle("Eventos de $selectedDate")
        val selectedEvents = events.filter { it.first == selectedDate }
        if (selectedEvents.isEmpty()) EmptyState("Nenhum compromisso neste dia.")
        selectedEvents.forEach { (_, title, source) -> SimpleRow(title, source, "") }
    }
    Spacer(Modifier.height(18.dp))
    if (!connected) OutlinedButton(onClick = onConnect, modifier = Modifier.fillMaxWidth()) { Text("Conectar Google Agenda") }
    else Text("Google Agenda conectada", color = Positive)
    Spacer(Modifier.height(8.dp))
    OutlinedButton(onClick = onConnectDevice, modifier = Modifier.fillMaxWidth()) { Text("Ler calendário do aparelho") }
}
