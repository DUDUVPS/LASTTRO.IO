package br.app.lasttro

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale

@Composable
fun GoalsScreen(data: JSONObject, valuesVisible: Boolean, newGoalRequest: Int,
                onGoalRequestConsumed: () -> Unit, onMutation: MutationActions) {
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(newGoalRequest) {
        if (newGoalRequest > 0) { editing = null; open = true; onGoalRequestConsumed() }
    }
    val goals = data.array("metas")
    Spacer(Modifier.height(8.dp))
    if (goals.isEmpty()) EmptyState("Nenhuma meta cadastrada.")
    goals.forEach { goal ->
        val target = goal.optDouble("target")
        val current = goal.optDouble("atual")
        val isMoney = goal.optString("tipo").let { it.isBlank() || it == "dinheiro" }
        val unit = goal.optString("unidade").ifBlank { "unidades" }
        val amount: (Double) -> String = { value -> if (isMoney) { if (valuesVisible) money(value) else "R$ ••••" }
            else "${NumberFormat.getNumberInstance(Locale.forLanguageTag("pt-BR")).format(value)} $unit" }
        val percent = if (target > 0) (current / target * 100).toInt().coerceIn(0, 100) else 0
        InfoPanel(Modifier.clickable { editing = goal; open = true }) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(goal.optString("nome"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f), maxLines = 2)
                    Text("$percent%", color = Accent, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                if (goal.optString("deadline").isNotBlank()) Text(goal.optString("deadline"), color = Muted, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(12.dp))
                ProgressTrack(if (target > 0) (current / target).toFloat() else 0f)
                Spacer(Modifier.height(6.dp))
                Text("${amount(current)} de ${amount(target)}", color = Muted, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                Text(if (current >= target && target > 0) "Meta concluída" else "Faltam ${amount((target - current).coerceAtLeast(0.0))}",
                    color = if (current >= target && target > 0) Positive else MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(10.dp))
    }
    if (open) GoalDialog(editing, onDismiss = { open = false }, onSave = { body ->
        onMutation.confirm(if (editing == null) "POST" else "PUT",
            if (editing == null) "/api/metas" else "/api/metas/${editing!!.optString("id")}", body) { saved -> if (saved) open = false }
    }, onDelete = editing?.let { goal -> {
        onMutation.confirm("DELETE", "/api/metas/${goal.optString("id")}", null) { deleted -> if (deleted) open = false }
    } })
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
    var customUnit by remember(goal) { mutableStateOf(unit !in listOf("R$", "itens", "horas", "dias", "vezes", "km", "kg", "%")) }
    var formError by remember(goal) { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (goal == null) "Nova meta" else "Editar meta") }, text = {
        Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Objetivo") }, modifier = Modifier.fillMaxWidth())
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("dinheiro", "habito", "tarefa", "estudo", "outro").forEach { item ->
                    FilterChip(selected = kind == item, onClick = { kind = item; unit = when (item) { "dinheiro" -> "R$"; "estudo" -> "horas"; else -> "itens" }; customUnit = false }, label = { Text(item) })
                }
            }
            NumericField(target, { target = it }, "Alvo")
            NumericField(current, { current = it }, "Atual")
            OptionField("Unidade", if (customUnit) "Outra unidade" else unit,
                listOf("R$", "itens", "horas", "dias", "vezes", "km", "kg", "%", "Outra unidade")) { choice ->
                customUnit = choice == "Outra unidade"
                unit = if (customUnit) "" else choice
            }
            if (customUnit) OutlinedTextField(unit, { unit = it }, label = { Text("Nome da unidade") }, modifier = Modifier.fillMaxWidth())
            DateField("Prazo", deadline) { deadline = it }
            OutlinedTextField(description, { description = it }, label = { Text("Descrição") }, modifier = Modifier.fillMaxWidth())
            formError?.let { Text(it, color = Negative, style = MaterialTheme.typography.bodySmall) }
            if (onDelete != null) TextButton(onClick = onDelete) { Text("Excluir meta", color = Negative) }
        }
    }, confirmButton = { TextButton(onClick = {
        formError = when {
            name.isBlank() -> "Informe o objetivo da meta."
            numberInput(target)?.let { it > 0 } != true -> "Informe um alvo maior que zero."
            numberInput(current)?.let { it >= 0 } != true -> "Informe um valor atual válido."
            unit.isBlank() -> "Selecione ou informe uma unidade."
            deadline.isNotBlank() && !validIsoDate(deadline) -> "Selecione uma data de prazo válida."
            else -> null
        }
        if (formError == null) {
            onSave(JSONObject().put("nome", name.trim()).put("tipo", kind).put("target", target.trim())
                .put("atual", current.trim()).put("unidade", unit.trim()).put("deadline", deadline.trim())
                .put("descricao", description.trim()))
        }
    }) { Text("Salvar") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}
