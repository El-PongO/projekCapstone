package com.example.projectcapstone

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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

@Composable
fun IntegraProjectProgressDialog(
    token: String,
    projectId: Long,
    onDismiss: () -> Unit
) {
    IntegraProjectWorkspaceDialog(projectId = projectId, token = token, onDismiss = onDismiss)
}
