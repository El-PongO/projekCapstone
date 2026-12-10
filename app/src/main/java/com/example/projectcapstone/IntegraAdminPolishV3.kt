package com.example.projectcapstone

import androidx.compose.foundation.clickable
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Context khusus Admin. Tidak mengubah navigation Upline/Downline.
val LocalIntegraAdminNav = compositionLocalOf<((AdminPage) -> Unit)?> { null }

private val V3Border = Color(0xFFE4EBF5)
private val V3Blue = Color(0xFF1458ED)

/**
 * Card Admin yang tidak memakai outline hitam dari mockup.
 * Signature sengaja kompatibel dengan LeftAccentCard untuk patch UI tanpa mengubah callback/API.
 */
@Composable
fun AdminV3AccentCard(
    accentColor: Color,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    leftBorderWidth: Dp = 4.dp,
    rightBorderWidth: Dp = 0.dp,
    contentPadding: PaddingValues = PaddingValues(12.dp),
    content: @Composable BoxScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(cornerRadius.coerceAtLeast(10.dp)),
        color = Color.White,
        border = BorderStroke(1.dp, V3Border),
        shadowElevation = 3.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRect(
                        color = accentColor,
                        size = Size(leftBorderWidth.toPx().coerceAtMost(size.width), size.height)
                    )
                }
                .fillMaxHeight()
                .padding(start = leftBorderWidth, end = rightBorderWidth)
                .padding(contentPadding),
            content = content
        )
    }
}

@Composable
fun AdminV3EmptyState(message: String) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
        color = Color(0xFFF5F8FD),
        shape = RoundedCornerShape(18.dp)
    ) {
        Text(
            message,
            modifier = Modifier.padding(20.dp),
            fontSize = 13.sp,
            color = Color(0xFF6D7C92)
        )
    }
}

/** Row for summary cards: both cards share the height of the taller one so text never gets clipped. */
@Composable
fun AdminStatRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(horizontal = 14.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = content
    )
}

@Composable
fun RowScope.AdminStatCard(accentColor: Color, label: String, value: String, onClick: (() -> Unit)? = null) {
    AdminV3AccentCard(
        accentColor = accentColor,
        modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 70.dp).let {
            if (onClick != null) it.clickable { onClick() } else it
        },
        cornerRadius = 14.dp,
        leftBorderWidth = 4.dp,
        contentPadding = PaddingValues(10.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                label,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = Color.Black,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            Text(
                value,
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.Black,
                textAlign = TextAlign.End,
                modifier = Modifier.fillMaxWidth().basicMarquee(),
                maxLines = 1
            )
        }
    }
}
