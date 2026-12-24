package local.openhds.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

@Composable
internal fun ScopeWaveformCard(
    screen: Screen?, expand: (() -> Unit)? = null, syncing: Boolean = false,
    view: ScopeInspection = remember { ScopeInspection() },
    measurements: ScopeMeasurements = remember { ScopeMeasurements(initiallyCollapsed = true) },
    trigger: TriggerMotion? = null, waiting: Boolean = false, pendingLevel: String? = null
) {
    val frame = screen?.let(view::displayed)
    val channel = frame?.let(view::channel) ?: -1
    val span = view.measure
    if (screen != null) {
        SideEffect {
            measurements.selectChannel(channel)
            measurements.inspecting = span != null
        }
        DisposableEffect(measurements) {
            onDispose {
                measurements.open = false
                measurements.inspecting = false
            }
        }
    }
    InstrumentDisplay(edgeToEdge = true) {
        if (frame != null && expand != null) {
            Box(Modifier.padding(horizontal = 12.dp)) {
                CardTools(frame, channel, view, measurements, expand)
            }
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(frame.rate, Modifier.weight(1f), color = muted, fontSize = 13.sp, style = scopeReadingStyle)
                val status = when {
                    span != null -> "定格测量"
                    syncing -> "设置同步中"
                    view.time.zoom != 1f || view.vertical.any { it.zoom != 1f } ->
                        if (frame.running) "视图缩放 · 运行中" else "视图缩放 · 已暂停"
                    frame.running -> "运行中"
                    else -> "已暂停"
                }
                StatusBadge(status, color = when {
                    span != null || syncing -> accent
                    frame.running -> ColorRunning
                    else -> traceColors.first()
                }, modifier = Modifier.widthIn(max = 174.dp))
            }
        } else Text("波形", Modifier.padding(start = 14.dp).heightIn(min = 60.dp), color = ink, fontSize = 19.sp)
        Box(Modifier.fillMaxWidth().padding(horizontal = 1.dp).aspectRatio(1.5f)
            .background(plotBackground), contentAlignment = Alignment.Center) {
            if (screen == null || frame == null || channel < 0) {
                Text(if (screen == null) "正在读取波形" else "通道已关闭",
                    Modifier.padding(12.dp), color = muted, fontSize = 14.sp)
            } else {
                // Only the dedicated settings below the card can write to the device.
                ScopePlot(screen, view, null, "复位视图", view::reset, false,
                    card = true, preview = measurements.preview)
                if (span == null && trigger != null) {
                    TriggerGuide(frame, view, trigger, !waiting && !syncing, pendingLevel)
                }
                if (span == null) {
                    ScopeMeasurementTray(frame, measurements, channel, false, Modifier)
                }
            }
        }
        if (frame != null) {
            if (span != null) ScopeCursorReadings(frame.channels.getOrNull(channel), span)
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 2.dp).selectableGroup()) {
                val itemWidth = maxWidth.value / frame.channels.size.coerceAtLeast(1) / LocalDensity.current.fontScale
                val stacked = itemWidth < 136
                val tight = !stacked && itemWidth < 158
                @Composable fun Channel(index: Int, modifier: Modifier) {
                    val trace = frame.channels[index]
                    val active = index == channel
                    val tint = traceColors[index]
                    val shape = RoundedCornerShape(12.dp)
                    Box(modifier.clip(shape).background(tint.copy(alpha = if (active) .075f else 0f))
                        .selectable(active, enabled = trace.data.isNotEmpty(), role = Role.RadioButton) {
                            view.selected = index
                        }.heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                        contentAlignment = Alignment.CenterStart) {
                        if (active) Box(Modifier.width(3.dp).height(32.dp).background(tint, shape))
                        Box(Modifier.padding(start = if (tight) 6.dp else 10.dp)) {
                            ScopeTraceReading(trace, tint, view.vertical[index], tight)
                        }
                    }
                }
                if (stacked) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    frame.channels.indices.forEach { Channel(it, Modifier.fillMaxWidth()) }
                } else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    frame.channels.indices.forEach { Channel(it, Modifier.weight(1f).fillMaxHeight()) }
                }
            }
            if (measurements.open) {
                Dialog(onDismissRequest = { measurements.open = false }) {
                    BoxWithConstraints(Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
                        val limit = maxHeight * .84f
                        val short = limit < (190 + 45 * LocalDensity.current.fontScale).dp
                        Surface(Modifier.heightIn(max = limit), border = BorderStroke(1.dp, panelLine),
                            color = measurementSurface, shape = panelShape) {
                            MeasurementPanel(frame, measurements, Modifier, compact = true, short = short)
                        }
                    }
                }
            }
        }
    }
}

private val ColorRunning = androidx.compose.ui.graphics.Color(0xff77e6aa)

@Composable
private fun CardTools(frame: Screen, channel: Int, view: ScopeInspection, measurements: ScopeMeasurements,
                      expand: () -> Unit) {
    val span = view.measure
    val timebase = view.time.division(frame.timebase, "s")
    @Composable fun RowScope.tools() {
        ScopeButton("复位视图", ::resetIcon, view::reset)
        ScopeButton(if (span == null) "开启游标" else "关闭游标",
            { canvas, tint -> cursorIcon(canvas, if (span != null) cursorTint else tint) }, {
                if (span == null) view.start(frame, view.time.columnAt(.32f), view.time.columnAt(.68f))
                else view.measure = null
            }, enabled = channel >= 0)
        TextButton(onClick = {
            if (span != null) view.measure = null
            else {
                measurements.channel = channel
                measurements.open = true
            }
        }, enabled = channel >= 0, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text(if (span == null) "测量" else "返回", fontSize = 14.sp)
        }
        Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).scopeAction(true, "全屏查看波形", expand),
            contentAlignment = Alignment.Center) {
            Text("全屏", Modifier.background(accent.copy(alpha = .13f), RoundedCornerShape(12.dp))
                .padding(horizontal = 9.dp, vertical = 4.dp), color = accent, fontSize = 14.sp)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val font = LocalDensity.current.fontScale
        val stack = maxWidth < (128 + 146 * font).dp
        Column {
            if (stack) Text(timebase, color = ink, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                if (!stack) Text(timebase, Modifier.weight(1f), style = scopeReadingStyle,
                    color = ink, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                tools()
            }
        }
    }
}
