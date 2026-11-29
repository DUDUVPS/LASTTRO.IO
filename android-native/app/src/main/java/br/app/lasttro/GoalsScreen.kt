package br.app.lasttro

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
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
fun GoalsScreen(data: JSONObject, onMutation: (String, String, JSONObject?) -> Unit) {
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var open by remember { mutableStateOf(false) }
    val goals = data.array("metas")
    PageTitle("Metas") { IconButton(onClick = { editing = null; open = true }) { Icon(Icons.Default.Add, contentDescription = "Nova meta") } }
    if (goals.isEmpty()) EmptyState("Nenhuma meta cadastrada.")
    goals.forEach { goal ->
        val target = goal.optDouble("target")
        val current = goal.optDouble("atual")
        TextButton(onClick = { editing = goal; open = true }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
            InfoPanel {
                Text(goal.optString("nome"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("${goal.optString("tipo")} · ${goal.optString("deadline")}", color = Muted, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(progress = { if (target > 0) (current / target).toFloat().coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Text(if (goal.optString("tipo") == "dinheiro") "${money(current)} / ${money(target)}" else "$current / $target ${goal.optString("unidade")}", color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(10.dp))
    }
    if (open) GoalDialog(editing, onDismiss = { open = false }, onSave = { body ->
        onMutation(if (editing == null) "POST" else "PUT", if (editing == null) "/api/metas" else "/api/metas/${editing!!.optString("id")}", body)
        open = false
    }, onDelete = editing?.let { goal -> { onMutation("DELETE", "/api/metas/${goal.optString("id")}", null); open = false } })
}

@Composable
private fun GoalDialog(goal: JSONObject?, onDismiss: () -> Unit, onSave: (JSONObject) -> Unit, onDelete: (() -> Unit)?) {
    var name by remember(goal) { mutableStateOf(goal?.optString("nome") ?: "") }
    var kind by remember(goal) { mutableStateOf(goal?.optString("tipo") ?: "dinheiro") }
    var target by remember(goal) { mutableStateOf(goal?.optString("target") ?: "") }
    var current by remember(goal) { mutableStateOf(goal?.optString("atual") ?: "0") }
    var unit by remember(goal) { mutableStateOf(goal?.optString("unidade") ?: "R$") }
    var deadline by remember(goal) { mutableStateOf(goal?.optString("deadline") ?: "") }
    var description by remember(goal) { mutableStateOf(goal?.optString("descricao") ?: "") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (goal == null) "Nova meta" else "Editar meta") }, text = {
        Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Objetivo") }, modifier = Modifier.fillMaxWidth())
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("dinheiro", "habito", "tarefa", "estudo", "outro").forEach { item ->
                    FilterChip(selected = kind == item, onClick = { kind = item; unit = when (item) { "dinheiro" -> "R$"; "estudo" -> "horas"; else -> "itens" } }, label = { Text(item) })
                }
            }
            OutlinedTextField(target, { target = it }, label = { Text("Alvo") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(current, { current = it }, label = { Text("Atual") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(unit, { unit = it }, label = { Text("Unidade") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(deadline, { deadline = it }, label = { Text("Prazo") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(description, { description = it }, label = { Text("Descrição") }, modifier = Modifier.fillMaxWidth())
            if (onDelete != null) TextButton(onClick = onDelete) { Text("Excluir meta", color = Negative) }
        }
    }, confirmButton = { TextButton(onClick = {
        if (name.isNotBlank() && numberInput(target)?.let { it > 0 } == true &&
            numberInput(current)?.let { it >= 0 } == true) {
            onSave(JSONObject().put("nome", name.trim()).put("tipo", kind).put("target", target.trim())
                .put("atual", current.trim()).put("unidade", unit.trim()).put("deadline", deadline.trim())
                .put("descricao", description.trim()))
        }
    }) { Text("Salvar") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}
