package app.eddy.browser.browser

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.eddy.browser.R
import app.eddy.browser.ui.animation.spatialSpring
import app.eddy.browser.util.str

private val BarLine = Color(0xFF1A1A1A)
private val BarDisabled = Color(0xFFBDBDBD)
private val BarDivider = Color(0xFFEDEDED)

/**
 * The bottom bar: back, forward, home, tabs and menu, five equal slots, icons only.
 *
 * The glyphs are drawn as thin vector strokes on a [Canvas] rather than pulled from an icon
 * library, so the bar keeps a plain 1.8dp hairline look instead of Material's filled shapes.
 */
@Composable
fun BottomBar(
    canGoBack: Boolean,
    canForward: Boolean,
    tabCount: Int,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onHome: () -> Unit,
    onTabs: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
    insets: Boolean = true,
) {
    Column(
        modifier.fillMaxWidth().background(Color.White).then(if (insets) Modifier.navigationBarsPadding() else Modifier),
    ) {
        // Hairline rule along the top edge, the only separation from the page above.
        Canvas(Modifier.fillMaxWidth().height(1.dp)) { drawRect(BarDivider) }
        Row(
            Modifier.fillMaxWidth().height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarButton(str(R.string.back), Modifier.weight(1f), enabled = canGoBack, onClick = onBack) { drawBack(it) }
            BarButton(str(R.string.forward), Modifier.weight(1f), enabled = canForward, onClick = onForward) { drawForward(it) }
            BarButton(str(R.string.start_page), Modifier.weight(1f), onClick = onHome) { drawHome(it) }
            BarButton(
                str(R.string.tabs_2),
                Modifier.weight(1f),
                onClick = onTabs,
                label = tabCount.coerceAtLeast(1).toString(),
            ) { drawTabs(it) }
            BarButton(str(R.string.menu), Modifier.weight(1f), onClick = onMenu) { drawMenu(it) }
        }
    }
}

/**
 * One of the five slots. Pressing both shrinks the glyph and dims it, so a tap is felt even when
 * the page behind it does not react immediately.
 */
@Composable
private fun BarButton(
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: String? = null,
    onClick: () -> Unit,
    draw: DrawScope.(Color) -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, spatialSpring(), label = "bar-press")
    val tint = if (enabled) BarLine else BarDisabled
    val alpha = if (pressed) 0.45f else 1f
    Box(
        modifier
            .height(48.dp)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = source,
                indication = null,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(23.dp).scale(scale)) { draw(tint.copy(alpha = alpha)) }
        // The tab count rides inside the frame, so it scales with the glyph.
        if (label != null) {
            Text(label, fontSize = 10.sp, fontWeight = FontWeight.Medium, color = tint.copy(alpha = alpha), maxLines = 1)
        }
    }
}

// --- Glyphs: each described in a 24x24 box, scaled to whatever canvas it lands on. ---

private fun DrawScope.u(v: Float): Float = size.minDimension / 24f * v

private fun DrawScope.hairline(): Float = 1.8.dp.toPx()

/** Left chevron: two hairlines meeting at a point. */
private fun DrawScope.drawBack(color: Color) {
    val p = Path().apply {
        moveTo(u(15f), u(4.5f))
        lineTo(u(8f), u(12f))
        lineTo(u(15f), u(19.5f))
    }
    drawPath(p, color, style = Stroke(width = hairline(), cap = StrokeCap.Round))
}

/** Right chevron: the mirror of [drawBack]. */
private fun DrawScope.drawForward(color: Color) {
    val p = Path().apply {
        moveTo(u(9f), u(4.5f))
        lineTo(u(16f), u(12f))
        lineTo(u(9f), u(19.5f))
    }
    drawPath(p, color, style = Stroke(width = hairline(), cap = StrokeCap.Round))
}

/** House outline: pitched roof over an open box, with a small door. */
private fun DrawScope.drawHome(color: Color) {
    val stroke = Stroke(width = hairline(), cap = StrokeCap.Round)
    val roof = Path().apply {
        moveTo(u(3.5f), u(10.5f))
        lineTo(u(12f), u(3.5f))
        lineTo(u(20.5f), u(10.5f))
    }
    drawPath(roof, color, style = stroke)
    val walls = Path().apply {
        moveTo(u(5.5f), u(10f))
        lineTo(u(5.5f), u(20.5f))
        lineTo(u(18.5f), u(20.5f))
        lineTo(u(18.5f), u(10f))
    }
    drawPath(walls, color, style = stroke)
    val door = Path().apply {
        moveTo(u(10.2f), u(20.5f))
        lineTo(u(10.2f), u(14.8f))
        lineTo(u(13.8f), u(14.8f))
        lineTo(u(13.8f), u(20.5f))
    }
    drawPath(door, color, style = stroke)
}

/** Rounded square frame; the tab count is painted as text by [BarButton]. */
private fun DrawScope.drawTabs(color: Color) {
    val left = u(4f)
    val top = u(4f)
    val right = u(20f)
    val bottom = u(20f)
    val r = u(5f)
    val p = Path().apply {
        moveTo(left + r, top)
        lineTo(right - r, top)
        quadraticTo(right, top, right, top + r)
        lineTo(right, bottom - r)
        quadraticTo(right, bottom, right - r, bottom)
        lineTo(left + r, bottom)
        quadraticTo(left, bottom, left, bottom - r)
        lineTo(left, top + r)
        quadraticTo(left, top, left + r, top)
        close()
    }
    drawPath(p, color, style = Stroke(width = hairline(), cap = StrokeCap.Round))
}

/** Three evenly spaced rules. */
private fun DrawScope.drawMenu(color: Color) {
    val width = hairline()
    listOf(7f, 12f, 17f).forEach { y ->
        drawLine(color, Offset(u(4.5f), u(y)), Offset(u(19.5f), u(y)), strokeWidth = width, cap = StrokeCap.Round)
    }
}
