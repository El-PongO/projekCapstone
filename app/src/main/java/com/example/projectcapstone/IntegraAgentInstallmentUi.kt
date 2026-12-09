package com.example.projectcapstone

import android.app.DatePickerDialog
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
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
                            } ?: throw IllegalStateException("File tujuan tidak dapat dibuka")
                        }
                    }
                    toast("Bukti pembayaran disimpan")
                } catch (e: Exception) {
                    toast(e.message ?: "Gagal mengunduh bukti")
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
                    else -> throw IllegalArgumentException("Hanya file PDF, PNG, atau JPEG yang didukung")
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
                    } ?: throw IllegalArgumentException("File tidak dapat dibuka")
                }
                if (bytes.size > maxBytes) throw IllegalArgumentException("Ukuran maksimal 5MB")
                val part = MultipartBody.Part.createFormData(
                    "file", "bukti_cicilan_${term.number}_${System.currentTimeMillis()}.$ext",
                    bytes.toRequestBody(mime.toMediaTypeOrNull())
                )
                App.retrofitService.uploadInstallmentReceipt(
                    "Bearer $token", invoiceId, part, "".toRequestBody("text/plain".toMediaTypeOrNull())
                )
                toast("Bukti pembayaran berhasil diunggah")
                onChanged()
            } catch (e: Exception) {
                toast(e.message ?: "Gagal mengunggah bukti pembayaran")
            } finally { busy = false }
        }
    }

    if (term.receipts.isEmpty()) Text("Belum ada bukti pembayaran.", style = MaterialTheme.typography.bodySmall)
    term.receipts.forEach { receipt ->
        Column {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(
                    "Bukti: ${receipt.filename}",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall
                )
                TextButton(onClick = {
                    pendingDownload = receipt
                    saveReceipt.launch(receipt.filename.replace(Regex("[^A-Za-z0-9._-]"), "_"))
                }) { Text("Unduh") }
            }
            if (receipt.note.isNotBlank()) Text("Catatan: ${receipt.note}", style = MaterialTheme.typography.bodySmall)
        }
    }
    if (term.invoiceStatus != "paid") {
        OutlinedButton(
            onClick = { picker.launch(arrayOf("application/pdf", "image/png", "image/jpeg")) },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "Mengunggah..." else "Unggah bukti pembayaran") }
    }
}

@Composable
private fun CicilanTerms(
    plan: ProjectInstallmentRequestDto,
    token: String? = null,
    onReceiptsChanged: () -> Unit = {}
) {
    Text("Total proyek: ${cicilanMoney(plan.totalAmount)}", fontWeight = FontWeight.Bold)
    Text("Status: ${plan.status.uppercase()}")
    if (!plan.rejectionReason.isNullOrBlank())
        Text("Alasan ditolak: ${plan.rejectionReason}")
    plan.installments.forEach { term ->
        HorizontalDivider()
        Text("Cicilan ${term.number} • ${term.dueDate}", fontWeight = FontWeight.SemiBold)
        Text("${cicilanMoney(term.amount)}  •  ${term.invoiceStatus ?: "Menunggu Admin"}")
        if (term.invoiceNumber != null) Text("Invoice: ${term.invoiceNumber}")
        if (token != null && plan.status == "approved") InstallmentReceiptSection(token, term, onReceiptsChanged)
    }
}

@Composable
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
            } else {
                plan = null
                loadFailed = true
                message = "Gagal memuat cicilan (HTTP ${response.code()})"
            }
        } catch (e: Exception) {
            loadFailed = true
            message = e.message ?: "Gagal memuat rencana cicilan"
        } finally { loading = false }
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("Cicilan Pembayaran Proyek") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
                if (!loading && plan != null) CicilanTerms(plan!!, token) { refresh++ }
                if (!loading && !loadFailed && !isAdmin && (plan == null || plan?.status == "rejected")) {
                    Text("Agen pemilik proyek menentukan jadwal cicilan. Admin akan memverifikasi sebelum invoice bulanan dibuat.")
                    OutlinedTextField(
                        value = monthsText,
                        onValueChange = { value -> monthsText = value.filter { it.isDigit() }.take(2) },
                        label = { Text("Jumlah cicilan (2–12 bulan)") },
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
                    }, modifier = Modifier.fillMaxWidth()) { Text("Jatuh tempo pertama: $firstDue") }
                    OutlinedTextField(
                        value = notes, onValueChange = { notes = it.take(500) },
                        label = { Text("Catatan kesepakatan klien (opsional)") },
                        modifier = Modifier.fillMaxWidth(), maxLines = 3
                    )
                    Button(
                        onClick = {
                            val months = monthsText.toIntOrNull()
                            if (months == null || months !in 2..12) {
                                message = "Jumlah cicilan harus antara 2 dan 12 bulan"
                            } else {
                                saving = true
                                scope.launch {
                                    try {
                                        App.retrofitService.proposeProjectInstallments(
                                            "Bearer $token", projectId,
                                            SubmitProjectInstallmentsRequest(months, firstDue, notes)
                                        )
                                        refresh++
                                    } catch (e: Exception) { message = e.message ?: "Gagal mengajukan cicilan" }
                                    finally { saving = false }
                                }
                            }
                        }, enabled = !saving, modifier = Modifier.fillMaxWidth()
                    ) { Text(if (saving) "Menyimpan..." else "Ajukan Cicilan ke Admin") }
                }
                if (!loading && !loadFailed && plan == null && isAdmin) Text("Belum ada pengajuan cicilan untuk proyek ini.")
                if (!loading && loadFailed) TextButton(onClick = { refresh++ }) { Text("Coba lagi") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text("Tutup") } }
    )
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
        catch (e: Exception) { error = e.message ?: "Gagal memuat pengajuan" }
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
            } catch (e: Exception) { error = e.message ?: "Gagal mengubah status" }
            finally { busyId = null }
        }
    }
    AlertDialog(
        onDismissRequest = { if (busyId == null) onDismiss() },
        title = { Text("Pengajuan Cicilan Agen") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                if (!loading && requests.isEmpty()) Text("Tidak ada pengajuan cicilan menunggu persetujuan.")
                requests.forEach { req ->
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${req.projectCode} • ${req.agentCode ?: "Agen"}", fontWeight = FontWeight.Bold)
                            CicilanTerms(req)
                            if (req.notes.isNotBlank()) Text("Catatan: ${req.notes}")
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(onClick = { review(req.id, "approve") }, enabled = busyId == null) { Text("Setujui") }
                                OutlinedButton(onClick = { rejectId = req.id }, enabled = busyId == null) { Text("Tolak") }
                            }
                            if (rejectId == req.id) {
                                OutlinedTextField(value = reason, onValueChange = { reason = it.take(500) }, label = { Text("Alasan penolakan") }, modifier = Modifier.fillMaxWidth())
                                TextButton(onClick = { review(req.id, "reject") }, enabled = busyId == null) { Text("Konfirmasi Tolak") }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, enabled = busyId == null) { Text("Tutup") } }
    )
}
