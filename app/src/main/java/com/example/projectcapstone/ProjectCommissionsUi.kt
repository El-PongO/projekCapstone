package com.example.projectcapstone

import android.app.DatePickerDialog
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import java.time.LocalDate

internal class CommissionPageState {
    var page by mutableIntStateOf(0)
    var refresh by mutableIntStateOf(0)
    var rows by mutableStateOf<List<CommissionDto>?>(null)
    var error by mutableStateOf<String?>(null)
    var loading by mutableStateOf(true)
    var hasNext by mutableStateOf(false)
    var limitReached by mutableStateOf(false)

    fun navigateTo(target: Int) {
        if (loading || target !in 0..COMMISSION_MAX_PAGE) return
        loading = true
        rows = null
        page = target
    }

    fun reload() {
        if (loading) return
        loading = true
        rows = null
        refresh++
    }
}

@Composable
internal fun rememberCommissionPage(token: String, projectId: Long? = null, refresh: Int = 0): CommissionPageState {
    val state = remember(token, projectId) { CommissionPageState() }
    LaunchedEffect(token, projectId, state.page, state.refresh, refresh) {
        state.loading = true
        state.rows = null
        state.error = null
        try {
            val rows = App.retrofitService.getCommissions(
                "Bearer $token", projectId, COMMISSION_PAGE_SIZE + 1, commissionPageOffset(state.page)
            )
            state.hasNext = commissionHasNext(state.page, rows.size)
            state.limitReached = commissionLimitReached(state.page, rows.size)
            state.rows = rows.take(COMMISSION_PAGE_SIZE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state.hasNext = false
            state.limitReached = false
            state.error = e.message ?: "Failed to load commissions"
        } finally {
            state.loading = false
        }
    }
    return state
}

@Composable
internal fun CommissionPageControls(state: CommissionPageState, enabled: Boolean = true) {
    state.error?.let {
        Text("Failed to load commissions: $it", color = MaterialTheme.colorScheme.error)
        TextButton(shape = AppActionShape, enabled = enabled && !state.loading, onClick = { state.reload() }) { Text("Retry") }
    }
    if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(shape = AppActionShape, enabled = enabled && !state.loading && state.page > 0,
            onClick = { state.navigateTo(state.page - 1) }) { Text("Previous") }
        Text("Page ${state.page + 1}")
        TextButton(shape = AppActionShape, enabled = enabled && !state.loading && state.error == null && state.hasNext,
            onClick = { state.navigateTo(state.page + 1) }) { Text("Next") }
    }
    if (state.limitReached) {
        Text("More commissions exist beyond the listing limit.", color = MaterialTheme.colorScheme.error)
    }
}

@Composable
fun CommissionPaymentTable(
    commissions: List<CommissionDto>,
    projectLabel: (CommissionDto) -> String = { "Project #${it.projectId}" },
    amountLabel: (CommissionDto) -> String = { it.totalCommissionAmount.toString() },
    action: @Composable (CommissionDto) -> Unit = {}
) {
    Text("Scroll horizontally for all columns and actions.", style = MaterialTheme.typography.bodySmall)
    Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            listOf("Project" to 150, "Planned payment" to 150, "Agent" to 100, "Rate" to 80,
                "Amount" to 130, "Status" to 100, "Action" to 150).forEach { (label, width) ->
                Text(label, Modifier.width(width.dp).padding(6.dp), fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelMedium)
            }
        }
        HorizontalDivider()
        commissions.forEach { commission ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(projectLabel(commission), Modifier.width(150.dp).padding(6.dp))
                Text(commission.plannedPayoutDate ?: "-", Modifier.width(150.dp).padding(6.dp))
                Text("#${commission.agentId}", Modifier.width(100.dp).padding(6.dp))
                Text("${commission.commissionRatePercent}%", Modifier.width(80.dp).padding(6.dp))
                Text(amountLabel(commission), Modifier.width(130.dp).padding(6.dp))
                Text(commission.payoutStatus, Modifier.width(100.dp).padding(6.dp))
                Box(Modifier.width(150.dp).padding(6.dp)) { action(commission) }
            }
            HorizontalDivider()
        }
    }
}

@Composable
fun ProjectCommissionsContent(token: String, projectId: Long) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember(projectId) { mutableStateOf<String?>(null) }
    var busy by remember(projectId) { mutableStateOf(false) }
    val page = rememberCommissionPage(token, projectId)
    Text("Commission payment plans", fontWeight = FontWeight.Bold)
    Text("A planned date does not initiate a payment.", style = MaterialTheme.typography.bodySmall)
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    CommissionPageControls(page, enabled = !busy)
    if (page.rows?.isEmpty() == true) Text(if (page.page == 0) "No commissions for this project." else "No commissions on this page.")
    page.rows?.takeIf { it.isNotEmpty() }?.let { rows ->
        CommissionPaymentTable(rows) { commission ->
            if (commission.canSchedule) {
                OutlinedButton(shape = AppActionShape, enabled = !busy, onClick = {
                    val initial = commission.plannedPayoutDate?.let { LocalDate.parse(it) } ?: LocalDate.now()
                    DatePickerDialog(context, { _, year, month, day ->
                        val chosen = LocalDate.of(year, month + 1, day).toString()
                        scope.launch {
                            busy = true
                            try {
                                App.retrofitService.planCommissionDate("Bearer $token", commission.id, PlannedPayoutDateRequest(chosen))
                                error = null
                                page.reload()
                            } catch (e: Exception) { error = e.message ?: "Failed to save planned date" }
                            finally { busy = false }
                        }
                    }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
                }) { Text("Set planned date") }
            }
        }
    }
}
