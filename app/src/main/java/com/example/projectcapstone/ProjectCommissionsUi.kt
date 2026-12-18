package com.example.projectcapstone

import android.app.DatePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
internal fun rememberCommissionPage(token: String, projectId: Long? = null, refresh: Int = 0, status: String? = null): CommissionPageState {
    val state = remember(token, projectId, status) { CommissionPageState() }
    LaunchedEffect(token, projectId, status, state.page, state.refresh, refresh) {
        state.loading = true
        state.rows = null
        state.error = null
        try {
            val rows = if (status != null) {
                App.retrofitService.getCommissions(
                    token = "Bearer $token", projectId = projectId,
                    limit = COMMISSION_PAGE_SIZE + 1, offset = commissionPageOffset(state.page), status = status
                )
            } else App.retrofitService.getCommissions(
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
        OutlinedButton(shape = AppActionShape, enabled = enabled && !state.loading, onClick = { state.reload() }) { Text("Retry") }
    }
    if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Page ${state.page + 1}", style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        IconButton(enabled = enabled && !state.loading && state.page > 0,
            onClick = { state.navigateTo(state.page - 1) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous page")
        }
        IconButton(enabled = enabled && !state.loading && state.error == null && state.hasNext,
            onClick = { state.navigateTo(state.page + 1) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next page")
        }
    }
    if (state.limitReached) {
        Text("More commissions exist beyond the listing limit.", color = MaterialTheme.colorScheme.error)
    }
}

@Composable
fun ProjectCommissionsContent(token: String, projectId: Long) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember(projectId) { mutableStateOf<String?>(null) }
    var busy by remember(projectId) { mutableStateOf(false) }
    val page = rememberCommissionPage(token, projectId)

    var pendingProofDownload by remember { mutableStateOf<String?>(null) }
    val saveProof = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val filename = pendingProofDownload
        pendingProofDownload = null
        if (uri != null && filename != null) {
            scope.launch {
                try {
                    val body = App.retrofitService.downloadCommissionProof("Bearer $token", filename)
                    withContext(Dispatchers.IO) {
                        body.use { response ->
                            context.contentResolver.openOutputStream(uri)?.use { output ->
                                response.byteStream().use { input -> input.copyTo(output) }
                            } ?: throw IllegalStateException("Cannot open destination file")
                        }
                    }
                    android.widget.Toast.makeText(context, "Transfer proof saved successfully", android.widget.Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    android.widget.Toast.makeText(context, e.message ?: "Failed to download proof", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Text("Commission payment plans", fontWeight = FontWeight.Bold)
    Text("A planned date does not initiate a payment.", style = MaterialTheme.typography.bodySmall)
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    CommissionPageControls(page, enabled = !busy)
    if (page.rows?.isEmpty() == true) Text(if (page.page == 0) "No commissions for this project." else "No commissions on this page.")
    page.rows?.takeIf { it.isNotEmpty() }?.let { rows ->
        rows.forEach { commission ->
            Card(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Agent #${commission.agentId}", fontWeight = FontWeight.Bold)
                    Text("Amount: ${formatRupiah(commission.totalCommissionAmount)}")
                    Text("Rate: ${commission.commissionRatePercent}%")
                    Text("Status: ${commission.payoutStatus.replace('_', ' ')}")
                    Text("Planned payment: ${commission.plannedPayoutDate ?: "Not set"}")
                    if (!commission.notes.isNullOrBlank()) {
                        val proofMarker = "[PROOF:"
                        val proofIndex = commission.notes.indexOf(proofMarker)
                        if (proofIndex >= 0) {
                            val cleanNote = commission.notes.substring(0, proofIndex).trim()
                            val proofPath = commission.notes.substring(proofIndex + proofMarker.length).substringBefore("]").trim()
                            val filename = proofPath.substringAfterLast('/')
                            if (cleanNote.isNotBlank()) Text("Notes: $cleanNote")
                            OutlinedButton(shape = AppActionShape, enabled = !busy, onClick = {
                                pendingProofDownload = filename
                                saveProof.launch(filename.replace(Regex("[^A-Za-z0-9._-]"), "_"))
                            }) { Text("Download Transfer Proof ($filename)") }
                        } else {
                            Text("Notes: ${commission.notes}")
                        }
                    }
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
                        }) { Text(if (commission.plannedPayoutDate == null) "Set planned date" else "Change planned date") }
                    } else {
                        Text(
                            if (commission.payoutStatus == "paid") "This commission has been paid."
                            else "Only the recipient's direct upline can set the payment date.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}
