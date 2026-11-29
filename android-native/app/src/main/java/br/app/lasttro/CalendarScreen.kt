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
    val events = (data.array("trabalhos").filter { it.optString("tipo") != "Estudo" }.map {
        it.optString("inicio") to it.optString("nome")
    } + googleEvents.objects().map { it.optString("inicio").take(10) to it.optString("nome") } +
        deviceEvents.objects().map { it.optString("inicio").take(10) to it.optString("nome") }).distinct()
    PageTitle("Calendário")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = {
            month.add(Calendar.MONTH, -1)
            monthKey = SimpleDateFormat("yyyy-MM", Locale.ROOT).format(month.time)
            selectedDate = "$monthKey-01"
            onMonthChanged(monthKey)
        }) { Icon(Icons.Default.ChevronLeft, contentDescription = "Mês anterior") }
        Text(SimpleDateFormat("MMMM yyyy", pt).format(month.time).replaceFirstChar { it.uppercase() }, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        IconButton(onClick = {
            month.add(Calendar.MONTH, 1)
            monthKey = SimpleDateFormat("yyyy-MM", Locale.ROOT).format(month.time)
            selectedDate = "$monthKey-01"
            onMonthChanged(monthKey)
        }) { Icon(Icons.Default.ChevronRight, contentDescription = "Próximo mês") }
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
                    color = if (selected) Accent.copy(alpha = 0.25f) else Color.Transparent,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
                    modifier = Modifier.weight(1f).height(50.dp).clickable(enabled = date.isNotEmpty()) { selectedDate = date }
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        if (date.isNotEmpty()) Text(dayNumber.toString(), fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                        if (hasEvents) Text("•", color = Accent)
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(20.dp))
    PageTitle(if (selectedDate == "$monthKey-01" && selectedDate != today()) "Eventos do dia 1" else "Eventos de $selectedDate")
    val selectedEvents = events.filter { it.first == selectedDate }
    if (selectedEvents.isEmpty()) EmptyState("Nenhum compromisso neste dia.")
    selectedEvents.forEach { (_, title) -> SimpleRow(title, selectedDate, "") }
    Spacer(Modifier.height(20.dp))
    PageTitle("Compromissos do mês")
    val monthEvents = events.filter { it.first.startsWith(monthKey) }.sortedBy { it.first }
    if (monthEvents.isEmpty()) EmptyState("Nenhum compromisso neste mês.")
    monthEvents.forEach { (day, title) -> SimpleRow(title, day, "") }
    Spacer(Modifier.height(20.dp))
    if (!connected) OutlinedButton(onClick = onConnect, modifier = Modifier.fillMaxWidth()) { Text("Conectar Google Agenda") }
    else Text("Google Agenda conectada", color = Positive)
    Spacer(Modifier.height(8.dp))
    OutlinedButton(onClick = onConnectDevice, modifier = Modifier.fillMaxWidth()) { Text("Ler calendário do aparelho") }
}
