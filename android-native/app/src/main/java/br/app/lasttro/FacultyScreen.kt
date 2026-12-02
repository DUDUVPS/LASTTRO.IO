package br.app.lasttro

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject

private val facultyColumns = listOf("ativo" to "Pendente", "andamento" to "Em andamento", "concluido" to "Concluído")

@Composable
fun FacultyScreen(data: JSONObject, newFacultyRequest: Int, onFacultyRequestConsumed: () -> Unit,
                  onMutation: MutationActions) {
    val works = data.array("trabalhos")
    val tasks = works.filter { it.optString("tipo") != "Estudo" }
    val subjects = works.map { it.optString("disciplina").trim() }.filter { it.isNotBlank() }.distinct().sorted()
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(newFacultyRequest) {
        if (newFacultyRequest > 0) { editing = null; open = true; onFacultyRequestConsumed() }
    }
    PageTitle("Faculdade")
    Text("${tasks.count { it.optString("status") == "concluido" }} de ${tasks.size} ${if (tasks.size == 1) "concluído" else "concluídos"}",
        color = Muted, style = MaterialTheme.typography.bodySmall)
    Spacer(Modifier.height(12.dp))
    val boardScroll = rememberScrollState()
    val density = LocalDensity.current
    val firstWithItems = facultyColumns.indexOfFirst { (status, _) -> tasks.any { it.optString("status") == status } }
    LaunchedEffect(boardScroll.maxValue, firstWithItems) {
        if (boardScroll.maxValue > 0 && firstWithItems > 0)
            boardScroll.scrollTo(with(density) { (292.dp * firstWithItems).roundToPx() })
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(boardScroll), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        facultyColumns.forEachIndexed { index, (status, title) ->
            val columnItems = tasks.filter {
                val current = it.optString("status")
                current == status || status == "ativo" && current !in facultyColumns.map { pair -> pair.first }
            }.sortedBy { it.optString("inicio") }
            Column(Modifier.width(280.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(columnItems.size.toString(), color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                if (columnItems.isEmpty()) EmptyState("Nenhum item.")
                columnItems.forEach { item ->
                    Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                            .pointerInput(item.optString("id"), status) {
                                var distance = 0f
                                detectHorizontalDragGestures(onDragStart = { distance = 0f }, onDragEnd = {
                                    val target = when {
                                        distance > 80f && index > 0 -> facultyColumns[index - 1].first
                                        distance < -80f && index < facultyColumns.lastIndex -> facultyColumns[index + 1].first
                                        else -> null
                                    }
                                    if (target != null) onMutation("PUT", "/api/trabalhos/${item.optString("id")}", JSONObject().put("status", target))
                                }, onHorizontalDrag = { change, amount -> change.consume(); distance += amount })
                            }
                            .clickable { editing = item; open = true }) {
                        Column(Modifier.padding(12.dp)) {
                            Text(item.optString("nome").ifBlank { "Sem título" }, fontWeight = FontWeight.SemiBold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(6.dp))
                            Text(listOf(item.optString("tipo"), item.optString("disciplina"), friendlyDate(item.optString("inicio")))
                                .filter { it.isNotBlank() }.joinToString(" · "), color = Muted,
                                style = MaterialTheme.typography.bodySmall, maxLines = 2)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically) {
                                if (index > 0) IconButton(onClick = {
                                    onMutation("PUT", "/api/trabalhos/${item.optString("id")}", JSONObject().put("status", facultyColumns[index - 1].first))
                                }) { Icon(Icons.Default.ChevronLeft, contentDescription = "Mover para ${facultyColumns[index - 1].second}") }
                                else Spacer(Modifier.size(48.dp))
                                TextButton(onClick = { editing = item; open = true }) { Text("Editar") }
                                if (index < facultyColumns.lastIndex) IconButton(onClick = {
                                    onMutation("PUT", "/api/trabalhos/${item.optString("id")}", JSONObject().put("status", facultyColumns[index + 1].first))
                                }) { Icon(Icons.Default.ChevronRight, contentDescription = "Mover para ${facultyColumns[index + 1].second}") }
                                else Spacer(Modifier.size(48.dp))
                            }
                        }
                    }
                }
            }
        }
    }
    if (open) FacultyDialog(editing, subjects, onDismiss = { open = false }, onSave = { body ->
        onMutation.confirm(if (editing == null) "POST" else "PUT",
            if (editing == null) "/api/trabalhos" else "/api/trabalhos/${editing!!.optString("id")}", body) { saved -> if (saved) open = false }
    }, onDelete = editing?.let { item -> {
        onMutation.confirm("DELETE", "/api/trabalhos/${item.optString("id")}", null) { deleted -> if (deleted) open = false }
    } })
}

@Composable
private fun FacultyDialog(item: JSONObject?, subjects: List<String>, onDismiss: () -> Unit,
                          onSave: (JSONObject) -> Unit, onDelete: (() -> Unit)?) {
    var name by remember(item) { mutableStateOf(item?.optString("nome") ?: "") }
    var kind by remember(item) { mutableStateOf(item?.optString("tipo") ?: "Trabalho") }
    var subject by remember(item) { mutableStateOf(item?.optString("disciplina") ?: "") }
    var date by remember(item) { mutableStateOf(item?.optString("inicio") ?: today()) }
    var note by remember(item) { mutableStateOf(item?.optString("anotacao") ?: "") }
    var newSubject by remember(item) { mutableStateOf(false) }
    var formError by remember(item) { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (item == null) "Novo item" else "Editar item") }, text = {
        Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Título") }, modifier = Modifier.fillMaxWidth())
            OptionField("Tipo", kind, listOf("Prova", "Trabalho", "Anotacao", kind).filter { it.isNotBlank() }) { kind = it }
            OptionField("Matéria", if (newSubject) "Nova matéria" else subject, subjects + "Nova matéria") { choice ->
                newSubject = choice == "Nova matéria"
                subject = if (newSubject) "" else choice
            }
            if (newSubject) OutlinedTextField(subject, { subject = it }, label = { Text("Nome da matéria") }, modifier = Modifier.fillMaxWidth())
            DateField("Data", date) { date = it }
            OutlinedTextField(note, { note = it }, label = { Text("Anotações") }, modifier = Modifier.fillMaxWidth())
            formError?.let { Text(it, color = Negative, style = MaterialTheme.typography.bodySmall) }
            if (onDelete != null) TextButton(onClick = onDelete) { Text("Excluir", color = Negative) }
        }
    }, confirmButton = { TextButton(onClick = {
        formError = when {
            name.isBlank() -> "Informe o título."
            subject.isBlank() -> "Selecione ou informe a matéria."
            !validIsoDate(date) -> "Selecione uma data válida."
            else -> null
        }
        if (formError == null) {
            onSave(JSONObject().put("nome", name.trim()).put("tipo", kind)
                .put("disciplina", subject.trim()).put("inicio", date)
                .put("anotacao", note.trim()).put("status", item?.optString("status") ?: "ativo"))
        }
    }) { Text("Salvar") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}
