package br.app.lasttro

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import org.json.JSONObject
import java.io.OutputStream
import java.util.GregorianCalendar
import java.util.Calendar

internal fun renderStatementPdf(output: OutputStream, month: String, data: JSONObject) {
    val period = GregorianCalendar(month.take(4).toInt(), month.takeLast(2).toInt() - 1, 1)
    val firstDay = "$month-01"
    val lastDay = "$month-${period.getActualMaximum(Calendar.DAY_OF_MONTH)}"
    val rows = data.array("transacoes").filter {
        val day = it.optString("data")
        day >= firstDay && day <= lastDay
    }.sortedWith(compareBy<JSONObject> { it.optString("data") }.thenBy { it.optString("nome") })
    val income = rows.filter { it.optString("tipo") == "entrada" }.sumOf { it.optDouble("val") }
    val expense = rows.filter { it.optString("tipo") == "saida" }.sumOf { -it.optDouble("val") }
    val document = PdfDocument()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val black = Color.rgb(28, 29, 37)
    val gray = Color.rgb(99, 101, 116)
    val purple = Color.rgb(124, 69, 224)
    val transferColor = Color.rgb(14, 129, 143)
    var pageNumber = 0
    var page: PdfDocument.Page? = null
    var canvas: Canvas? = null
    var y = 0f

    fun text(value: String, x: Float, baseline: Float, size: Float = 10f, color: Int = black, bold: Boolean = false) {
        paint.color = color
        paint.textSize = size
        paint.typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
        canvas!!.drawText(value, x, baseline, paint)
    }
    fun line(at: Float) {
        paint.color = Color.rgb(224, 224, 231)
        paint.strokeWidth = 0.7f
        canvas!!.drawLine(42f, at, 553f, at, paint)
    }
    fun startPage() {
        pageNumber++
        page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber).create())
        canvas = page!!.canvas
        canvas!!.drawColor(Color.WHITE)
        paint.color = purple
        canvas!!.drawRoundRect(42f, 35f, 553f, 91f, 6f, 6f, paint)
        text("LASTTRO", 56f, 67f, 21f, Color.WHITE, true)
        text("EXTRATO MENSAL", 408f, 66f, 10f, Color.WHITE, true)
        text("Período: $firstDay a $lastDay", 42f, 116f, 10f, gray)
        if (pageNumber == 1) {
            text("Entradas", 42f, 156f, 10f, gray)
            text(money(income), 42f, 176f, 16f, black, true)
            text("Saídas", 222f, 156f, 10f, gray)
            text(money(expense), 222f, 176f, 16f, black, true)
            text("Resultado", 402f, 156f, 10f, gray)
            text(money(income - expense), 402f, 176f, 16f, purple, true)
            line(193f)
            y = 218f
        } else y = 145f
        text("DATA", 42f, y, 9f, gray, true)
        text("DESCRIÇÃO / CATEGORIA", 125f, y, 9f, gray, true)
        text("VALOR", 466f, y, 9f, gray, true)
        y += 13f
        line(y)
        y += 18f
    }
    fun closePage() {
        text("Lasttro Systems · Extrato $month", 42f, 811f, 8f, gray)
        text("Página $pageNumber", 493f, 811f, 8f, gray)
        document.finishPage(page!!)
    }

    try {
        startPage()
        if (rows.isEmpty()) text("Nenhuma movimentação neste período.", 42f, y + 8f, 11f, gray)
        rows.forEach { item ->
            if (y > 765f) { closePage(); startPage() }
            val transfer = item.optString("tipo") == "transferencia"
            val name = item.optString("nome").take(46)
            val category = item.optString("cat").take(48)
            val amount = if (item.optString("tipo") in listOf("transferencia", "pagamento_fatura"))
                money(item.optLong("amountCents") / 100.0) else money(item.optDouble("val"))
            text(item.optString("data"), 42f, y, 9f)
            text(name, 125f, y, 10f, black, true)
            text(amount, 466f, y, 9f, when {
                transfer -> transferColor
                item.optString("tipo") == "saida" -> Color.rgb(196, 51, 73)
                else -> black
            })
            val detail = when (item.optString("tipo")) {
                "pagamento_fatura" -> "Pagamento de fatura (não é nova despesa)"
                else -> category
            }
            if (transfer) {
                text("↔", 125f, y + 13f, 10f, transferColor, true)
                text("Transferência entre contas", 139f, y + 13f, 8f, transferColor)
            } else text(detail, 125f, y + 13f, 8f, gray)
            y += 34f
            line(y - 9f)
        }
        closePage()
        document.writeTo(output)
    } finally { document.close() }
}
