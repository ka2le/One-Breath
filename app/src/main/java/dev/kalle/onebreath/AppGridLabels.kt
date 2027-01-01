package dev.kalle.onebreath

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** Only compare labels that would actually end with the same visible text and ellipsis. */
internal fun distinguishAppLabel(label: String, labels: List<String>, clippedPrefix: (String) -> String?): String {
    val prefix = clippedPrefix(label) ?: return label
    val shared = labels.asSequence()
        .filter { it != label && it.startsWith(prefix) && clippedPrefix(it) == prefix }
        .map { label.commonPrefixWith(it) }
        // Keep the base name, but still distinguish it from any shorter sibling.
        .filter { it.length < label.length }
        .maxByOrNull { it.length } ?: return label

    val tail = label.drop(shared.length).trimStart()
    if (tail.isEmpty()) return label
    val wordStart = if (label[shared.length].isWhitespace()) shared.length
        else shared.indexOfLast { it.isWhitespace() } + 1
    val word = label.drop(wordStart).trimStart().takeWhile { !it.isWhitespace() }
    // Prefer a whole word. For unspaced names or nearly identical long words keep the difference.
    val distinct = if (wordStart > 0 && clippedPrefix(word) == null) word else tail
    return if (clippedPrefix("…$distinct") == null) "…$distinct" else distinct
}

@Composable
internal fun AppGridLabel(label: String, labels: List<String>, dense: Boolean, compact: Boolean, color: Color) {
    val style = LocalTextStyle.current.copy(fontSize = if (dense) 11.sp else 12.sp,
        lineHeight = when { dense -> 13.sp; compact -> 14.sp; else -> TextUnit.Unspecified },
        textAlign = TextAlign.Center)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val display = remember(label, labels, style, width, measurer) {
            distinguishAppLabel(label, labels) { name ->
                val result = measurer.measure(name, style, overflow = TextOverflow.Ellipsis,
                    maxLines = 1, constraints = Constraints(maxWidth = width))
                if (result.isLineEllipsized(0)) name.take(result.getLineEnd(0, visibleEnd = true)) else null
            }
        }
        // The tile already exposes the complete name and action, including on filtered results.
        Text(display, Modifier.fillMaxWidth().then(if (display == label) Modifier else Modifier.clearAndSetSemantics {}),
            style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
