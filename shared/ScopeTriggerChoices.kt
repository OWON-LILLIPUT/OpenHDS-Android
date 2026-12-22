package local.openhds.mobile

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScopeSegmentedChoice(
    label: String, selected: String, options: List<String>,
    groupLabel: String = label, select: (String) -> Unit
) {
    val selectedIndex = options.indexOfFirst { it.equals(selected, ignoreCase = true) }
    val title = if (selectedIndex >= 0 || selected.isBlank()) label else "$label · $selected"
    val titleStyle = MaterialTheme.typography.body1
    val optionStyle = MaterialTheme.typography.button.copy(fontSize = 14.sp)
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val titleWidth = with(density) { measurer.measure(title, titleStyle).size.width.toDp() }
    val segmentWidth = with(density) {
        maxOf(66.dp.roundToPx(), options.maxOf { measurer.measure(it, optionStyle).size.width } + 24.dp.roundToPx())
    }
    val rowWidth = with(density) { (segmentWidth * options.size).toDp() }
    val layoutDirection = LocalLayoutDirection.current

    val focusRequesters = remember(options) { List(options.size) { FocusRequester() } }
    var keyboardIndex by remember(options) { mutableStateOf<Int?>(null) }

    BoxWithConstraints(Modifier.fillMaxWidth().focusGroup()) {
        val focusIndex = keyboardIndex ?: selectedIndex.coerceAtLeast(0)
        val availableWidth = (maxWidth - scopeControlInset).coerceAtLeast(0.dp)
        val gap = 8.dp
        val stacked = rowWidth > availableWidth
        val inline = titleWidth + gap + rowWidth <= availableWidth
        val trackWidth = if (stacked) availableWidth else rowWidth
        val itemWidth = if (stacked) trackWidth else with(density) { segmentWidth.toDp() }
        val nextKey = when {
            stacked -> Key.DirectionDown
            layoutDirection == LayoutDirection.Ltr -> Key.DirectionRight
            else -> Key.DirectionLeft
        }
        val previousKey = when {
            stacked -> Key.DirectionUp
            layoutDirection == LayoutDirection.Ltr -> Key.DirectionLeft
            else -> Key.DirectionRight
        }

        Layout(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), content = {
            Text(title, color = ink, style = titleStyle)
            Box(
                Modifier.width(trackWidth).clip(segmentTrackShape).background(segmentTrackColor)
                    .selectableGroup().semantics { contentDescription = groupLabel }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        keyboardIndex = when (event.key) {
                            nextKey -> (focusIndex + 1) % options.size
                            previousKey -> (focusIndex + options.lastIndex) % options.size
                            Key.MoveHome -> 0
                            Key.MoveEnd -> options.lastIndex
                            else -> return@onPreviewKeyEvent false
                        }
                        true
                    }
            ) {
                if (selectedIndex >= 0) {
                    val position by animateFloatAsState(selectedIndex.toFloat(),
                        spring(dampingRatio = .86f, stiffness = 520f),
                        visibilityThreshold = .001f, label = label)
                    Box(Modifier.matchParentSize()) {
                        val segment = if (stacked) Modifier.fillMaxWidth().fillMaxHeight(1f / options.size)
                            else Modifier.width(itemWidth).fillMaxHeight()
                        Box(segment.graphicsLayer {
                            val offset = position.coerceIn(0f, options.lastIndex.toFloat())
                            val direction = if (layoutDirection == LayoutDirection.Ltr) 1 else -1
                            translationX = if (stacked) 0f else direction * size.width * offset
                            translationY = if (stacked) size.height * offset else 0f
                        }.padding(4.dp).shadow(1.dp, segmentSelectionShape).background(selectionFill))
                    }
                }
                LaunchedEffect(keyboardIndex) {
                    keyboardIndex?.let { focusRequesters[it].requestFocus() }
                }
                FlowRow(maxItemsInEachRow = if (stacked) 1 else options.size) {
                    options.forEachIndexed { index, option ->
                        ScopeSegment(option, index == selectedIndex, optionStyle,
                            Modifier.width(itemWidth).focusRequester(focusRequesters[index])
                                .focusProperties { canFocus = index == focusIndex }) { select(option) }
                    }
                }
            }
        }) { (labelContent, choiceContent), constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val track = choiceContent.measure(loose)
            val trackEnd = constraints.maxWidth - scopeControlInset.roundToPx()
            val labelSpace = if (inline) (trackEnd - track.width - gap.roundToPx()).coerceAtLeast(0)
                else constraints.maxWidth
            val header = labelContent.measure(loose.copy(maxWidth = labelSpace))
            val labelGap = 6.dp.roundToPx()
            val contentHeight = if (inline) maxOf(header.height, track.height) else header.height + labelGap + track.height
            val height = constraints.constrainHeight(contentHeight)
            layout(constraints.maxWidth, height) {
                header.placeRelative(0, if (inline) (height - header.height) / 2 else 0)
                track.placeRelative((trackEnd - track.width).coerceAtLeast(0),
                    if (inline) (height - track.height) / 2 else header.height + labelGap)
            }
        }
    }
}

@Composable
private fun ScopeSegment(label: String, selected: Boolean, style: TextStyle, modifier: Modifier, select: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .96f else 1f, tween(90), label = "Press")
    val textColor by animateColorAsState(if (selected) accent else muted, tween(150), label = label)
    Box(modifier.heightIn(min = 48.dp).clip(segmentTrackShape)
        .onPreviewKeyEvent { event ->
            if (event.key != Key.Spacebar || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed) {
                return@onPreviewKeyEvent false
            }
            if (event.type == KeyEventType.KeyUp) select()
            true
        }
        .selectable(selected = selected, interactionSource = interaction, indication = LocalIndication.current,
            role = Role.RadioButton, onClick = select), contentAlignment = Alignment.Center) {
        if (focused) Box(Modifier.matchParentSize().padding(2.dp).border(2.dp, accent, segmentSelectionShape))
        Text(label, Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }, color = textColor,
            style = style, textAlign = TextAlign.Center)
    }
}
