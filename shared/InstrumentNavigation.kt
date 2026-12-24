package local.openhds.mobile

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Reserve the bar's measured height, including wrapped labels at large font sizes.
@Composable
internal fun InstrumentFrame(
    page: Page, connected: Boolean, select: (Page) -> Unit,
    modifier: Modifier = Modifier, exitPreview: (() -> Unit)? = null, notice: String? = null,
    content: @Composable () -> Unit
) {
    Column(modifier.widthIn(max = 1080.dp).fillMaxSize()
        .padding(horizontal = 10.dp).padding(top = if (exitPreview == null) 12.dp else 4.dp, bottom = 6.dp)) {
        Box(Modifier.padding(horizontal = 5.dp)) { Header(connected, exitPreview) }
        Spacer(Modifier.height(if (exitPreview == null) 14.dp else 6.dp))
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            content()
            if (notice != null) OperationToast(notice, Modifier.align(Alignment.BottomCenter))
        }
        Spacer(Modifier.height(10.dp))
        InstrumentNavigation(page, connected, select)
    }
}

@Composable
private fun InstrumentNavigation(page: Page, connected: Boolean, select: (Page) -> Unit) {
    val target = page.ordinal.toFloat()
    val leading by animateFloatAsState(target, spring(.88f, 480f), label = "导航前缘")
    val trailing by animateFloatAsState(target, spring(.9f, 280f), label = "导航后缘")
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(panelLine))
        Box(Modifier.matchParentSize().clipToBounds()) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(1f / Page.entries.size)
                .graphicsLayer {
                    translationX = direction * size.width * (leading + trailing) / 2
                    scaleX = 1f + kotlin.math.abs(leading - trailing)
                }.background(Brush.verticalGradient(listOf(signalGreen.copy(alpha = .09f), Color.Transparent)))) {
                Box(Modifier.align(Alignment.TopCenter).width(42.dp).height(2.dp)
                    .background(signalGreen, RoundedCornerShape(1.dp)))
            }
        }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max).selectableGroup()) {
            for (item in Page.entries) {
                val selected = item == page
                val color = if (selected) signalGreen else muted
                Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 56.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .selectable(selected, enabled = connected, role = Role.Tab) {
                        if (!selected) select(item)
                    }.padding(top = 9.dp, bottom = 3.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.Top),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    InstrumentIcon(item, color, selected)
                    Text(item.label, color = color, fontSize = 13.sp, lineHeight = 17.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun InstrumentIcon(page: Page, tint: Color, active: Boolean) {
    Canvas(Modifier.size(26.dp)) {
        scale(size.width / 26f, pivot = Offset.Zero) {
            val stroke = Stroke(if (active) 2f else 1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun outline(x: Float, y: Float, w: Float, h: Float) {
                val origin = Offset(x, y)
                val bounds = Size(w, h)
                val radius = CornerRadius(3f)
                if (active) drawRoundRect(tint.copy(alpha = .12f), origin, bounds, radius)
                drawRoundRect(tint, origin, bounds, radius, style = stroke)
            }
            when (page) {
                Page.OSC -> {
                    outline(2f, 4f, 22f, 18f)
                    drawPath(Path().apply {
                        moveTo(5f, 16f)
                        lineTo(9f, 16f)
                        lineTo(9f, 10f)
                        lineTo(16f, 10f)
                        lineTo(16f, 16f)
                        lineTo(21f, 16f)
                    }, tint, style = stroke)
                }
                Page.DMM -> {
                    outline(5f, 2f, 16f, 22f)
                    drawRoundRect(tint, Offset(8f, 5f), Size(10f, 4f), CornerRadius(1f))
                    drawCircle(tint, 3.6f, Offset(13f, 16f), style = stroke)
                    drawLine(tint, Offset(13f, 16f), Offset(15.5f, 13.5f), stroke.width, StrokeCap.Round)
                }
                Page.AG -> {
                    drawCircle(tint, 10.8f, Offset(13f, 13f), style = stroke)
                    drawPath(Path().apply {
                        moveTo(5.5f, 13f)
                        cubicTo(8f, 6f, 10.5f, 6f, 13f, 13f)
                        cubicTo(15.5f, 20f, 18f, 20f, 20.5f, 13f)
                    }, tint, style = stroke)
                }
            }
        }
    }
}
