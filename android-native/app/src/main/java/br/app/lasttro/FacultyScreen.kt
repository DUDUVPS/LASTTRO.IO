package br.app.lasttro

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable
fun FacultyScreen(data: JSONObject, onMutation: (String, String, JSONObject?) -> Unit) {
    val works = data.array("trabalhos")
    var tab by remember { mutableStateOf("Tarefas") }
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var open by remember { mutableStateOf(false) }
    PageTitle("Tarefas e estudos") { IconButton(onClick = { editing = null; open = true }) { Icon(Icons.Default.Add, contentDescription = "Novo registro") } }
    SubTabs(listOf("Tarefas", "Estudos"), tab) { tab = it }
    if (tab == "Tarefas") {
        val tasks = works.filter { it.optString("tipo") != "Estudo" }
        val completed = tasks.count { it.optString("status") == "concluido" }
        InfoPanel {
            Text("TAREFAS", color = Muted, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(6.dp))
            Text("$completed de ${tasks.size} concluídas", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            ProgressTrack(if (tasks.isNotEmpty()) completed.toFloat() / tasks.size else 0f)
            Spacer(Modifier.height(8.dp))
            if (tasks.isEmpty()) EmptyState("Nenhuma tarefa cadastrada.")
            tasks.sortedWith(compareBy<JSONObject> { it.optString("status") == "concluido" }.thenBy { it.optString("inicio") }).forEach { item ->
                val done = item.optString("status") == "concluido"
                HorizontalDivider(color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.08f))
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(checked = done, onCheckedChange = { checked ->
                        onMutation("PUT", "/api/trabalhos/${item.optString("id")}", JSONObject().put("status", if (checked) "concluido" else "ativo"))
                    })
                    Column(Modifier.weight(1f)) {
                        Text(item.optString("nome"), fontWeight = FontWeight.SemiBold, maxLines = 2)
                        Text("${item.optString("tipo")} · ${item.optString("disciplina")} · ${item.optString("inicio")}",
                            color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                    }
                    TextButton(onClick = { editing = item; open = true }) { Text("Editar") }
                }
                if (!done) Row(Modifier.padding(start = 48.dp)) {
                    TextButton(onClick = {
                        onMutation("PUT", "/api/trabalhos/${item.optString("id")}", JSONObject().put("status", if (item.optString("status") == "andamento") "ativo" else "andamento"))
                    }) { Text(if (item.optString("status") == "andamento") "Em andamento · voltar" else "Iniciar andamento") }
                }
            }
        }
    } else {
        val studies = works.filter { it.optString("tipo") == "Estudo" }
        val total = studies.sumOf { it.optDouble("horas") }
        InfoPanel { Text("Tempo registrado", color = Muted); Text("${"%.1f".format(total)} h", style = MaterialTheme.typography.titleLarge) }
        Spacer(Modifier.height(16.dp))
        PageTitle("Matérias")
        studies.groupBy { it.optString("disciplina").ifBlank { "Sem matéria" } }.forEach { (subject, records) ->
            SimpleRow(subject, "${records.size} registros", "${"%.1f".format(records.sumOf { it.optDouble("horas") })} h")
        }
        Spacer(Modifier.height(16.dp))
        PageTitle("Registros")
        studies.forEach { item ->
            TextButton(onClick = { editing = item; open = true }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                Column(Modifier.fillMaxWidth()) { SimpleRow(item.optString("disciplina"), item.optString("inicio"), "${item.optDouble("horas")} h") }
            }
        }
    }
    if (open) FacultyDialog(editing, tab == "Estudos", onDismiss = { open = false }, onSave = { body ->
        onMutation(if (editing == null) "POST" else "PUT", if (editing == null) "/api/trabalhos" else "/api/trabalhos/${editing!!.optString("id")}", body)
        open = false
    }, onDelete = editing?.let { item -> { onMutation("DELETE", "/api/trabalhos/${item.optString("id")}", null); open = false } })
}

@Composable
private fun FacultyDialog(item: JSONObject?, isStudyTab: Boolean, onDismiss: () -> Unit, onSave: (JSONObject) -> Unit, onDelete: (() -> Unit)?) {
    val study = item?.optString("tipo") == "Estudo" || (item == null && isStudyTab)
    var name by remember(item) { mutableStateOf(item?.optString("nome") ?: "") }
    var kind by remember(item) { mutableStateOf(item?.optString("tipo") ?: if (study) "Estudo" else "Trabalho") }
    var subject by remember(item) { mutableStateOf(item?.optString("disciplina") ?: "") }
    var date by remember(item) { mutableStateOf(item?.optString("inicio") ?: today()) }
    var hours by remember(item) { mutableStateOf(item?.optString("horas") ?: "0") }
    var note by remember(item) { mutableStateOf(item?.optString("anotacao") ?: "") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (study) "Registrar estudo" else "Item da faculdade") }, text = {
        Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!study) {
                OutlinedTextField(name, { name = it }, label = { Text("Título") }, modifier = Modifier.fillMaxWidth())
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Prova", "Trabalho", "Anotacao").forEach { choice ->
                        FilterChip(selected = kind == choice, onClick = { kind = choice }, label = { Text(choice) })
                    }
                }
            }
            OutlinedTextField(subject, { subject = it }, label = { Text("Matéria") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(date, { date = it }, label = { Text("Data (AAAA-MM-DD)") }, modifier = Modifier.fillMaxWidth())
            if (study) OutlinedTextField(hours, { hours = it }, label = { Text("Tempo em horas") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(note, { note = it }, label = { Text("Anotações") }, modifier = Modifier.fillMaxWidth())
            if (onDelete != null) TextButton(onClick = onDelete) { Text("Excluir", color = Negative) }
        }
    }, confirmButton = { TextButton(onClick = {
        if ((study && subject.isNotBlank() || !study && name.isNotBlank()) && validIsoDate(date) &&
            (!study || numberInput(hours)?.let { it > 0 } == true)) {
            onSave(JSONObject().put("nome", if (study) subject.trim() else name.trim()).put("tipo", kind)
                .put("disciplina", subject.trim()).put("inicio", date).put("horas", hours.trim())
                .put("anotacao", note.trim()).put("status", if (study) "concluido" else item?.optString("status") ?: "ativo"))
        }
    }) { Text("Salvar") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}
