package com.example.projectcapstone

import android.app.DatePickerDialog
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

private fun cicilanMoney(value: Double): String =
    formatRupiah(value)

@Composable
private fun InstallmentReceiptSection(
    token: String,
    term: ProjectInstallmentTermDto,
    isAdmin: Boolean = false,
    onChanged: () -> Unit
) {
    val invoiceId = term.invoiceId ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(invoiceId) { mutableStateOf(false) }
    var pendingDownload by remember(invoiceId) { mutableStateOf<InstallmentReceiptDto?>(null) }
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    val saveReceipt = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val receipt = pendingDownload
        pendingDownload = null
        if (uri != null && receipt != null) {
            scope.launch {
                try {
                    val body = App.retrofitService.downloadInstallmentReceipt("Bearer $token", receipt.id)
                    withContext(Dispatchers.IO) {
                        body.use { response ->
                            context.contentResolver.openOutputStream(uri)?.use { output ->
                                response.byteStream().use { input -> input.copyTo(output) }
                            } ?: throw IllegalStateException("Cannot open destination file")
                        }
                    }
                    toast("Receipt saved successfully")
                } catch (e: Exception) {
                    toast(e.message ?: "Failed to download receipt")
                }
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            try {
                val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                val ext = when (mime) {
                    "application/pdf" -> "pdf"; "image/png" -> "png"; "image/jpeg" -> "jpg"
                    else -> throw IllegalArgumentException("Only PDF, PNG, or JPEG files are supported")
                }
                val maxBytes = 5 * 1024 * 1024
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        while (out.size() <= maxBytes) {
                            val read = input.read(buf)
                            if (read < 0) break
                            out.write(buf, 0, read)
                        }
                        out.toByteArray()
                    } ?: throw IllegalArgumentException("Cannot open file")
                }
                if (bytes.size > maxBytes) throw IllegalArgumentException("Max size is 5MB")
                val part = MultipartBody.Part.createFormData(
                    "file", "installment_receipt_${term.number}_${System.currentTimeMillis()}.$ext",
                    bytes.toRequestBody(mime.toMediaTypeOrNull())
                )
                App.retrofitService.uploadInstallmentReceipt(
                    "Bearer $token", invoiceId, part, "".toRequestBody("text/plain".toMediaTypeOrNull())
                )
                toast("Receipt uploaded successfully")
                onChanged()
            } catch (e: Exception) {
                toast(e.message ?: "Failed to upload receipt")
            } finally { busy = false }
        }
    }

    if (term.receipts.isEmpty()) Text("No receipt uploaded.", style = MaterialTheme.typography.bodySmall)
    term.receipts.forEach { receipt ->
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Receipt: ${receipt.filename}",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall
                )
                TextButton(onClick = {
                    pendingDownload = receipt
                    saveReceipt.launch(receipt.filename.replace(Regex("[^A-Za-z0-9._-]"), "_"))
                }) { Text("Download") }
            }
            if (receipt.note.isNotBlank()) {
                val isDeclined = receipt.note.contains("DECLINED", true)
                Text(
                    "Note: ${receipt.note}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isDeclined) Color(0xFFD32F2F) else Color.DarkGray,
                    fontWeight = if (isDeclined) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
    }
    if (term.invoiceStatus != "paid") {
        if (isAdmin) {
            var showDecline by remember(invoiceId) { mutableStateOf(false) }
            var declineReason by remember(invoiceId) { mutableStateOf("") }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            busy = true
                            ApiService.adminMarkInvoiceFullyPaid(token, invoiceId) { result ->
                                busy = false
                                result.onSuccess {
                                    toast("Payment recorded! Invoice marked as paid.")
                                    onChanged()
                                }.onFailure { err ->
                                    toast(err.message ?: "Failed to record payment")
                                }
                            }
                        },
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0E9F6E)),
                        modifier = Modifier.weight(1f)
                    ) { Text(if (busy) "Processing..." else "Record Payment") }

                    OutlinedButton(
                        onClick = { showDecline = !showDecline },
                        enabled = !busy,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFD32F2F)),
                        modifier = Modifier.weight(1f)
                    ) { Text("Decline Payment") }
                }

                if (showDecline) {
                    OutlinedTextField(
                        value = declineReason,
                        onValueChange = { declineReason = it.take(500) },
                        label = { Text("Decline reason / notes") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            if (declineReason.isBlank()) {
                                toast("Please provide a decline reason")
                                return@Button
                            }
                            busy = true
                            ApiService.adminDeclinePayment(token, invoiceId, declineReason) { result ->
                                busy = false
                                result.onSuccess {
                                    toast("Payment declined with reason.")
                                    showDecline = false
                                    declineReason = ""
                                    onChanged()
                                }.onFailure { err ->
                                    toast(err.message ?: "Failed to decline payment")
                                }
                            }
                        },
                        enabled = !busy && declineReason.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Confirm Decline") }
                }
            }
        } else {
            OutlinedButton(
                onClick = { picker.launch(arrayOf("application/pdf", "image/png", "image/jpeg")) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "Uploading..." else if (term.receipts.isNotEmpty()) "Re-upload receipt" else "Upload receipt") }
        }
    }
}

@Composable
private fun CicilanTerms(
    plan: ProjectInstallmentRequestDto,
    token: String? = null,
    isAdmin: Boolean = false,
    onReceiptsChanged: () -> Unit = {}
) {
    Text("Total project: ${cicilanMoney(plan.totalAmount)}", fontWeight = FontWeight.Bold)
    Text("Status: ${plan.status.uppercase()}")
    if (!plan.rejectionReason.isNullOrBlank())
        Text("Declined Reason: ${plan.rejectionReason}", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
    plan.installments.forEach { term ->
        HorizontalDivider()
        Text("Installment ${term.number} • ${term.dueDate}", fontWeight = FontWeight.SemiBold)
        val statusText = when {
            term.invoiceStatus == "paid" -> "paid"
            term.receipts.isNotEmpty() -> "Pending Admin Approval"
            else -> term.invoiceStatus ?: "Waiting for Admin"
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                cicilanMoney(term.amount),
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                statusText,
                color = when (statusText) {
                    "Pending Admin Approval" -> Color(0xFFD32F2F)
                    "paid" -> Color(0xFF0E9F6E)
                    else -> Color.DarkGray
                },
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (term.invoiceNumber != null) Text("Invoice: ${term.invoiceNumber}", fontSize = 12.sp)
        if (token != null && plan.status == "approved") InstallmentReceiptSection(token, term, isAdmin, onReceiptsChanged)
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun IntegraProjectInstallmentsDialog(
    token: String,
    projectId: Long,
    role: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var plan by remember(projectId) { mutableStateOf<ProjectInstallmentRequestDto?>(null) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var monthsText by remember { mutableStateOf("3") }
    var firstDue by remember { mutableStateOf(LocalDate.now(ZoneId.of("Asia/Jakarta")).plusDays(7).toString()) }
    var notes by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var loadFailed by remember(projectId) { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val isAdmin = role.lowercase() == "admin"

    LaunchedEffect(token, projectId, refresh) {
        loading = true
        loadFailed = false
        try {
            val response = App.retrofitService.getProjectInstallments("Bearer $token", projectId)
            if (response.isSuccessful) {
                // HTTP 204 = belum ada pengajuan. Jangan dianggap sebagai kegagalan.
                plan = response.body()
                message = ""
            } else if (response.code() == 404) {
                plan = null
                loadFailed = false
                message = ""
            } else {
                plan = null
                loadFailed = true
                val errorString = response.errorBody()?.string()
                var parsedMessage: String? = null
                if (!errorString.isNullOrBlank()) {
                    try {
                        val json = org.json.JSONObject(errorString)
                        parsedMessage = json.optString("message", json.optString("error"))
                        if (parsedMessage.isNullOrBlank()) parsedMessage = null
                    } catch (_: Exception) {}
                }
                message = "Failed to load installments (HTTP ${response.code()})"
            }
        } catch (e: Exception) {
            loadFailed = true
            message = e.message ?: "Failed to load installment plan"
        } finally { loading = false }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        containerColor = Color.White
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Project Installments", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(16.dp))
                if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
                if (!loading && plan != null) CicilanTerms(plan!!, token, isAdmin) { refresh++ }
                if (!loading && !loadFailed && isAdmin && plan != null && plan?.status == "pending") {
                    var rejectReason by remember { mutableStateOf("") }
                    var showingRejectField by remember { mutableStateOf(false) }
                    Spacer(Modifier.height(8.dp))
                    Text("⚠️ PENDING ADMIN APPROVAL", color = Color(0xFFD32F2F), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                saving = true
                                scope.launch {
                                    try {
                                        App.retrofitService.reviewProjectInstallments("Bearer $token", plan!!.id, ReviewProjectInstallmentsRequest("approve", null))
                                        refresh++
                                    } catch (e: Exception) { message = e.message ?: "Failed to approve" }
                                    finally { saving = false }
                                }
                            },
                            enabled = !saving,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0E9F6E)),
                            modifier = Modifier.weight(1f)
                        ) { Text("Approve Plan") }

                        OutlinedButton(
                            onClick = { showingRejectField = !showingRejectField },
                            enabled = !saving,
                            modifier = Modifier.weight(1f)
                        ) { Text("Decline Plan") }
                    }
                    if (showingRejectField) {
                        OutlinedTextField(
                            value = rejectReason,
                            onValueChange = { rejectReason = it.take(500) },
                            label = { Text("Decline reason") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                saving = true
                                scope.launch {
                                    try {
                                        App.retrofitService.reviewProjectInstallments("Bearer $token", plan!!.id, ReviewProjectInstallmentsRequest("reject", rejectReason))
                                        refresh++
                                    } catch (e: Exception) { message = e.message ?: "Failed to decline" }
                                    finally { saving = false }
                                }
                            },
                            enabled = !saving && rejectReason.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Confirm Decline") }
                    }
                }
                if (!loading && !loadFailed && !isAdmin && (plan == null || plan?.status == "rejected")) {
                    Text("The agent determines the installment schedule. Admin will verify before monthly invoices are created.")
                    OutlinedTextField(
                        value = monthsText,
                        onValueChange = { value -> monthsText = value.filter { it.isDigit() }.take(2) },
                        label = { Text("Number of installments (2–12 months)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(onClick = {
                        val now = LocalDate.now(ZoneId.of("Asia/Jakarta"))
                        val selected = runCatching { LocalDate.parse(firstDue) }.getOrDefault(now.plusDays(7))
                        DatePickerDialog(context, { _, year, month, day ->
                            firstDue = LocalDate.of(year, month + 1, day).toString()
                        }, selected.year, selected.monthValue - 1, selected.dayOfMonth).apply {
                            datePicker.minDate = now.atStartOfDay(ZoneId.of("Asia/Jakarta")).toInstant().toEpochMilli()
                        }.show()
                    }, modifier = Modifier.fillMaxWidth()) { Text("First installment due date: $firstDue") }
                    OutlinedTextField(
                        value = notes, onValueChange = { notes = it.take(500) },
                        label = { Text("Client agreement notes (optional)") },
                        modifier = Modifier.fillMaxWidth(), maxLines = 3
                    )
                    Button(
                        onClick = {
                            val months = monthsText.toIntOrNull()
                            if (months == null || months !in 2..12) {
                                message = "Number of installments must be between 2 and 12"
                            } else {
                                saving = true
                                scope.launch {
                                    try {
                                        App.retrofitService.proposeProjectInstallments(
                                            "Bearer $token", projectId,
                                            SubmitProjectInstallmentsRequest(months, firstDue, notes)
                                        )
                                        refresh++
                                    } catch (e: retrofit2.HttpException) {
                                        val errorString = e.response()?.errorBody()?.string()
                                        var parsedMessage: String? = null
                                        if (!errorString.isNullOrBlank()) {
                                            try {
                                                val json = org.json.JSONObject(errorString)
                                                parsedMessage = json.optString("message", json.optString("error"))
                                                if (parsedMessage.isNullOrBlank()) parsedMessage = null
                                            } catch (_: Exception) {
                                                // ignore
                                            }
                                        }
                                        message = parsedMessage ?: "Failed to submit installments (HTTP ${e.code()})"
                                    } catch (e: Exception) {
                                        message = e.message ?: "Failed to submit installments"
                                    }
                                    finally { saving = false }
                                }
                            }
                        }, enabled = !saving, modifier = Modifier.fillMaxWidth()
                    ) { Text(if (saving) "Saving..." else "Submit Installment to Admin") }
                }
                var showAllRequestsDialog by remember { mutableStateOf(false) }
                if (!loading && !loadFailed && plan == null && isAdmin) {
                    Text("No installment schedule created for this project yet.")
                    OutlinedButton(
                        onClick = { showAllRequestsDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("View All Agent Installment Requests") }
                }
                if (showAllRequestsDialog) {
                    IntegraAdminInstallmentRequestsDialog(
                        token = token,
                        onDismiss = { showAllRequestsDialog = false },
                        onApproved = { refresh++ }
                    )
                }
                if (!loading && loadFailed) TextButton(onClick = { refresh++ }) { Text("Retry") }
            }
            Spacer(Modifier.height(24.dp))
            Button(onClick = onDismiss, enabled = !saving, modifier = Modifier.fillMaxWidth()) { Text("Close") }
            Spacer(Modifier.height(32.dp))
        }
    }

@Composable
fun IntegraAdminInstallmentRequestsDialog(token: String, onDismiss: () -> Unit, onApproved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var requests by remember { mutableStateOf<List<ProjectInstallmentRequestDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var busyId by remember { mutableStateOf<Long?>(null) }
    var error by remember { mutableStateOf("") }
    var rejectId by remember { mutableStateOf<Long?>(null) }
    var reason by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(token, refresh) {
        loading = true
        try { requests = App.retrofitService.getPendingProjectInstallments("Bearer $token"); error = "" }
        catch (e: retrofit2.HttpException) {
            val errorString = e.response()?.errorBody()?.string()
            var parsedMessage: String? = null
            if (!errorString.isNullOrBlank()) {
                try {
                    val json = org.json.JSONObject(errorString)
                    parsedMessage = json.optString("message", json.optString("error"))
                    if (parsedMessage.isNullOrBlank()) parsedMessage = null
                } catch (_: Exception) {}
            }
            error = parsedMessage ?: "Failed to load requests (HTTP ${e.code()})"
        } catch (e: Exception) { error = e.message ?: "Failed to load requests" }
        finally { loading = false }
    }
    fun review(requestId: Long, decision: String) {
        busyId = requestId
        scope.launch {
            try {
                App.retrofitService.reviewProjectInstallments(
                    "Bearer $token", requestId, ReviewProjectInstallmentsRequest(decision, if (decision == "reject") reason else null)
                )
                rejectId = null
                reason = ""
                refresh++
                if (decision == "approve") onApproved()
            } catch (e: retrofit2.HttpException) {
                val errorString = e.response()?.errorBody()?.string()
                var parsedMessage: String? = null
                if (!errorString.isNullOrBlank()) {
                    try {
                        val json = org.json.JSONObject(errorString)
                        parsedMessage = json.optString("message", json.optString("error"))
                        if (parsedMessage.isNullOrBlank()) parsedMessage = null
                    } catch (_: Exception) {}
                }
                error = parsedMessage ?: "Failed to update status (HTTP ${e.code()})"
            } catch (e: Exception) { error = e.message ?: "Failed to update status" }
            finally { busyId = null }
        }
    }
    AlertDialog(
        onDismissRequest = { if (busyId == null) onDismiss() },
        title = { Text("Agent Installment Requests") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                if (!loading && requests.isEmpty()) Text("No installment requests pending.")
                requests.forEach { req ->
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${req.projectCode} • ${req.agentCode ?: "Agent"}", fontWeight = FontWeight.Bold)
                            CicilanTerms(req, token, isAdmin = true)
                            if (req.notes.isNotBlank()) Text("Note: ${req.notes}")
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(onClick = { review(req.id, "approve") }, enabled = busyId == null) { Text("Approve") }
                                OutlinedButton(onClick = { rejectId = req.id }, enabled = busyId == null) { Text("Decline") }
                            }
                            if (rejectId == req.id) {
                                OutlinedTextField(value = reason, onValueChange = { reason = it.take(500) }, label = { Text("Decline reason") }, modifier = Modifier.fillMaxWidth())
                                TextButton(onClick = { review(req.id, "reject") }, enabled = busyId == null) { Text("Confirm Decline") }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, enabled = busyId == null) { Text("Close") } }
    )
}
