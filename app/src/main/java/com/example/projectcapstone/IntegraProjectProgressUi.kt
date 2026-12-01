package com.example.projectcapstone

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val ProgressGreen = Color(0xFF0E9F6E)

/** Read-only progress bar with optional detail message, shown on project cards. */
@Composable
fun ProjectProgressBar(percent: Int, message: String? = null, modifier: Modifier = Modifier) {
    val value = percent.coerceIn(0, 100)
    Column(modifier = modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Progress", fontSize = 10.sp, color = Color.Gray)
            Text("$value%", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = ProgressGreen)
        }
        Spacer(Modifier.height(3.dp))
        LinearProgressIndicator(
            progress = { value / 100f },
            modifier = Modifier.fillMaxWidth(),
            color = ProgressGreen,
            trackColor = Color(0xFFE3E8EF)
        )
        if (!message.isNullOrBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(message, fontSize = 10.sp, color = Color.DarkGray, maxLines = 2)
        }
    }
}

/** Everyone involved can view progress; only Upline (and Admin) can update it. */
@Composable
fun IntegraProjectProgressDialog(
    token: String,
    role: String,
    projectId: Long,
    onDismiss: () -> Unit,
    onUpdated: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var project by remember(projectId) { mutableStateOf<ProjectDto?>(null) }
    var percentText by remember(projectId) { mutableStateOf("") }
    var messageText by remember(projectId) { mutableStateOf("") }
    var error by remember(projectId) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val canEdit = role == "upline" || role == "admin"

    LaunchedEffect(projectId) {
        try {
            val p = App.retrofitService.getProjectDetail("Bearer $token", projectId).project
            project = p
            percentText = p.progressPercent.toString()
            messageText = p.progressMessage.orEmpty()
            error = ""
        } catch (e: Exception) { error = e.message ?: "Failed to load progress" }
    }
    val percent = percentText.toIntOrNull()
    val valid = percent != null && percent in 0..100

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Project Progress", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 450.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (project == null && error.isBlank()) CircularProgressIndicator()
                project?.let { p ->
                    Text(p.projectCode, fontWeight = FontWeight.SemiBold)
                    ProjectProgressBar(p.progressPercent, p.progressMessage)
                    if (p.progressMessage.isNullOrBlank()) {
                        Text("No progress notes yet.", fontSize = 12.sp, color = Color.Gray)
                    }
                    if (canEdit && !editing) {
                        Button(onClick = { editing = true }) { Text("Update progress") }
                    }
                    if (canEdit && editing) {
                        HorizontalDivider()
                        OutlinedTextField(
                            value = percentText,
                            onValueChange = { percentText = it.filter(Char::isDigit).take(3) },
                            label = { Text("Progress (%)") },
                            isError = percentText.isNotEmpty() && !valid,
                            supportingText = { Text("Whole number from 0 to 100") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = messageText,
                            onValueChange = { messageText = it.take(255) },
                            label = { Text("Progress details (short message)") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2
                        )
                        Button(
                            enabled = !busy && valid,
                            onClick = {
                                busy = true
                                scope.launch {
                                    try {
                                        project = App.retrofitService.updateProjectProgress(
                                            "Bearer $token", projectId,
                                            UpdateProgressRequest(percent!!, messageText.trim().ifBlank { null })
                                        )
                                        editing = false
                                        error = ""
                                        onUpdated()
                                    } catch (e: Exception) { error = e.message ?: "Failed to update progress" }
                                    finally { busy = false }
                                }
                            }
                        ) { Text("Save progress") }
                    }
                }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
