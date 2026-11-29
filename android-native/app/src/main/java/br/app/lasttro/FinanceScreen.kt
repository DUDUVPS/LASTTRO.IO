package br.app.lasttro

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.json.JSONArray

@Composable
fun FinanceScreen(data: JSONObject, valuesVisible: Boolean, tab: String, onTab: (String) -> Unit, newTransactionRequest: Int,
                  onTransactionRequestConsumed: () -> Unit,
                  onMutation: (String, String, JSONObject?) -> Unit,
                  onExportStatement: (String, JSONObject) -> Unit) {
    val tabs = listOf("Conta", "Movimentações", "Planilha", "Investimentos", "Lasttro Bank", "Extrato")
    var month by remember { mutableStateOf(currentMonth()) }
    val show: (Double) -> String = { if (valuesVisible) money(it) else "R$ ••••" }
    PageTitle("Financeiro")
    SubTabs(tabs, tab, onTab)
    when (tab) {
        "Movimentações" -> { MonthSelector(month) { month = it }; TransactionsView(data, month, show, newTransactionRequest, onTransactionRequestConsumed, onMutation) }
        "Conta" -> AccountsView(data, show, onMutation)
        "Investimentos" -> InvestmentsView(data, show, onMutation)
        "Planilha" -> { MonthSelector(month) { month = it }; BudgetView(data, month, show, onMutation) }
        "Lasttro Bank" -> LasttroBankView(data, show, onMutation)
        "Extrato" -> { MonthSelector(month) { month = it }; StatementView(data, month, show, onExportStatement) }
    }
}

@Composable
private fun MonthSelector(month: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton(onClick = { onSelect(shiftMonth(month, -1)) }) { Icon(Icons.Default.ChevronLeft, contentDescription = "Mês anterior") }
        Text(month, modifier = Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
        IconButton(onClick = { onSelect(shiftMonth(month, 1)) }) { Icon(Icons.Default.ChevronRight, contentDescription = "Próximo mês") }
    }
}

@Composable
private fun TransactionsView(data: JSONObject, month: String, show: (Double) -> String, newTransactionRequest: Int,
                             onTransactionRequestConsumed: () -> Unit,
                             onMutation: (String, String, JSONObject?) -> Unit) {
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
    PageTitle("Lançamentos de $month") {
        IconButton(onClick = { editing = null; duplicate = false; transfer = false; open = true }) { Icon(Icons.Default.Add, contentDescription = "Nova movimentação") }
    }
    OutlinedButton(onClick = { editing = null; transfer = true; open = true }, modifier = Modifier.fillMaxWidth()) { Text("Transferir entre contas") }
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
        Row(Modifier.fillMaxWidth()) {
            TextButton(onClick = { if (item.optString("tipo") != "pagamento_fatura") { editing = item; duplicate = false; transfer = item.optString("tipo") == "transferencia"; open = true } }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(0.dp)) {
                Column(Modifier.fillMaxWidth()) {
                    val special = item.optString("tipo") in listOf("transferencia", "pagamento_fatura")
                    val amount = if (special) item.optLong("amountCents") / 100.0 else item.optDouble("val")
                    SimpleRow(item.optString("nome"), "${item.optString("cat")} · ${item.optString("data")}${if (item.optBoolean("recorrente")) " · Recorrente" else ""}",
                        show(amount), if (special) Muted else if (amount >= 0) Positive else Negative)
                }
            }
            if (item.optString("tipo") != "pagamento_fatura") TextButton(onClick = { editing = item; duplicate = true; transfer = item.optString("tipo") == "transferencia"; open = true }) { Text("Copiar") }
        }
    }
    if (open) TransactionDialog(editing, data.array("contasCartoes"), transfer, duplicate, onDismiss = { open = false }, onSave = { body ->
        onMutation(if (editing == null || duplicate) "POST" else "PUT", if (editing == null || duplicate) "/api/transacoes" else "/api/transacoes/${editing!!.optString("id")}", body)
        open = false
    }, onDelete = editing?.takeIf { !duplicate }?.let { item ->
        { onMutation("DELETE", "/api/transacoes/${item.optString("id")}", null); open = false }
    })
}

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
    val choices = accounts.filter { it.optString("tipo") == if (payment == "credito") "cartao" else "conta" }
    LaunchedEffect(payment, choices.size) { if (accountId.isBlank() && choices.size == 1) accountId = choices.first().optString("id") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (duplicate) "Copiar movimentação" else if (item == null) "Nova movimentação" else "Editar movimentação") },
        text = {
            Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!transfer) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = type == "saida", onClick = { type = "saida" }, label = { Text("Saída") })
                    FilterChip(selected = type == "entrada", onClick = {
                        type = "entrada"
                        if (payment == "credito") { payment = "debito"; accountId = "" }
                    }, label = { Text("Entrada") })
                }
                OutlinedTextField(name, { name = it }, label = { Text("Descrição") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value, { value = it }, label = { Text("Valor (R$)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (!transfer) {
                    val suggestions = if (type == "entrada") listOf("Salario" to "Salário", "Freela" to "Freela", "Renda extra" to "Renda extra", "Reembolso" to "Reembolso", "Presente" to "Presente", "Outros" to "Outros")
                        else listOf("Alimentacao" to "Alimentação", "Transporte" to "Transporte", "Saude" to "Saúde", "Educacao" to "Educação", "Lazer" to "Lazer", "Casa" to "Casa", "Pessoal" to "Pessoal", "Outros" to "Outros")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        suggestions.forEach { suggested ->
                            FilterChip(selected = category == suggested.first, onClick = { category = suggested.first }, label = { Text(suggested.second) })
                        }
                    }
                    OutlinedTextField(category, { category = it }, label = { Text("Categoria ou outra") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                OutlinedTextField(date, { date = it }, label = { Text("Data (AAAA-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (!transfer && type == "saida") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = payment == "debito", onClick = { payment = "debito"; accountId = "" }, label = { Text("Débito") })
                    FilterChip(selected = payment == "credito", onClick = { payment = "credito"; accountId = "" }, label = { Text("Crédito") })
                }
                ChoiceMenu(if (transfer) "Conta de origem" else if (payment == "credito") "Cartão" else "Conta", if (transfer) accounts.filter { it.optString("tipo") == "conta" } else choices, accountId) { accountId = it }
                if (transfer) ChoiceMenu("Conta de destino", accounts.filter { it.optString("tipo") == "conta" && it.optString("id") != accountId }, targetId) { targetId = it }
                if (!transfer && payment == "credito" && type == "saida") {
                    OutlinedTextField(installments, { installments = it }, label = { Text("Parcelas") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                if (!transfer) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Recorrente")
                    Switch(checked = recurring, onCheckedChange = { recurring = it })
                }
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Excluir movimentação", color = Negative) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (name.isNotBlank() && moneyInputCents(value)?.let { it > 0 } == true && accountId.isNotBlank() &&
                    (!transfer || targetId.isNotBlank() && targetId != accountId) && validIsoDate(date) &&
                    (payment != "credito" || installments.toIntOrNull()?.let { it in 1..120 } == true)) {
                    val body = JSONObject().put("nome", name.trim()).put("val", value.trim()).put("cat", category.trim())
                        .put("data", date).put("tipo", if (transfer) "transferencia" else type)
                        .put("formaPagamento", if (transfer) "transferencia" else payment)
                        .put(if (!transfer && payment == "credito") "cartaoId" else "contaId", accountId)
                        .put("parcelas", installments.toIntOrNull() ?: 1).put("recorrente", recurring)
                    if (transfer) body.put("toAccountId", targetId)
                    onSave(body)
                }
            }) { Text("Salvar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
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
private fun AccountsView(data: JSONObject, show: (Double) -> String, onMutation: (String, String, JSONObject?) -> Unit) {
    var addBank by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<List<JSONObject>?>(null) }
    var paying by remember { mutableStateOf<JSONObject?>(null) }
    val accounts = data.array("contasCartoes")
    val groups = accounts.groupBy { it.optString("groupId").ifBlank { it.optString("id") } }
    val invoices = data.array("faturas")
    PageTitle("Bancos e cartões") { IconButton(onClick = { addBank = true }) { Icon(Icons.Default.Add, contentDescription = "Novo banco") } }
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
        onMutation("POST", "/api/bancos", it)
        addBank = false
    })
    editingGroup?.let { group ->
        val debit = group.firstOrNull { it.optString("tipo") == "conta" }
        val card = group.firstOrNull { it.optString("tipo") == "cartao" }
        if (debit != null) BankDialog(debit, card, onDismiss = { editingGroup = null }, onSave = {
            onMutation("PUT", "/api/bancos/${debit.optString("groupId")}", it)
            editingGroup = null
        })
    }
    paying?.let { invoice -> InvoicePaymentDialog(invoice, accounts.filter { it.optString("tipo") == "conta" },
        onDismiss = { paying = null }, onSave = { body ->
            onMutation("POST", "/api/faturas/pagar", body)
            paying = null
        }) }
}

@Composable
private fun InvoicePaymentDialog(invoice: JSONObject, accounts: List<JSONObject>, onDismiss: () -> Unit, onSave: (JSONObject) -> Unit) {
    var accountId by remember(invoice) { mutableStateOf("") }
    var amount by remember(invoice) { mutableStateOf(String.format(java.util.Locale.US, "%.2f", invoice.optLong("openCents") / 100.0)) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Pagar fatura ${invoice.optString("month")}") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Em aberto: ${money(invoice.optLong("openCents") / 100.0)}")
            ChoiceMenu("Conta de débito", accounts, accountId) { accountId = it }
            OutlinedTextField(amount, { amount = it }, label = { Text("Valor do pagamento") }, modifier = Modifier.fillMaxWidth())
        }
    }, confirmButton = { TextButton(onClick = {
        val cents = moneyInputCents(amount)
        if (accountId.isNotBlank() && cents != null && cents > 0 && cents <= invoice.optLong("openCents")) {
            onSave(JSONObject().put("cardId", invoice.optString("cardId")).put("contaId", accountId)
                .put("month", invoice.optString("month")).put("valor", amount))
        }
    }) { Text("Pagar") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}

@Composable
private fun LasttroBankView(data: JSONObject, show: (Double) -> String, onMutation: (String, String, JSONObject?) -> Unit) {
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
        onMutation("POST", if (type == "depositar") "/api/banco/depositar" else "/api/banco/retirar", JSONObject().put("valor", amount))
        bankAction = false
    })
}

@Composable
private fun BankActionDialog(balance: Double, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var action by remember { mutableStateOf("depositar") }
    var amount by remember { mutableStateOf("") }
    val cents = moneyInputCents(amount)
    val interest = cents?.let { (it * 4 + 50) / 100 } ?: 0
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Lasttro Bank") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = action == "depositar", onClick = { action = "depositar" }, label = { Text("Guardar") })
                FilterChip(selected = action == "retirar", onClick = { action = "retirar" }, label = { Text("Retirar") })
            }
            OutlinedTextField(amount, { amount = it }, label = { Text("Valor (R$)") }, modifier = Modifier.fillMaxWidth())
            if (action == "retirar" && cents != null) {
                Text("Juros: ${money(interest / 100.0)}", color = Muted)
                Text("Total a devolver: ${money((cents + interest) / 100.0)}", fontWeight = FontWeight.Bold)
                Text("Saldo atual: ${money(balance)}", color = Muted)
            }
        }
    }, confirmButton = { TextButton(onClick = {
        if (cents != null && cents > 0 && (action == "depositar" || cents <= (balance * 100).toLong())) onSave(action, amount.trim())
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
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (account == null) "Novo banco" else "Editar banco") }, text = {
        Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Banco", color = Accent, style = MaterialTheme.typography.labelMedium)
            OutlinedTextField(name, { name = it }, label = { Text("Nome do banco") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(identification, { identification = it }, label = { Text("Identificação") }, modifier = Modifier.fillMaxWidth())
            Text("Débito", color = Accent, style = MaterialTheme.typography.labelMedium)
            OutlinedTextField(balance, { balance = it }, label = { Text("Saldo (R$)") }, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Cartão de crédito")
                Switch(checked = hasCredit, onCheckedChange = { hasCredit = it })
            }
            if (hasCredit) {
                OutlinedTextField(limit, { limit = it }, label = { Text("Limite (R$)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(used, { used = it }, label = { Text("Fatura atual (R$)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(installmentsTotal, { installmentsTotal = it }, label = { Text("Total parcelado anterior (R$)") }, modifier = Modifier.fillMaxWidth())
                if ((moneyInputCents(installmentsTotal) ?: 0) > 0) {
                    OutlinedTextField(installments, { installments = it }, label = { Text("Número de parcelas") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(paidInstallments, { paidInstallments = it }, label = { Text("Parcelas já pagas") }, modifier = Modifier.fillMaxWidth())
                }
                OutlinedTextField(due, { due = it }, label = { Text("Dia do vencimento") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(closing, { closing = it }, label = { Text("Dia do fechamento") }, modifier = Modifier.fillMaxWidth())
            }
        }
    }, confirmButton = { TextButton(onClick = {
        val balanceValue = moneyInputCents(balance)
        val limitValue = moneyInputCents(limit)
        val usedValue = moneyInputCents(used)
        val installmentValue = moneyInputCents(installmentsTotal)
        val count = installments.toIntOrNull()
        val paid = paidInstallments.toIntOrNull()
        if (name.isNotBlank() && balanceValue != null && balanceValue >= 0 &&
            (!hasCredit || limitValue != null && usedValue != null && installmentValue != null && limitValue > 0 && usedValue in 0..limitValue && installmentValue >= 0 &&
                (installmentValue == 0L || count != null && paid != null && count in 1..120 && paid in 0..count) &&
                due.toIntOrNull()?.let { it in 1..31 } == true && closing.toIntOrNull()?.let { it in 1..28 } == true)) {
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
private fun InvestmentsView(data: JSONObject, show: (Double) -> String, onMutation: (String, String, JSONObject?) -> Unit) {
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var open by remember { mutableStateOf(false) }
    PageTitle("Investimentos") { IconButton(onClick = { editing = null; open = true }) { Icon(Icons.Default.Add, contentDescription = "Novo investimento") } }
    val items = data.array("investimentosCarteira")
    InfoPanel { SimpleRow("Total investido", "${items.size} posições", show(items.sumOf { it.optDouble("valor") })) }
    Spacer(Modifier.height(12.dp))
    if (items.isEmpty()) EmptyState("Nenhum investimento cadastrado.")
    items.forEach { item -> TextButton(onClick = { editing = item; open = true }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
        Column(Modifier.fillMaxWidth()) { SimpleRow(item.optString("nome"), "${item.optString("tipo")} · ${item.optString("rendimento")}%", show(item.optDouble("valor"))) }
    } }
    if (open) {
        var name by remember(editing) { mutableStateOf(editing?.optString("nome") ?: "") }
        var value by remember(editing) { mutableStateOf(editing?.optString("valor") ?: "") }
        var kind by remember(editing) { mutableStateOf(editing?.optString("tipo") ?: "Renda fixa") }
        var yield by remember(editing) { mutableStateOf(editing?.optString("rendimento") ?: "0") }
        var date by remember(editing) { mutableStateOf(editing?.optString("data") ?: today()) }
        AlertDialog(onDismissRequest = { open = false }, title = { Text(if (editing == null) "Novo investimento" else "Editar investimento") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Nome") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(kind, { kind = it }, label = { Text("Tipo") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value, { value = it }, label = { Text("Valor (R$)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(yield, { yield = it }, label = { Text("Rendimento (%)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(date, { date = it }, label = { Text("Data (AAAA-MM-DD)") }, modifier = Modifier.fillMaxWidth())
                editing?.let { item -> TextButton(onClick = { onMutation("DELETE", "/api/investimentos/${item.optString("id")}", null); open = false }) { Text("Excluir", color = Negative) } }
            }
        }, confirmButton = { TextButton(onClick = {
            if (name.isNotBlank() && moneyInputCents(value)?.let { it >= 0 } == true && numberInput(yield) != null && validIsoDate(date)) {
                val body = JSONObject().put("nome", name.trim()).put("tipo", kind.trim()).put("valor", value.trim())
                    .put("rendimento", yield.trim()).put("data", date)
                onMutation(if (editing == null) "POST" else "PUT", if (editing == null) "/api/investimentos" else "/api/investimentos/${editing!!.optString("id")}", body)
                open = false
            }
        }) { Text("Salvar") } }, dismissButton = { TextButton(onClick = { open = false }) { Text("Cancelar") } })
    }
}

@Composable
private fun BudgetView(data: JSONObject, month: String, show: (Double) -> String, onMutation: (String, String, JSONObject?) -> Unit) {
    val budget = data.optJSONObject("orcamentos")?.optJSONObject(month) ?: JSONObject()
    val categories = budget.array("categorias")
    val transactions = data.array("transacoes").filter { it.optString("tipo") == "saida" && it.optString("data").startsWith(month) }
    var editing by remember { mutableStateOf(false) }
    PageTitle("Orçamento de $month") { TextButton(onClick = { editing = true }) { Text("Editar") } }
    val planned = categories.sumOf { it.optDouble("previsto") }
    val income = data.array("transacoes").filter { it.optString("tipo") == "entrada" && it.optString("data").startsWith(month) }.sumOf { it.optDouble("val") }
    val actual = transactions.sumOf { -it.optDouble("val") }
    InfoPanel {
        SimpleRow("Receita prevista", "", show(budget.optDouble("receitaPrevista")))
        SimpleRow("Receita recebida", "", show(income), Positive)
        SimpleRow("Total planejado", "", show(planned))
        SimpleRow("Total realizado", "", show(actual), Negative)
        SimpleRow("Disponível para planejar", "", show(budget.optDouble("receitaPrevista") - planned))
    }
    Spacer(Modifier.height(18.dp))
    listOf("fixas", "variaveis", "economias", "dividas").forEach { group ->
        PageTitle(group.replaceFirstChar { it.uppercase() })
        val entries = categories.filter { it.optString("grupo") == group }
        if (entries.isEmpty()) EmptyState("Nenhuma categoria.")
        entries.forEach { category ->
            val actual = transactions.filter { it.optString("cat").equals(category.optString("nome"), ignoreCase = true) }.sumOf { kotlin.math.abs(it.optDouble("val")) }
            SimpleRow(category.optString("nome"), "Gasto ${show(actual)}", show(category.optDouble("previsto")))
        }
    }
    if (editing) BudgetDialog(budget, onDismiss = { editing = false }, onSave = {
        onMutation("PUT", "/api/orcamentos/$month", it)
        editing = false
    })
}

private data class BudgetCategory(val name: String, val group: String, val planned: String)

@Composable
private fun BudgetDialog(budget: JSONObject, onDismiss: () -> Unit, onSave: (JSONObject) -> Unit) {
    var income by remember { mutableStateOf(budget.optString("receitaPrevista", "0")) }
    val categories = remember {
        mutableStateListOf<BudgetCategory>().apply {
            addAll(budget.array("categorias").map { BudgetCategory(it.optString("nome"), it.optString("grupo"), it.optString("previsto")) })
        }
    }
    var name by remember { mutableStateOf("") }
    var planned by remember { mutableStateOf("") }
    var group by remember { mutableStateOf("variaveis") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Orçamento mensal") }, text = {
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(income, { income = it }, label = { Text("Receita prevista (R$)") }, modifier = Modifier.fillMaxWidth())
            Text("Categorias", style = MaterialTheme.typography.titleSmall)
            categories.forEachIndexed { index, item ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(item.name)
                        Text("${item.group} · R$ ${item.planned}", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { categories.removeAt(index) }) { Icon(Icons.Default.Delete, contentDescription = "Remover categoria") }
                }
            }
            OutlinedTextField(name, { name = it }, label = { Text("Nova categoria") }, modifier = Modifier.fillMaxWidth())
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                listOf("fixas", "variaveis", "economias", "dividas").forEach { option ->
                    FilterChip(selected = group == option, onClick = { group = option }, label = { Text(option) }, modifier = Modifier.padding(end = 6.dp))
                }
            }
            OutlinedTextField(planned, { planned = it }, label = { Text("Previsto (R$)") }, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = {
                if (name.isNotBlank() && moneyInputCents(planned) != null) {
                    categories.add(BudgetCategory(name.trim(), group, planned.trim()))
                    name = ""; planned = ""
                }
            }) { Text("Adicionar categoria") }
        }
    }, confirmButton = { TextButton(onClick = {
        if (moneyInputCents(income) != null) {
            val entries = JSONArray()
            categories.forEach { entries.put(JSONObject().put("nome", it.name).put("grupo", it.group).put("previsto", it.planned)) }
            onSave(JSONObject().put("receitaPrevista", income.trim()).put("categorias", entries))
        }
    }) { Text("Salvar") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}

@Composable
private fun StatementView(data: JSONObject, month: String, show: (Double) -> String, onExport: (String, JSONObject) -> Unit) {
    val transactions = data.array("transacoes").filter { it.optString("data").startsWith(month) }
    val income = transactions.filter { it.optString("tipo") == "entrada" }.sumOf { it.optDouble("val") }
    val expenses = transactions.filter { it.optString("tipo") == "saida" }.sumOf { -it.optDouble("val") }
    PageTitle("Extrato de $month") { TextButton(onClick = { onExport(month, data) }) { Text("Baixar PDF") } }
    InfoPanel {
        SimpleRow("Entradas", "", show(income), Positive)
        SimpleRow("Saídas", "", show(expenses), Negative)
        SimpleRow("Resultado", "", show(income - expenses))
    }
    Spacer(Modifier.height(18.dp))
    if (transactions.isEmpty()) EmptyState("Nenhum lançamento neste mês.")
    transactions.sortedBy { it.optString("data") }.forEach {
        val amount = if (it.optString("tipo") in listOf("transferencia", "pagamento_fatura"))
            it.optLong("amountCents") / 100.0 else it.optDouble("val")
        SimpleRow(it.optString("nome"), "${it.optString("data")} · ${it.optString("cat")}", show(amount))
    }
}
