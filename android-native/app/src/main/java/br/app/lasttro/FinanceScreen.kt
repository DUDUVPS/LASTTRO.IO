package br.app.lasttro

import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun FinanceScreen(data: JSONObject, valuesVisible: Boolean, tab: String, onTab: (String) -> Unit, newTransactionRequest: Int,
                  onTransactionRequestConsumed: () -> Unit,
                  newBankRequest: Int, onBankRequestConsumed: () -> Unit,
                  newInvestmentRequest: Int, onInvestmentRequestConsumed: () -> Unit,
                  onMutation: MutationActions,
                  onExportStatement: (String, JSONObject) -> Unit) {
    val tabs = listOf("Resumo", "Conta", "Movimentações", "Investimentos", "Lasttro Bank", "Extrato")
    LaunchedEffect(tab) { if (tab !in tabs) onTab("Resumo") }
    val selectedTab = tab.takeIf { it in tabs } ?: "Resumo"
    val month = currentMonth()
    val show: (Double) -> String = { if (valuesVisible) money(it) else "R$ ••••" }
    SubTabs(tabs, selectedTab, onTab)
    when (selectedTab) {
        "Resumo" -> FinanceSummaryView(data, month, show, onTab)
        "Movimentações" -> TransactionsView(data, month, show, newTransactionRequest, onTransactionRequestConsumed, onMutation)
        "Conta" -> AccountsView(data, show, newBankRequest, onBankRequestConsumed, onMutation)
        "Investimentos" -> InvestmentsView(data, show, valuesVisible, newInvestmentRequest, onInvestmentRequestConsumed, onMutation)
        "Lasttro Bank" -> LasttroBankView(data, show, onMutation)
        "Extrato" -> StatementView(data, month, show, onExportStatement)
    }
}

@Composable
private fun FinanceSummaryView(data: JSONObject, month: String, show: (Double) -> String, onTab: (String) -> Unit) {
    var filter by remember { mutableStateOf("Todos") }
    val transactions = data.array("transacoes").filter { it.optString("data").startsWith(month) }
    val accounts = data.array("contasCartoes").associateBy { it.optString("id") }
    val filtered = transactions.filter {
        filter == "Todos" || (filter == "Entradas" && it.optString("tipo") == "entrada") ||
            (filter == "Saídas" && it.optString("tipo") == "saida") ||
            (filter == "Transferências" && it.optString("tipo") == "transferencia")
    }
    InfoPanel {
        PageTitle("Lançamentos") { TextButton(onClick = { onTab("Movimentações") }) { Text("Ver todos") } }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Todos", "Entradas", "Saídas", "Transferências").forEach { choice ->
                FilterChip(selected = filter == choice, onClick = { filter = choice }, label = { Text(choice) })
            }
        }
        Spacer(Modifier.height(8.dp))
        if (filtered.isEmpty()) EmptyState("Nenhum lançamento neste mês.")
        filtered.sortedByDescending { it.optString("data") }.take(5).forEach { item ->
            val type = item.optString("tipo")
            val isTransfer = type == "transferencia"
            val amount = if (type in listOf("transferencia", "pagamento_fatura"))
                item.optLong("amountCents") / 100.0 else kotlin.math.abs(item.optDouble("val"))
            val detail = if (isTransfer) {
                val source = accounts[item.optString("contaId")]?.optString("nome").orEmpty().ifBlank { "Origem" }
                val target = accounts[item.optString("toAccountId")]?.optString("nome").orEmpty().ifBlank { "Destino" }
                "$source → $target · ${friendlyDate(item.optString("data"))}"
            } else "${item.optString("cat")} · ${friendlyDate(item.optString("data"))}"
            if (isTransfer) {
                TransferListRow(item.optString("nome").ifBlank { "Transferência" }, detail, show(amount))
            } else SimpleRow(item.optString("nome"), detail, show(amount),
                when (type) { "entrada" -> Positive; "saida" -> Negative; else -> Muted })
        }
    }
    Spacer(Modifier.height(14.dp))
    InfoPanel {
        PageTitle("Seu dinheiro")
        SimpleRow("Contas e cartões", "Saldo, limite e faturas", "Abrir")
        TextButton(onClick = { onTab("Conta") }, modifier = Modifier.fillMaxWidth()) { Text("Ver contas e cartões") }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        TextButton(onClick = { onTab("Investimentos") }, modifier = Modifier.fillMaxWidth()) { Text("Ver investimentos") }
        TextButton(onClick = { onTab("Lasttro Bank") }, modifier = Modifier.fillMaxWidth()) { Text("Abrir Lasttro Bank") }
        TextButton(onClick = { onTab("Extrato") }, modifier = Modifier.fillMaxWidth()) { Text("Ver extrato do mês") }
    }
}

@Composable
private fun TransactionsView(data: JSONObject, month: String, show: (Double) -> String, newTransactionRequest: Int,
                             onTransactionRequestConsumed: () -> Unit,
                             onMutation: MutationActions) {
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var duplicate by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    var transfer by remember { mutableStateOf(false) }
    LaunchedEffect(newTransactionRequest) {
        if (newTransactionRequest > 0) {
            editing = null; duplicate = false; transfer = false; open = true
            onTransactionRequestConsumed()
        }
    }
    val transactions = data.array("transacoes").filter { it.optString("data").startsWith(month) }
    val accounts = data.array("contasCartoes").associateBy { it.optString("id") }
    PageTitle("${transactions.size} lançamentos · ${monthLabel(month)}")
    OutlinedButton(onClick = { editing = null; transfer = true; open = true }, modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, Transfer),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Transfer)) {
        Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Transferir entre contas")
    }
    Spacer(Modifier.height(8.dp))
    val income = transactions.filter { it.optString("tipo") == "entrada" }.sumOf { it.optDouble("val") }
    val expenses = transactions.filter { it.optString("tipo") == "saida" }.sumOf { -it.optDouble("val") }
    InfoPanel {
        SimpleRow("Entradas", "", show(income), Positive)
        SimpleRow("Saídas", "", show(expenses), Negative)
        SimpleRow("Resultado", "", show(income - expenses))
    }
    Spacer(Modifier.height(10.dp))
    if (transactions.isEmpty()) EmptyState("Nenhum lançamento neste mês.")
    transactions.forEach { item ->
        val type = item.optString("tipo")
        val editable = type != "pagamento_fatura"
        val transferItem = type == "transferencia"
        val special = transferItem || !editable
        val amount = if (special) item.optLong("amountCents") / 100.0 else item.optDouble("val")
        val detail = if (transferItem) {
            val source = accounts[item.optString("contaId")]?.optString("nome").orEmpty().ifBlank { "Origem" }
            val target = accounts[item.optString("toAccountId")]?.optString("nome").orEmpty().ifBlank { "Destino" }
            "$source → $target · ${friendlyDate(item.optString("data"))}"
        } else "${item.optString("cat")} · ${friendlyDate(item.optString("data"))}${if (item.optBoolean("recorrente")) " · Recorrente" else ""}"
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(enabled = editable) {
            editing = item; duplicate = false; transfer = transferItem; open = true
        }, verticalAlignment = Alignment.CenterVertically) {
            if (transferItem) {
                val tint = Transfer
                Box(Modifier.size(36.dp).background(tint.copy(alpha = 0.14f), RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.SwapHoriz, contentDescription = "Transferência entre contas", tint = tint,
                        modifier = Modifier.size(19.dp))
                }
            }
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(item.optString("nome").ifBlank { if (transferItem) "Transferência" else "Lançamento" },
                    modifier = if (transferItem) Modifier.padding(start = 10.dp) else Modifier,
                    color = if (transferItem) Transfer else Balance,
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, modifier = if (transferItem) Modifier.padding(start = 10.dp) else Modifier,
                    color = Muted, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(show(amount), color = if (transferItem) Transfer else if (special) Muted else if (amount >= 0) Positive else Negative,
                style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            if (editable) IconButton(onClick = { editing = item; duplicate = true; transfer = transferItem; open = true }) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Copiar lançamento", tint = Accent,
                    modifier = Modifier.size(19.dp))
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
    if (open) TransactionDialog(editing, data.array("contasCartoes"), transfer, duplicate, onDismiss = { open = false }, onSave = { body ->
        onMutation.confirm(if (editing == null || duplicate) "POST" else "PUT",
            if (editing == null || duplicate) "/api/transacoes" else "/api/transacoes/${editing!!.optString("id")}", body) { saved ->
            if (saved) open = false
        }
    }, onDelete = editing?.takeIf { !duplicate }?.let { item ->
        { onMutation.confirm("DELETE", "/api/transacoes/${item.optString("id")}", null) { deleted -> if (deleted) open = false } }
    })
}

@Composable
private fun TransferListRow(title: String, detail: String, amount: String) {
    val tint = Transfer
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.SwapHoriz, contentDescription = "Transferência entre contas", tint = tint,
            modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f).padding(start = 10.dp, end = 8.dp)) {
            Text(title, color = tint, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        Text(amount, color = tint, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TransactionDialog(
    item: JSONObject?, accounts: List<JSONObject>, transfer: Boolean, duplicate: Boolean, onDismiss: () -> Unit,
    onSave: (JSONObject) -> Unit, onDelete: (() -> Unit)?
) {
    var name by remember(item) { mutableStateOf(item?.optString("nome") ?: "") }
    var value by remember(item) { mutableStateOf(item?.let {
        String.format(java.util.Locale.US, "%.2f", if (it.optString("tipo") == "transferencia") it.optLong("amountCents") / 100.0 else kotlin.math.abs(it.optDouble("val")))
    } ?: "") }
    var category by remember(item) { mutableStateOf(item?.optString("cat") ?: "") }
    var date by remember(item, duplicate) { mutableStateOf(if (duplicate) today() else item?.optString("data") ?: today()) }
    var type by remember(item) { mutableStateOf(item?.optString("tipo")?.takeIf { it in listOf("entrada", "saida") } ?: "saida") }
    var payment by remember(item) { mutableStateOf(item?.optString("formaPagamento")?.takeIf { it == "credito" } ?: "debito") }
    var accountId by remember(item) { mutableStateOf(item?.optString(if (payment == "credito") "cartaoId" else "contaId") ?: "") }
    var installments by remember(item) { mutableStateOf(item?.optInt("parcelas", 1)?.toString() ?: "1") }
    var recurring by remember(item) { mutableStateOf(item?.optBoolean("recorrente") ?: false) }
    var targetId by remember(item) { mutableStateOf(item?.optString("toAccountId") ?: "") }
    var quickEntry by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }
    var customCategory by remember(item) { mutableStateOf(item?.optString("cat")?.takeIf {
        it.isNotBlank() && it !in listOf("Salario", "Freela", "Renda extra", "Reembolso", "Outros", "Alimentacao", "Transporte", "Saude", "Educacao", "Lazer", "Pessoal")
    } != null) }
    val quick = parseQuickEntry(quickEntry)
    val choices = accounts.filter { it.optString("tipo") == if (payment == "credito") "cartao" else "conta" }
    LaunchedEffect(payment, choices.size) { if (accountId.isBlank() && choices.size == 1) accountId = choices.first().optString("id") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(if (duplicate) "Copiar lançamento" else if (item == null) "Novo lançamento" else "Editar lançamento",
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "Fechar editor") }
            }
            if (!transfer && item == null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = type == "saida", onClick = { type = "saida" }, label = { Text("Saída") })
                    FilterChip(selected = type == "entrada", onClick = {
                        type = "entrada"
                        if (payment == "credito") { payment = "debito"; accountId = "" }
                    }, label = { Text("Entrada") })
                }
                Text("DESCREVA E INFORME O VALOR", color = Muted, style = MaterialTheme.typography.labelMedium)
                OutlinedTextField(quickEntry, { quickEntry = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("Ex.: mercado 45 ontem") })
                if (quick != null) {
                    Text("${quick.name} · ${quick.category} · ${money(quick.amount)} · ${quick.date}",
                        color = Accent, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        name = quick.name; value = quick.amount.toString(); category = quick.category; date = quick.date; customCategory = false
                        formError = null
                    }) { Text("Usar sugestão") }
                }
            } else if (!transfer) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = type == "saida", onClick = { type = "saida" }, label = { Text("Saída") })
                FilterChip(selected = type == "entrada", onClick = { type = "entrada"; payment = "debito"; accountId = "" }, label = { Text("Entrada") })
            }
            OutlinedTextField(name, { name = it }, label = { Text("Descrição") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            NumericField(value, { value = it }, "Valor (R$)")
            if (!transfer) {
                val suggestions = if (type == "entrada") listOf("Salario" to "Salário", "Freela" to "Freela", "Renda extra" to "Renda extra", "Reembolso" to "Reembolso", "Outros" to "Outros")
                    else listOf("Alimentacao" to "Alimentação", "Transporte" to "Transporte", "Saude" to "Saúde", "Educacao" to "Educação", "Lazer" to "Lazer", "Pessoal" to "Pessoal", "Outros" to "Outros")
                OptionField("Categoria", if (customCategory) "Outra categoria" else suggestions.firstOrNull { it.first == category }?.second ?: "",
                    suggestions.map { it.second } + "Outra categoria") { choice ->
                    val match = suggestions.firstOrNull { it.second == choice }
                    customCategory = match == null
                    category = match?.first ?: ""
                }
                if (customCategory) OutlinedTextField(category, { category = it }, label = { Text("Nome da categoria") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            DateField("Data", date) { date = it }
            if (!transfer && type == "saida") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = payment == "debito", onClick = { payment = "debito"; accountId = "" }, label = { Text("Débito") })
                FilterChip(selected = payment == "credito", onClick = { payment = "credito"; accountId = "" }, label = { Text("Crédito") })
            }
            ChoiceMenu(if (transfer) "Conta de origem" else if (payment == "credito") "Cartão" else "Conta",
                if (transfer) accounts.filter { it.optString("tipo") == "conta" } else choices, accountId) { accountId = it }
            if (transfer) ChoiceMenu("Conta de destino", accounts.filter { it.optString("tipo") == "conta" && it.optString("id") != accountId }, targetId) { targetId = it }
            if (!transfer && payment == "credito" && type == "saida")
                NumericField(installments, { installments = it }, "Parcelas", integer = true)
            if (!transfer) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("Recorrente")
                Switch(checked = recurring, onCheckedChange = { recurring = it })
            }
            if (formError != null) Text(formError!!, color = Negative, style = MaterialTheme.typography.bodySmall)
            Button(onClick = {
                formError = when {
                    name.isBlank() -> "Informe uma descrição."
                    moneyInputCents(value)?.let { it > 0 } != true -> "Informe um valor maior que zero, com até duas casas decimais."
                    !transfer && category.isBlank() -> "Escolha ou escreva uma categoria."
                    !validIsoDate(date) -> "Informe uma data válida no formato AAAA-MM-DD."
                    accountId.isBlank() -> "Selecione a conta ou o cartão usado."
                    transfer && (targetId.isBlank() || targetId == accountId) -> "Selecione outra conta de destino."
                    payment == "credito" && installments.toIntOrNull()?.let { it in 1..120 } != true -> "Informe de 1 a 120 parcelas."
                    else -> null
                }
                if (formError == null) {
                    val body = JSONObject().put("nome", name.trim()).put("val", value.trim()).put("cat", category.trim())
                        .put("data", date).put("tipo", if (transfer) "transferencia" else type)
                        .put("formaPagamento", if (transfer) "transferencia" else payment)
                        .put(if (!transfer && payment == "credito") "cartaoId" else "contaId", accountId)
                        .put("parcelas", installments.toIntOrNull() ?: 1).put("recorrente", recurring)
                    if (transfer) body.put("toAccountId", targetId)
                    onSave(body)
                }
            }, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("Salvar lançamento") }
            if (onDelete != null) TextButton(onClick = onDelete) { Text("Excluir lançamento", color = Negative) }
            Spacer(Modifier.height(8.dp))
        }
    }
}

private data class QuickEntry(val name: String, val amount: Double, val category: String, val date: String)

private fun parseQuickEntry(input: String): QuickEntry? {
    val amountMatch = Regex("(?:^|\\s)(\\d{1,7}(?:[.,]\\d{1,2})?)(?=\\s|$)").find(input) ?: return null
    val cents = moneyInputCents(amountMatch.groupValues[1])?.takeIf { it > 0 } ?: return null
    val name = input.removeRange(amountMatch.range).replace(Regex("\\b(hoje|ontem)\\b", RegexOption.IGNORE_CASE), " ").trim()
    if (name.isBlank()) return null
    val lower = name.lowercase(Locale("pt", "BR"))
    val category = when {
        listOf("mercado", "feira", "restaurante", "lanche").any { it in lower } -> "Alimentacao"
        listOf("uber", "ônibus", "onibus", "gasolina", "transporte").any { it in lower } -> "Transporte"
        listOf("farmácia", "farmacia", "consulta").any { it in lower } -> "Saude"
        listOf("salário", "salario").any { it in lower } -> "Salario"
        "freela" in lower -> "Freela"
        else -> "Outros"
    }
    val day = Calendar.getInstance().apply { if (Regex("\\bontem\\b", RegexOption.IGNORE_CASE).containsMatchIn(input)) add(Calendar.DAY_OF_MONTH, -1) }
    val date = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(day.time)
    return QuickEntry(name, cents / 100.0, category, date)
}

@Composable
internal fun ChoiceMenu(label: String, choices: List<JSONObject>, selectedId: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val title = choices.find { it.optString("id") == selectedId }?.let { "${it.optString("nome")} · ${it.optString("bandeira")}" } ?: "Selecionar $label"
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) { Text(title) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { choice ->
                DropdownMenuItem(text = { Text("${choice.optString("nome")} · ${choice.optString("bandeira")}") }, onClick = {
                    onSelect(choice.optString("id")); expanded = false
                })
            }
        }
    }
}

@Composable
private fun AccountsView(data: JSONObject, show: (Double) -> String, newBankRequest: Int,
                         onBankRequestConsumed: () -> Unit, onMutation: MutationActions) {
    var addBank by remember { mutableStateOf(false) }
    LaunchedEffect(newBankRequest) {
        if (newBankRequest > 0) { addBank = true; onBankRequestConsumed() }
    }
    var editingGroup by remember { mutableStateOf<List<JSONObject>?>(null) }
    var paying by remember { mutableStateOf<JSONObject?>(null) }
    val accounts = data.array("contasCartoes")
    val groups = accounts.groupBy { it.optString("groupId").ifBlank { it.optString("id") } }
    val invoices = data.array("faturas")
    PageTitle("Bancos e cartões")
    if (groups.isEmpty()) EmptyState("Nenhuma conta cadastrada.")
    groups.forEach { (_, group) ->
        val debit = group.find { it.optString("tipo") == "conta" }
        val credit = group.find { it.optString("tipo") == "cartao" }
        InfoPanel {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text((debit ?: credit)?.optString("nome") ?: "Banco", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (debit != null) TextButton(onClick = { editingGroup = group }) { Text("Editar") }
            }
            Text((debit ?: credit)?.optString("bandeira") ?: "", color = Muted, style = MaterialTheme.typography.bodySmall)
            debit?.let { SimpleRow("Débito", "Saldo", show(it.optDouble("saldo"))) }
            credit?.let {
                val cardId = it.optString("id")
                val cardInvoices = invoices.filter { invoice -> invoice.optString("cardId") == cardId }
                val open = cardInvoices.sumOf { invoice -> invoice.optLong("openCents") } / 100.0
                val manual = it.optDouble("parceladoTotal")
                val count = it.optInt("parcelas")
                val paid = it.optInt("parcelasPagas")
                val remaining = if (count > 0) manual * (count - paid) / count else 0.0
                SimpleRow("Crédito em aberto", "Limite ${show(it.optDouble("limite"))}", show(it.optDouble("usado") + open + remaining))
                if (manual > 0) Text("Parcelado anterior: $paid/$count pagas · ${show(remaining)} restante", color = Muted, style = MaterialTheme.typography.bodySmall)
                cardInvoices.filter { invoice -> invoice.optLong("totalCents") > 0 }.forEach { invoice ->
                    val due = invoice.optString("dueDate")
                    val amount = invoice.optLong("openCents") / 100.0
                    SimpleRow("Fatura ${invoice.optString("month")}", "Vence $due", if (amount > 0) show(amount) else "Paga")
                    if (amount > 0) TextButton(onClick = { paying = invoice }) { Text("Pagar fatura") }
                    invoice.array("items").forEach { purchase ->
                        Text("${purchase.optString("name")} · ${purchase.optInt("installment")}/${purchase.optInt("count")} · ${show(purchase.optLong("amountCents") / 100.0)}", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
    if (addBank) BankDialog(null, null, onDismiss = { addBank = false }, onSave = {
        onMutation.confirm("POST", "/api/bancos", it) { saved -> if (saved) addBank = false }
    })
    editingGroup?.let { group ->
        val debit = group.firstOrNull { it.optString("tipo") == "conta" }
        val card = group.firstOrNull { it.optString("tipo") == "cartao" }
        if (debit != null) BankDialog(debit, card, onDismiss = { editingGroup = null }, onSave = {
            onMutation.confirm("PUT", "/api/bancos/${debit.optString("groupId")}", it) { saved -> if (saved) editingGroup = null }
        })
    }
    paying?.let { invoice -> InvoicePaymentDialog(invoice, accounts.filter { it.optString("tipo") == "conta" },
        onDismiss = { paying = null }, onSave = { body ->
            onMutation.confirm("POST", "/api/faturas/pagar", body) { saved -> if (saved) paying = null }
        }) }
}

@Composable
private fun InvoicePaymentDialog(invoice: JSONObject, accounts: List<JSONObject>, onDismiss: () -> Unit, onSave: (JSONObject) -> Unit) {
    var accountId by remember(invoice) { mutableStateOf("") }
    var amount by remember(invoice) { mutableStateOf(String.format(java.util.Locale.US, "%.2f", invoice.optLong("openCents") / 100.0)) }
    var formError by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Pagar fatura ${invoice.optString("month")}") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Em aberto: ${money(invoice.optLong("openCents") / 100.0)}")
            ChoiceMenu("Conta de débito", accounts, accountId) { accountId = it }
            NumericField(amount, { amount = it }, "Valor do pagamento")
            formError?.let { Text(it, color = Negative, style = MaterialTheme.typography.bodySmall) }
        }
    }, confirmButton = { TextButton(onClick = {
        val cents = moneyInputCents(amount)
        formError = when {
            accountId.isBlank() -> "Selecione uma conta de débito."
            cents == null || cents <= 0 -> "Informe um valor válido maior que zero."
            cents > invoice.optLong("openCents") -> "O valor supera o total em aberto."
            else -> null
        }
        if (formError == null) {
            onSave(JSONObject().put("cardId", invoice.optString("cardId")).put("contaId", accountId)
                .put("month", invoice.optString("month")).put("valor", amount))
        }
    }) { Text("Pagar") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}

@Composable
private fun LasttroBankView(data: JSONObject, show: (Double) -> String, onMutation: MutationActions) {
    val bank = data.optJSONObject("banco") ?: JSONObject()
    var bankAction by remember { mutableStateOf(false) }
    PageTitle("Lasttro Bank") { TextButton(onClick = { bankAction = true }) { Text("Movimentar") } }
    InfoPanel { SimpleRow("Saldo guardado", "", show(bank.optDouble("saldo"))) }
    Spacer(Modifier.height(12.dp))
    PageTitle("Retiradas")
    val withdrawals = bank.array("retiradas")
    if (withdrawals.isEmpty()) EmptyState("Nenhuma retirada registrada.")
    withdrawals.forEach { withdrawal ->
        InfoPanel {
            SimpleRow("Retirada ${withdrawal.optString("data")}", withdrawal.optString("status"), show(withdrawal.optDouble("valor")))
            SimpleRow("Juros", "", show(withdrawal.optDouble("juros")))
            SimpleRow("Total a devolver", "", show(withdrawal.optDouble("totalDevolver")))
            if (withdrawal.optString("status") == "aberto") TextButton(onClick = {
                onMutation("POST", "/api/banco/devolver/${withdrawal.optString("id")}", JSONObject())
            }) { Text("Devolver") }
        }
        Spacer(Modifier.height(8.dp))
    }
    if (bankAction) BankActionDialog(bank.optDouble("saldo"), onDismiss = { bankAction = false }, onSave = { type, amount ->
        onMutation.confirm("POST", if (type == "depositar") "/api/banco/depositar" else "/api/banco/retirar",
            JSONObject().put("valor", amount)) { saved -> if (saved) bankAction = false }
    })
}

@Composable
private fun BankActionDialog(balance: Double, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var action by remember { mutableStateOf("depositar") }
    var amount by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }
    val cents = moneyInputCents(amount)
    val interest = cents?.let { (it * 4 + 50) / 100 } ?: 0
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Lasttro Bank") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = action == "depositar", onClick = { action = "depositar" }, label = { Text("Guardar") })
                FilterChip(selected = action == "retirar", onClick = { action = "retirar" }, label = { Text("Retirar") })
            }
            NumericField(amount, { amount = it }, "Valor (R$)")
            if (action == "retirar" && cents != null) {
                Text("Juros: ${money(interest / 100.0)}", color = Muted)
                Text("Total a devolver: ${money((cents + interest) / 100.0)}", fontWeight = FontWeight.Bold)
                Text("Saldo atual: ${money(balance)}", color = Muted)
            }
            formError?.let { Text(it, color = Negative, style = MaterialTheme.typography.bodySmall) }
        }
    }, confirmButton = { TextButton(onClick = {
        formError = when {
            cents == null || cents <= 0 -> "Informe um valor válido maior que zero."
            action == "retirar" && cents > (balance * 100).toLong() -> "Saldo insuficiente para esta retirada."
            else -> null
        }
        if (formError == null) onSave(action, amount.trim())
    }) { Text("Confirmar") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}

@Composable
private fun BankDialog(account: JSONObject?, card: JSONObject?, onDismiss: () -> Unit, onSave: (JSONObject) -> Unit) {
    var name by remember(account) { mutableStateOf(account?.optString("nome") ?: "") }
    var identification by remember(account) { mutableStateOf(account?.optString("bandeira") ?: "") }
    var balance by remember(account) { mutableStateOf(account?.optString("saldo") ?: "0,00") }
    var hasCredit by remember(card) { mutableStateOf(card != null) }
    var limit by remember(card) { mutableStateOf(card?.optString("limite") ?: "") }
    var used by remember(card) { mutableStateOf(card?.optString("usado") ?: "0,00") }
    var installmentsTotal by remember(card) { mutableStateOf(card?.optString("parceladoTotal") ?: "0,00") }
    var installments by remember(card) { mutableStateOf(card?.optString("parcelas") ?: "0") }
    var paidInstallments by remember(card) { mutableStateOf(card?.optString("parcelasPagas") ?: "0") }
    var due by remember(card) { mutableStateOf(card?.optString("vencimento") ?: "10") }
    var closing by remember(card) { mutableStateOf(card?.optString("fechamento") ?: "3") }
    var formError by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (account == null) "Novo banco" else "Editar banco") }, text = {
        Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Banco", color = Accent, style = MaterialTheme.typography.labelMedium)
            OutlinedTextField(name, { name = it }, label = { Text("Nome do banco") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(identification, { identification = it }, label = { Text("Identificação") }, modifier = Modifier.fillMaxWidth())
            Text("Débito", color = Accent, style = MaterialTheme.typography.labelMedium)
            NumericField(balance, { balance = it }, "Saldo (R$)")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Cartão de crédito")
                Switch(checked = hasCredit, onCheckedChange = { hasCredit = it })
            }
            if (hasCredit) {
                NumericField(limit, { limit = it }, "Limite (R$)")
                NumericField(used, { used = it }, "Fatura atual (R$)")
                NumericField(installmentsTotal, { installmentsTotal = it }, "Total parcelado anterior (R$)")
                if ((moneyInputCents(installmentsTotal) ?: 0) > 0) {
                    NumericField(installments, { installments = it }, "Número de parcelas", integer = true)
                    NumericField(paidInstallments, { paidInstallments = it }, "Parcelas já pagas", integer = true)
                }
                NumericField(due, { due = it }, "Dia do vencimento", integer = true)
                NumericField(closing, { closing = it }, "Dia do fechamento", integer = true)
            }
            formError?.let { Text(it, color = Negative, style = MaterialTheme.typography.bodySmall) }
        }
    }, confirmButton = { TextButton(onClick = {
        val balanceValue = moneyInputCents(balance)
        val limitValue = moneyInputCents(limit)
        val usedValue = moneyInputCents(used)
        val installmentValue = moneyInputCents(installmentsTotal)
        val count = installments.toIntOrNull()
        val paid = paidInstallments.toIntOrNull()
        formError = when {
            name.isBlank() -> "Informe o nome do banco."
            balanceValue == null || balanceValue < 0 -> "Informe um saldo válido."
            hasCredit && (limitValue == null || limitValue <= 0) -> "Informe um limite de crédito maior que zero."
            hasCredit && (usedValue == null || usedValue < 0 || usedValue > (limitValue ?: 0)) -> "A fatura deve estar entre zero e o limite."
            hasCredit && (installmentValue == null || installmentValue < 0) -> "Informe um total parcelado válido."
            hasCredit && (installmentValue ?: 0) > 0 && (count == null || paid == null || count !in 1..120 || paid !in 0..count) -> "Confira a quantidade de parcelas pagas e totais."
            hasCredit && due.toIntOrNull()?.let { it in 1..31 } != true -> "O vencimento deve ser um dia entre 1 e 31."
            hasCredit && closing.toIntOrNull()?.let { it in 1..28 } != true -> "O fechamento deve ser um dia entre 1 e 28."
            else -> null
        }
        if (formError == null) {
            onSave(JSONObject().put("nome", name.trim()).put("identificacao", identification.trim())
                .put("saldo", balance.trim()).put("creditoAtivo", hasCredit).put("limite", limit.trim())
                .put("usado", used.trim()).put("parceladoTotal", installmentsTotal.trim())
                .put("parcelas", count ?: 0).put("parcelasPagas", paid ?: 0)
                .put("vencimento", due.toIntOrNull() ?: 10)
                .put("fechamento", closing.toIntOrNull() ?: 3))
        }
    }) { Text("Salvar") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}

@Composable
private fun investmentColor(type: String): Color {
    val dark = LocalLasttroDarkTheme.current
    return when {
        type.contains("fixa", ignoreCase = true) -> if (dark) Color(0xFF5AC8DD) else Color(0xFF137D96)
        type.contains("fundo", ignoreCase = true) -> if (dark) Color(0xFFAE83F7) else Color(0xFF7843C4)
        type.contains("aç", ignoreCase = true) || type.contains("aco", ignoreCase = true) ->
            if (dark) Color(0xFF56D4A0) else Color(0xFF16825C)
        type.contains("cripto", ignoreCase = true) -> if (dark) Color(0xFFEBC26A) else Color(0xFF966412)
        else -> if (dark) Color(0xFF8FA6E7) else Color(0xFF4565A7)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InvestmentsView(data: JSONObject, show: (Double) -> String, valuesVisible: Boolean, newInvestmentRequest: Int,
                            onInvestmentRequestConsumed: () -> Unit, onMutation: MutationActions) {
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(newInvestmentRequest) {
        if (newInvestmentRequest > 0) { editing = null; open = true; onInvestmentRequestConsumed() }
    }
    val items = data.array("investimentosCarteira")
    val total = items.sumOf { it.optDouble("valor").coerceAtLeast(0.0) }
    val allocation = items.groupBy { it.optString("tipo").ifBlank { "Outros" } }
        .map { (type, positions) -> type to positions.sumOf { it.optDouble("valor").coerceAtLeast(0.0) } }
        .filter { it.second > 0 }.sortedByDescending { it.second }
    Text("CARTEIRA TOTAL", color = Muted, style = MaterialTheme.typography.labelMedium)
    Spacer(Modifier.height(4.dp))
    Text(show(total), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text("${items.size} ${if (items.size == 1) "posição" else "posições"}", color = Muted,
        style = MaterialTheme.typography.bodySmall)
    if (valuesVisible && total > 0) {
        Spacer(Modifier.height(22.dp))
        Text("Distribuição da carteira", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text("Participação por tipo de investimento", color = Muted, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(16.dp))
        val slices = allocation.map { (type, amount) -> amount to investmentColor(type) }
        val trackColor = MaterialTheme.colorScheme.surfaceVariant
        val chart: @Composable () -> Unit = {
            Box(Modifier.size(158.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val strokeWidth = 22.dp.toPx()
                    val inset = strokeWidth / 2f
                    val arcTopLeft = Offset(inset, inset)
                    val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                    drawArc(trackColor, 0f, 360f, false, topLeft = arcTopLeft, size = arcSize,
                        style = Stroke(width = strokeWidth))
                    var start = -90f
                    slices.forEach { (amount, tint) ->
                        val sweep = (amount / total * 360.0).toFloat()
                        drawArc(tint, start, (sweep - 2f).coerceAtLeast(0.5f), false,
                            topLeft = arcTopLeft, size = arcSize, style = Stroke(width = strokeWidth))
                        start += sweep
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${allocation.size}", style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold)
                    Text(if (allocation.size == 1) "tipo" else "tipos", color = Muted,
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        val legend: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                allocation.forEach { (type, amount) ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).background(investmentColor(type), RoundedCornerShape(2.dp)))
                        Text(type, modifier = Modifier.weight(1f).padding(start = 9.dp), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        Text("${(amount / total * 100).roundToInt()}%", color = Muted, style = MaterialTheme.typography.bodySmall)
                        Text(show(amount), modifier = Modifier.padding(start = 12.dp), maxLines = 1,
                            style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= 480.dp) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                chart()
                Box(Modifier.weight(1f)) { legend() }
            } else Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                chart()
                Spacer(Modifier.height(16.dp))
                legend()
            }
        }
    }
    Spacer(Modifier.height(18.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Spacer(Modifier.height(16.dp))
    PageTitle("Posições")
    if (items.isEmpty()) EmptyState("Nenhum investimento cadastrado.")
    items.sortedByDescending { it.optString("data") }.forEach { item ->
        val type = item.optString("tipo").ifBlank { "Outros" }
        val tint = investmentColor(type)
        val share = if (total > 0) (item.optDouble("valor", 0.0) / total * 100).roundToInt().coerceIn(0, 100) else 0
        val icon = when {
            type.contains("fixa", ignoreCase = true) -> Icons.Default.AccountBalance
            type.contains("fundo", ignoreCase = true) -> Icons.Default.PieChart
            type.contains("aç", ignoreCase = true) || type.contains("aco", ignoreCase = true) -> Icons.Default.ShowChart
            type.contains("cripto", ignoreCase = true) -> Icons.Default.AttachMoney
            else -> Icons.Default.MoreHoriz
        }
        Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth().clickable { editing = item; open = true }) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(38.dp).background(tint.copy(alpha = 0.14f), RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                    }
                    Column(Modifier.weight(1f).padding(start = 10.dp, end = 8.dp)) {
                        Text(item.optString("nome"), style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$type · ${friendlyDate(item.optString("data"))}", color = Muted,
                            style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(show(item.optDouble("valor")), color = Balance, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Rendimento ${if (valuesVisible) "${item.optString("rendimento")}%" else "••"}",
                        color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    Text(if (valuesVisible) "$share% da carteira" else "•• da carteira",
                        color = tint, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    if (open) {
        var name by remember(editing) { mutableStateOf(editing?.optString("nome") ?: "") }
        var value by remember(editing) { mutableStateOf(editing?.optString("valor") ?: "") }
        var kind by remember(editing) { mutableStateOf(editing?.optString("tipo") ?: "Renda fixa") }
        var yield by remember(editing) { mutableStateOf(editing?.optString("rendimento") ?: "0") }
        var date by remember(editing) { mutableStateOf(editing?.optString("data") ?: today()) }
        var formError by remember(editing) { mutableStateOf<String?>(null) }
        ModalBottomSheet(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (editing == null) "Novo investimento" else "Editar investimento",
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    IconButton(onClick = { open = false }) { Icon(Icons.Default.Close, contentDescription = "Fechar editor") }
                }
                OutlinedTextField(name, { name = it }, label = { Text("Nome") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OptionField("Tipo", kind, listOf("Renda fixa", "Fundos", "Ações", "Cripto", "Outros", kind).filter { it.isNotBlank() }) { kind = it }
                NumericField(value, { value = it }, "Valor (R$)")
                NumericField(yield, { yield = it }, "Rendimento (%)")
                DateField("Data", date) { date = it }
                formError?.let { Text(it, color = Negative, style = MaterialTheme.typography.bodySmall) }
                Button(onClick = {
                    formError = when {
                        name.isBlank() -> "Informe o nome do investimento."
                        kind.isBlank() -> "Selecione o tipo."
                        moneyInputCents(value)?.let { it >= 0 } != true -> "Informe um valor válido."
                        numberInput(yield) == null -> "Informe um rendimento válido."
                        !validIsoDate(date) -> "Selecione uma data válida."
                        else -> null
                    }
                    if (formError == null) {
                        val body = JSONObject().put("nome", name.trim()).put("tipo", kind.trim()).put("valor", value.trim())
                            .put("rendimento", yield.trim()).put("data", date)
                        onMutation.confirm(if (editing == null) "POST" else "PUT",
                            if (editing == null) "/api/investimentos" else "/api/investimentos/${editing!!.optString("id")}", body) { saved ->
                            if (saved) open = false
                        }
                    }
                }, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(8.dp)) { Text("Salvar investimento") }
                if (editing != null) TextButton(onClick = {
                    onMutation.confirm("DELETE", "/api/investimentos/${editing!!.optString("id")}", null) { deleted -> if (deleted) open = false }
                }, modifier = Modifier.fillMaxWidth()) { Text("Excluir investimento", color = Negative) }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun StatementView(data: JSONObject, month: String, show: (Double) -> String, onExport: (String, JSONObject) -> Unit) {
    val previousMonth = shiftMonth(month, -1)
    val transactions = data.array("transacoes").filter { it.optString("data").startsWith(month) }
    val accounts = data.array("contasCartoes").associateBy { it.optString("id") }
    val income = transactions.filter { it.optString("tipo") == "entrada" }.sumOf { it.optDouble("val") }
    val expenses = transactions.filter { it.optString("tipo") == "saida" }.sumOf { -it.optDouble("val") }
    PageTitle("Extrato de ${monthLabel(month)}") { TextButton(onClick = { onExport(month, data) }) { Text("PDF atual") } }
    InfoPanel {
        SimpleRow("Entradas", "", show(income), Positive)
        SimpleRow("Saídas", "", show(expenses), Negative)
        SimpleRow("Resultado", "", show(income - expenses))
    }
    Spacer(Modifier.height(12.dp))
    OutlinedButton(onClick = { onExport(previousMonth, data) }, modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp)) {
        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Baixar PDF de ${monthLabel(previousMonth)}")
    }
    Spacer(Modifier.height(18.dp))
    if (transactions.isEmpty()) EmptyState("Nenhum lançamento neste mês.")
    transactions.sortedByDescending { it.optString("data") }.forEach { item ->
        val type = item.optString("tipo")
        val amount = if (type in listOf("transferencia", "pagamento_fatura"))
            item.optLong("amountCents") / 100.0 else item.optDouble("val")
        if (type == "transferencia") {
            val tint = Transfer
            val source = accounts[item.optString("contaId")]?.optString("nome").orEmpty().ifBlank { "Origem" }
            val destination = accounts[item.optString("toAccountId")]?.optString("nome").orEmpty().ifBlank { "Destino" }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).background(tint.copy(alpha = 0.14f), RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.SwapHoriz, contentDescription = "Transferência entre contas", tint = tint,
                        modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f).padding(start = 10.dp, end = 8.dp)) {
                    Text(item.optString("nome").ifBlank { "Transferência" }, color = tint,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("$source → $destination · ${friendlyDate(item.optString("data"))}", color = Muted,
                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(show(amount), color = tint, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        } else {
            SimpleRow(item.optString("nome"), "${friendlyDate(item.optString("data"))} · ${item.optString("cat")}",
                show(amount), when (type) { "entrada" -> Positive; "saida" -> Negative; else -> Muted })
        }
    }
}
