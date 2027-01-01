@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.onebreath

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
internal fun settingsInset() = with(LocalDensity.current) {
    if (LocalWindowInfo.current.containerSize.width.toDp() < 360.dp) 16.dp else 24.dp
}

/** Scrolling content never drags its parent. Only the handle can move the sheet. */
@Composable
fun SettingsSheet(
    onDismissRequest: () -> Unit,
    handleAction: (@Composable () -> Unit)? = null,
    leadingAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val density = LocalDensity.current
    val windowHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    val topInset = with(density) { WindowInsets.safeDrawing.getTop(this).toDp() }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismissRequest)
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var closing by remember { mutableStateOf(false) }
    val distance = with(density) { 56.dp.toPx() }
    val fling = with(density) { 1000.dp.toPx() }
    fun close() {
        if (closing) return
        closing = true
        scope.launch { state.hide(); dismiss() }
    }
    ModalBottomSheet(onDismissRequest = onDismissRequest, sheetState = state,
        sheetGesturesEnabled = false, containerColor = Panel,
        modifier = Modifier.graphicsLayer { translationY = dragOffset },
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }, dragHandle = null) {
        // Constrain content, not the Surface: the native anchors need the full window height.
        Column(Modifier.fillMaxWidth().heightIn(max = (windowHeight - topInset - 24.dp).coerceAtLeast(1.dp))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
            Box(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    // Equal side slots keep the handle centered even when the label wraps.
                    if (leadingAction != null) {
                        Box(Modifier.weight(1f).padding(start = 16.dp)) { leadingAction() }
                    }
                    val handle = if (leadingAction == null) Modifier.weight(1f) else Modifier.width(56.dp)
                    Box(handle.height(48.dp)
                        .draggable(rememberDraggableState { delta -> dragOffset = (dragOffset + delta).coerceAtLeast(0f) },
                            Orientation.Vertical, enabled = !closing,
                            onDragStopped = { velocity ->
                                if (dragOffset >= distance || (dragOffset > 0f && velocity >= fling)) close()
                                else animate(dragOffset, 0f) { value, _ -> dragOffset = value }
                            })
                        .clickable(role = Role.Button, onClick = ::close)
                        .semantics { contentDescription = uiText("Close settings sheet", "Stäng inställningspanelen") })
                    if (leadingAction != null || handleAction != null) {
                        val trailing = if (leadingAction == null) Modifier else Modifier.weight(1f)
                        Box(trailing.padding(start = 4.dp, end = 8.dp), contentAlignment = Alignment.CenterEnd) {
                            handleAction?.invoke()
                        }
                    }
                }
                Box(Modifier.align(Alignment.Center).width(32.dp).height(4.dp).background(Quiet, RoundedCornerShape(2.dp)))
            }
            content()
        }
    }
}
