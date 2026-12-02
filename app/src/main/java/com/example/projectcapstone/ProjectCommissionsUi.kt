package com.example.projectcapstone

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
fun ProjectCommissionsContent(token: String, projectId: Long) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var commissions by remember(projectId) { mutableStateOf<List<CommissionDto>?>(null) }
    var error by remember(projectId) { mutableStateOf<String?>(null) }
    var refresh by remember(projectId) { mutableIntStateOf(0) }
    var busy by remember(projectId) { mutableStateOf(false) }
    LaunchedEffect(token, projectId, refresh) {
        try {
            commissions = App.retrofitService.getCommissions("Bearer $token", projectId)
            error = null
        } catch (e: Exception) { error = e.message ?: "Failed to load commissions" }
    }
    Text("Commission payment plans", fontWeight = FontWeight.Bold)
    Text("A planned date does not initiate a payment.", style = MaterialTheme.typography.bodySmall)
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (commissions == null && error == null) CircularProgressIndicator()
    if (commissions?.isEmpty() == true) Text("No commissions for this project.")
    commissions?.forEach { commission ->
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Text("Agent #${commission.agentId} · ${commission.payoutStatus}", fontWeight = FontWeight.SemiBold)
            Text("Amount: ${commission.totalCommissionAmount}")
            Text("Planned payment: ${commission.plannedPayoutDate ?: "-"}")
            if (commission.canSchedule) {
                OutlinedButton(shape = AppActionShape, enabled = !busy, onClick = {
                    val initial = commission.plannedPayoutDate?.let { LocalDate.parse(it) } ?: LocalDate.now()
                    DatePickerDialog(context, { _, year, month, day ->
                        val chosen = LocalDate.of(year, month + 1, day).toString()
                        scope.launch {
                            busy = true
                            try {
                                App.retrofitService.planCommissionDate("Bearer $token", commission.id, PlannedPayoutDateRequest(chosen))
                                refresh++
                            } catch (e: Exception) { error = e.message ?: "Failed to save planned date" }
                            finally { busy = false }
                        }
                    }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
                }) { Text("Set planned date") }
            }
        }
        HorizontalDivider()
    }
}
