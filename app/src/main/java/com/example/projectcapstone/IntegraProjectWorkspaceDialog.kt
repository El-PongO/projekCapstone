package com.example.projectcapstone

import android.os.Environment
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
fun IntegraProjectWorkspaceDialog(projectId: Long, token: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<ProjectWorkspaceDto?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var tab by remember { mutableIntStateOf(0) }
    var newTitle by remember { mutableStateOf("") }
    var milestoneDueDate by remember { mutableStateOf<String?>(null) }
    var scheduleDate by remember { mutableStateOf<LocalDate?>(null) }
    var scheduleTime by remember { mutableStateOf<LocalTime?>(null) }
    var scheduleType by remember { mutableStateOf("followup") }
    var documentType by remember { mutableStateOf("other") }
    fun message(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    LaunchedEffect(token, projectId, refresh) {
        busy = true
        try {
            data = App.retrofitService.getProjectWorkspace("Bearer $token", projectId)
            error = null
        } catch (e: Exception) { error = e.message ?: "Failed to load workspace" }
        finally { busy = false }
    }
    LaunchedEffect(token, projectId, data?.workspaceLocked) {
        while (data?.workspaceLocked == true) {
            delay(15000)
            refresh++
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                val ext = when (mime) {
                    "application/pdf" -> "pdf"; "image/png" -> "png"; "image/jpeg" -> "jpg"
                    else -> throw IllegalArgumentException("Only PDF, PNG, or JPEG files are supported")
                }
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        while (out.size() <= 5 * 1024 * 1024) {
                            val read = input.read(buf)
                            if (read < 0) break
                            out.write(buf, 0, read)
                        }
                        out.toByteArray()
                    } ?: throw IllegalArgumentException("Unable to open document")
                }
                if (bytes.size > 5 * 1024 * 1024) throw IllegalArgumentException("Ukuran maksimal 5MB")
                val part = MultipartBody.Part.createFormData("file", "lampiran_${System.currentTimeMillis()}.$ext", bytes.toRequestBody(mime.toMediaTypeOrNull()))
                App.retrofitService.uploadProjectDocument("Bearer $token", projectId, part,
                    documentType.toRequestBody("text/plain".toMediaTypeOrNull()))
                message("Document uploaded successfully")
                refresh++
            } catch (e: Exception) { message(e.message ?: "Upload failed") }
            finally { busy = false }
        }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        containerColor = Color.White
    ) {
        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp).fillMaxWidth().verticalScroll(rememberScrollState())) {
            Text("Project Workspace #$projectId", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(16.dp))
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
                data?.let { overview ->
                    Text("Progress ${overview.progressPercent}% · ${overview.completedMilestones}/${overview.totalMilestones} milestones completed", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(progress = { overview.progressPercent / 100f }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(12.dp))
                    if (!overview.canEdit) {
                        Text("Anonymous summary. Downline notes and documents cannot be accessed.")
                        Spacer(Modifier.height(12.dp))
                        ProjectCommissionsContent(token, projectId)
                    } else {
                        if (overview.workspaceLocked) {
                            Text("Workspace updates are locked until Admin approves the deal.",
                                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        }
                        val tabs = listOf(
                            "Milestones" to Icons.Default.Flag,
                            "Schedule" to Icons.Default.Event,
                            "Documents" to Icons.Default.Description,
                            "Commissions" to Icons.Default.Payments
                        )
                        var dropdownExpanded by remember { mutableStateOf(false) }
                        
                        ExposedDropdownMenuBox(
                            expanded = dropdownExpanded,
                            onExpandedChange = { dropdownExpanded = !dropdownExpanded }
                        ) {
                            OutlinedTextField(
                                value = tabs[tab].first,
                                onValueChange = {},
                                modifier = Modifier.menuAnchor().fillMaxWidth(),
                                readOnly = true,
                                label = { Text("Workspace Action") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dropdownExpanded) }
                            )
                            ExposedDropdownMenu(
                                expanded = dropdownExpanded,
                                onDismissRequest = { dropdownExpanded = false }
                            ) {
                                tabs.forEachIndexed { index, (title, icon) ->
                                    DropdownMenuItem(
                                        text = { Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(title)
                                        } },
                                        onClick = { tab = index; dropdownExpanded = false }
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
when (tab) {
                            0 -> {
                                overview.milestones.forEach { item ->
                                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(
                                            checked = item.status == "completed",
                                            enabled = !busy && !overview.workspaceLocked,
                                            onCheckedChange = { checked ->
                                            scope.launch {
                                                busy = true
                                                try { App.retrofitService.updateProjectMilestone("Bearer $token", item.id, MilestoneStatusRequest(if (checked) "completed" else "pending")); refresh++ }
                                                catch (e: Exception) { message(e.message ?: "Update failed") }
                                                finally { busy = false }
                                            }
                                        })
                                        Column {
                                            Text(item.title, fontWeight = FontWeight.SemiBold)
                                            Text(item.status.replace('_', ' '), style = MaterialTheme.typography.bodySmall)
                                            item.dueDate?.let { Text("Deadline: $it", style = MaterialTheme.typography.bodySmall) }
                                        }
                                    }
                                    HorizontalDivider()
                                }
                                OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, label = { Text("New milestone") }, singleLine = true, enabled = !overview.workspaceLocked && !busy)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(shape = AppActionShape, enabled = !overview.workspaceLocked && !busy, onClick = {
                                        val initial = milestoneDueDate?.let { LocalDate.parse(it) } ?: LocalDate.now()
                                        DatePickerDialog(context, { _, year, month, day ->
                                            milestoneDueDate = LocalDate.of(year, month + 1, day).toString()
                                        }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
                                    }) { Text(milestoneDueDate ?: "Set deadline (optional)") }
                                    if (milestoneDueDate != null) {
                                        OutlinedButton(enabled = !overview.workspaceLocked && !busy, onClick = { milestoneDueDate = null }) { Text("Clear") }
                                    }
                                }
                                OutlinedButton(enabled = !overview.workspaceLocked && !busy && newTitle.isNotBlank(), onClick = {
                                    scope.launch {
                                        try { App.retrofitService.createProjectMilestone("Bearer $token", projectId, CreateMilestoneRequest(newTitle.trim(), milestoneDueDate)); newTitle = ""; milestoneDueDate = null; refresh++ }
                                        catch (e: Exception) { message(e.message ?: "Failed to create milestone") }
                                    }
                                }) { Text("Add milestone") }
                            }
                            1 -> {
                                Text("Follow-up", fontWeight = FontWeight.SemiBold)
                                overview.tasks.forEach { Text("• ${it.title} · ${formatWorkspaceSchedule(it.dueAt, ZoneId.systemDefault())}") }
                                Text("Meeting", fontWeight = FontWeight.SemiBold)
                                overview.meetings.forEach { Text("• ${it.meetingTitle} · ${formatWorkspaceSchedule(it.meetingAt, ZoneId.systemDefault())}") }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilterChip(selected = scheduleType == "followup", onClick = { scheduleType = "followup" }, label = { Text("Follow-up") })
                                    FilterChip(selected = scheduleType == "meeting", onClick = { scheduleType = "meeting" }, label = { Text("Meeting") })
                                }
                                OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, enabled = !overview.workspaceLocked && !busy,
                                    label = { Text(if (scheduleType == "meeting") "Judul meeting" else "Judul follow-up") })
                                OutlinedButton(shape = AppActionShape, modifier = Modifier.fillMaxWidth(), enabled = !overview.workspaceLocked && !busy, onClick = {
                                    val initial = scheduleDate ?: LocalDate.now()
                                    DatePickerDialog(context, { _, year, month, day ->
                                        scheduleDate = LocalDate.of(year, month + 1, day)
                                    }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
                                }) {
                                    Text(scheduleDate?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) ?: "Select date")
                                }
                                OutlinedButton(shape = AppActionShape, modifier = Modifier.fillMaxWidth(), enabled = !overview.workspaceLocked && !busy, onClick = {
                                    val initial = scheduleTime ?: LocalTime.now()
                                    TimePickerDialog(context, { _, hour, minute ->
                                        scheduleTime = LocalTime.of(hour, minute)
                                    }, initial.hour, initial.minute, true).show()
                                }) {
                                    Text(scheduleTime?.format(DateTimeFormatter.ofPattern("HH:mm")) ?: "Select time")
                                }
                                Text("Time zone: ${ZoneId.systemDefault().id}", style = MaterialTheme.typography.bodySmall)
                                OutlinedButton(enabled = !overview.workspaceLocked && !busy && newTitle.isNotBlank() && scheduleDate != null && scheduleTime != null, onClick = {
                                    val date = scheduleDate ?: return@OutlinedButton
                                    val time = scheduleTime ?: return@OutlinedButton
                                    val taskWhen = workspaceScheduleTimestamp(date, time, ZoneId.systemDefault())
                                    busy = true
                                    scope.launch {
                                        try {
                                            if (scheduleType == "meeting") App.retrofitService.createProjectMeeting("Bearer $token", projectId,
                                                CreateMeetingRequest(newTitle.trim(), taskWhen))
                                            else App.retrofitService.createProjectFollowUp("Bearer $token", projectId,
                                                CreateFollowUpRequest(newTitle.trim(), taskWhen))
                                            newTitle = ""; scheduleDate = null; scheduleTime = null; refresh++
                                        } catch (e: Exception) { message(e.message ?: "Failed to save schedule") }
                                        finally { busy = false }
                                    }
                                }) { Text(if (scheduleType == "meeting") "Add meeting" else "Add follow-up") }
                            }
                            2 -> {
                                overview.documents.forEach { doc ->
                                    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                                        Text(doc.originalFilename, fontWeight = FontWeight.SemiBold)
                                        FlowRow {
                                            OutlinedButton(onClick = {
                                                scope.launch {
                                                    try {
                                                        val body = App.retrofitService.downloadProjectDocument("Bearer $token", doc.id)
                                                        val folder = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                                                            ?: throw IllegalStateException("Storage is unavailable")
                                                        val safeName = doc.originalFilename.replace(Regex("[^A-Za-z0-9._-]"), "_")
                                                        val file = File(folder, "${doc.id}_$safeName")
                                                        withContext(Dispatchers.IO) { body.byteStream().use { input -> file.outputStream().use { output -> input.copyTo(output) } } }
                                                        message("Saved to the app Downloads folder: ${file.name}")
                                                    } catch (e: Exception) { message(e.message ?: "Download failed") }
                                                }
                                            }) { Text("Download") }
                                            OutlinedButton(enabled = !overview.workspaceLocked && !busy, onClick = {
                                                scope.launch {
                                                    try { App.retrofitService.deleteProjectDocument("Bearer $token", doc.id); refresh++ }
                                                    catch (e: Exception) { message(e.message ?: "Delete failed") }
                                                }
                                            }) { Text("Delete") }
                                        }
                                    }
                                    HorizontalDivider()
                                }
                                Text("Document type", fontWeight = FontWeight.SemiBold)
                                FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    listOf("other" to "Other", "contract" to "Contract", "nda" to "NDA").forEach { (key, label) ->
                                        FilterChip(selected = documentType == key, onClick = { documentType = key }, label = { Text(label) })
                                    }
                                }
                                OutlinedButton(enabled = !overview.workspaceLocked && !busy, onClick = { picker.launch(arrayOf("application/pdf", "image/png", "image/jpeg")) }) {
                                    Text("Upload PDF / PNG / JPG (max. 5 MB)")
                                }
                            }
                            else -> ProjectCommissionsContent(token, projectId)
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Close") }
            Spacer(Modifier.height(32.dp))
        }
    }
