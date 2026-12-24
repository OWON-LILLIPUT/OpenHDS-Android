package local.openhds.mobile

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ScopeSegmentedChoice(
    label: String, selected: String, options: List<String>,
    groupLabel: String = label, select: (String) -> Unit
) {
    val selectedIndex = options.indexOfFirst { it.equals(selected, ignoreCase = true) }
    val title = if (selectedIndex >= 0 || selected.isBlank()) label else "$label · $selected"
    val optionStyle = MaterialTheme.typography.button.copy(fontSize = 14.sp)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val focusRequesters = remember(options) { List(options.size) { FocusRequester() } }
    var keyboardIndex by remember(options) { mutableStateOf<Int?>(null) }

    ScopeChoiceRow(title) {
        val focusIndex = keyboardIndex ?: selectedIndex.coerceAtLeast(0)
        val nextKey = if (rtl) Key.DirectionLeft else Key.DirectionRight
        val previousKey = if (rtl) Key.DirectionRight else Key.DirectionLeft
        BoxWithConstraints(Modifier.fillMaxSize().focusGroup().selectableGroup()
            .semantics { contentDescription = groupLabel }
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
            }) {
            val measurer = rememberTextMeasurer()
            val widest = remember(options, optionStyle, measurer) {
                options.maxOf { measurer.measure(it, optionStyle, softWrap = false).size.width }
            }
            val available = with(LocalDensity.current) { (maxWidth / options.size - 12.dp).toPx() }
            val style = optionStyle.copy(fontSize = optionStyle.fontSize * (available / widest).coerceIn(.5f, 1f))
            if (selectedIndex >= 0) {
                val position by animateFloatAsState(selectedIndex.toFloat(),
                    spring(dampingRatio = .9f, stiffness = 900f),
                    visibilityThreshold = .001f, label = label)
                Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(1f / options.size).graphicsLayer {
                    val offset = position.coerceIn(0f, options.lastIndex.toFloat())
                    translationX = (if (rtl) -1 else 1) * size.width * offset
                }.padding(horizontal = 4.dp).scopeChoiceThumb())
            }
            LaunchedEffect(keyboardIndex) {
                keyboardIndex?.let { focusRequesters[it].requestFocus() }
            }
            Row(Modifier.fillMaxSize()) {
                options.forEachIndexed { index, option ->
                    ScopeSegment(option, index == selectedIndex, style,
                        Modifier.weight(1f).focusRequester(focusRequesters[index])
                            .focusProperties { canFocus = index == focusIndex }) { select(option) }
                }
            }
        }
    }
}

@Composable
private fun ScopeSegment(label: String, selected: Boolean, style: TextStyle, modifier: Modifier, select: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val scale by animateFloatAsState(if (pressed) .96f else 1f, tween(90), label = "Press")
    val textColor by animateColorAsState(if (selected || hovered || pressed) accent else muted, tween(150), label = label)
    Box(modifier.fillMaxHeight()
        .onPreviewKeyEvent { event ->
            if (event.key != Key.Spacebar || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed) {
                return@onPreviewKeyEvent false
            }
            if (event.type == KeyEventType.KeyUp) select()
            true
        }
        .selectable(selected = selected, interactionSource = interaction, indication = null,
            role = Role.RadioButton, onClick = select), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().padding(horizontal = 4.dp, vertical = 7.dp).clip(CircleShape)
            .then(if (focused) Modifier.border(2.dp, accent, CircleShape) else Modifier))
        Text(label, Modifier.graphicsLayer { scaleX = scale; scaleY = scale }, color = textColor,
            style = style, maxLines = 1, softWrap = false, textAlign = TextAlign.Center)
    }
}
