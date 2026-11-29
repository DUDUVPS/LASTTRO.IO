package br.app.lasttro

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONArray

@Composable
fun NotificationsScreen(alerts: JSONArray, dismissed: Set<String>, onDismiss: (String) -> Unit, onClear: () -> Unit) {
    val visible = alerts.objects().filter { it.optString("id") !in dismissed }
    PageTitle("Notificações") {
        if (visible.isNotEmpty()) TextButton(onClick = onClear) { Text("Limpar") }
    }
    if (visible.isEmpty()) EmptyState("Nenhum aviso pendente.")
    visible.forEach { alert ->
        InfoPanel {
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(alert.optString("title"), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(5.dp))
                    Text(alert.optString("body"), color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { onDismiss(alert.optString("id")) }) {
                    Icon(Icons.Default.Close, contentDescription = "Dispensar aviso")
                }
            }
        }
        Spacer(Modifier.height(9.dp))
    }
}
