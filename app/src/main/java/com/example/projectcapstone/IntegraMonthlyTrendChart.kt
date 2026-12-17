package com.example.projectcapstone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Grafik jumlah proyek dibuat per bulan; seluruh titik berasal dari API Admin overview. */
@Composable
fun IntegraMonthlyTrendChart(trend: List<MonthlyProjectTrendDto>) {
    if (trend.isEmpty()) {
        Text("Project trend data not available yet.", fontSize = 13.sp, color = Color.Gray)
        return
    }
    val count = trend.sumOf { it.count }
    val maxCount = (trend.maxOfOrNull { it.count } ?: 0).coerceAtLeast(1)
    val blue = Color(0xFF1C63F2)
    val gridColor = Color(0xFFE8EDF5)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("$count projects created in the last ${trend.size} months", fontSize = 12.sp, color = Color(0xFF64748B))
        Canvas(modifier = Modifier.fillMaxWidth().height(142.dp)) {
            val left = 10.dp.toPx()
            val right = size.width - 10.dp.toPx()
            val top = 16.dp.toPx()
            val bottom = size.height - 16.dp.toPx()
            val availableHeight = (bottom - top).coerceAtLeast(1f)
            val availableWidth = (right - left).coerceAtLeast(1f)
            for (i in 0..3) {
                val y = top + availableHeight * i / 3f
                drawLine(gridColor, Offset(left, y), Offset(right, y), strokeWidth = 1.dp.toPx())
            }
            val coords = trend.mapIndexed { index, item ->
                val x = left + availableWidth * index / (trend.size - 1).coerceAtLeast(1)
                val y = bottom - (item.count.toFloat() / maxCount) * availableHeight
                Offset(x, y)
            }
            coords.zipWithNext().forEach { (a, b) ->
                drawLine(blue, a, b, strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            }
            coords.forEach { point ->
                drawCircle(Color.White, radius = 5.dp.toPx(), center = point)
                drawCircle(blue, radius = 3.5.dp.toPx(), center = point)
            }
        }
        Row(Modifier.fillMaxWidth()) {
            val monthLabels = listOf("Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des")
            trend.forEach { item ->
                val monthNum = item.month.substringAfter('-').toIntOrNull()
                val label = monthNum?.takeIf { it in 1..12 }?.let { monthLabels[it - 1] } ?: item.month
                Text(label, modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                    fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Color(0xFF64748B))
            }
        }
    }
}
