package com.example.projectcapstone

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val MAX_PREVIEW_PAGES = 30
private const val PREVIEW_WIDTH_PX = 1200

private fun renderPdfPages(file: File): List<Bitmap> {
    val pages = mutableListOf<Bitmap>()
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
        PdfRenderer(descriptor).use { renderer ->
            for (index in 0 until minOf(renderer.pageCount, MAX_PREVIEW_PAGES)) {
                renderer.openPage(index).use { page ->
                    val height = (PREVIEW_WIDTH_PX.toFloat() * page.height / page.width).toInt()
                    val bitmap = Bitmap.createBitmap(PREVIEW_WIDTH_PX, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(AndroidColor.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    pages += bitmap
                }
            }
        }
    }
    return pages
}

@Composable
fun PdfPreviewDialog(title: String, fileName: String, bytes: ByteArray, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var pages by remember(bytes) { mutableStateOf<List<Bitmap>>(emptyList()) }
    var error by remember(bytes) { mutableStateOf<String?>(null) }
    var loading by remember(bytes) { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(bytes) {
        loading = true
        try {
            pages = withContext(Dispatchers.IO) {
                val temp = File(context.cacheDir, "preview_${System.nanoTime()}.pdf")
                try {
                    temp.writeBytes(bytes)
                    renderPdfPages(temp)
                } finally {
                    temp.delete()
                }
            }
            error = null
        } catch (e: Exception) {
            error = e.message ?: "Unable to render the preview"
        } finally {
            loading = false
        }
    }

    fun save(share: Boolean) {
        if (saving) return
        saving = true
        ApiService.savePdf(context, fileName, bytes) { result ->
            saving = false
            result.onSuccess { saved ->
                if (share) {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "application/pdf"
                        putExtra(Intent.EXTRA_STREAM, saved.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(send, "Share $title"))
                } else {
                    Toast.makeText(context, "Saved to ${saved.path}", Toast.LENGTH_LONG).show()
                }
            }.onFailure { Toast.makeText(context, it.message ?: "Failed to save the file", Toast.LENGTH_LONG).show() }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF3A3F47)) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(shape = AppActionShape, onClick = onDismiss) { Text("Close") }
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when {
                        loading -> CircularProgressIndicator()
                        error != null -> Text(error!!, color = Color.White)
                        else -> LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            itemsIndexed(pages) { index, bitmap ->
                                Image(
                                    bitmap = bitmap.asImageBitmap(),
                                    contentDescription = "Page ${index + 1}",
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier.fillMaxWidth().background(Color.White)
                                )
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().background(Color.White).padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { save(false) }, enabled = !saving && !loading && error == null,
                        shape = AppActionShape, modifier = Modifier.weight(1f)
                    ) { Text("Save PDF") }
                    Button(
                        onClick = { save(true) }, enabled = !saving && !loading && error == null,
                        shape = AppActionShape, modifier = Modifier.weight(1f)
                    ) { Text("Share") }
                }
            }
        }
    }
}
