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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import app.eddy.browser.ui.animation.effectSpring
import app.eddy.browser.ui.animation.spatialSpring
import app.eddy.browser.util.str

/**
 * The bottom bar: back, forward, home, tabs and menu, five equal slots, icons only.
 *
 * The glyphs are drawn as thin vector strokes on a [Canvas] rather than pulled from an icon
 * library, so the bar keeps a plain hairline look instead of Material's filled shapes. Rather
 * than a flat white slab, the bar sits on the theme surface with a soft press pill behind the
 * active slot and colour that tracks the theme, so it reads as part of the app instead of a
 * sticker bolted underneath it.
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
    val bar = MaterialTheme.colorScheme.surfaceContainer
    val rule = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(bar)
            .then(if (insets) Modifier.navigationBarsPadding() else Modifier),
    ) {
        // Rounded cap over the page, plus a faint hairline so the two never melt together.
        Canvas(Modifier.fillMaxWidth().height(1.dp)) {
            drawLine(rule, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = size.height.coerceAtLeast(1f))
        }
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarButton(str(R.string.back), Modifier.weight(1f), enabled = canGoBack, onClick = onBack) { c, a -> drawBack(c, a) }
            BarButton(str(R.string.forward), Modifier.weight(1f), enabled = canForward, onClick = onForward) { c, a -> drawForward(c, a) }
            BarButton(str(R.string.start_page), Modifier.weight(1f), onClick = onHome) { c, a -> drawHome(c, a) }
            BarButton(
                str(R.string.tabs_2),
                Modifier.weight(1f),
                onClick = onTabs,
                label = tabCount.coerceAtLeast(1).toString(),
            ) { c, a -> drawTabs(c, a) }
            BarButton(str(R.string.menu), Modifier.weight(1f), onClick = onMenu) { c, a -> drawMenu(c, a) }
        }
    }
}

/**
 * One of the five slots. A soft pill fades in under the finger while pressing; the glyph shrinks
 * and dims with it, so a tap is felt even when the page behind it does not react immediately.
 */
@Composable
private fun BarButton(
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: String? = null,
    onClick: () -> Unit,
    draw: DrawScope.(Color, Float) -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.86f else 1f, spatialSpring(), label = "bar-press")
    val alpha by animateFloatAsState(if (!enabled) 0.35f else if (pressed) 0.5f else 1f, effectSpring(), label = "bar-alpha")
    val pillAlpha by animateFloatAsState(if (pressed) 1f else 0f, effectSpring(), label = "bar-pill")
    // Disabled slots read as a dim outline; enabled ones use the theme's onSurface so they adapt to dark mode.
    val tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier
            .height(44.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = pillAlpha * 0.12f))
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
        Canvas(Modifier.size(24.dp).scale(scale)) { draw(tint, alpha) }
        // The tab count rides inside the frame, so it scales with the glyph.
        if (label != null) {
            Text(label, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = tint.copy(alpha = alpha), maxLines = 1)
        }
    }
}

// --- Glyphs: each described in a 24x24 box, scaled to whatever canvas it lands on. ---

private fun DrawScope.u(v: Float): Float = size.minDimension / 24f * v

private fun DrawScope.hairline(): Float = 2.dp.toPx()

/** Left chevron: two hairlines meeting at a point. */
private fun DrawScope.drawBack(color: Color, alpha: Float) {
    val c = color.copy(alpha = color.alpha * alpha)
    val p = Path().apply {
        moveTo(u(15f), u(4.5f))
        lineTo(u(8f), u(12f))
        lineTo(u(15f), u(19.5f))
    }
    drawPath(p, c, style = Stroke(width = hairline(), cap = StrokeCap.Round))
}

/** Right chevron: the mirror of [drawBack]. */
private fun DrawScope.drawForward(color: Color, alpha: Float) {
    val c = color.copy(alpha = color.alpha * alpha)
    val p = Path().apply {
        moveTo(u(9f), u(4.5f))
        lineTo(u(16f), u(12f))
        lineTo(u(9f), u(19.5f))
    }
    drawPath(p, c, style = Stroke(width = hairline(), cap = StrokeCap.Round))
}

/** House outline: pitched roof over an open box, with a small door. */
private fun DrawScope.drawHome(color: Color, alpha: Float) {
    val c = color.copy(alpha = color.alpha * alpha)
    val stroke = Stroke(width = hairline(), cap = StrokeCap.Round)
    val roof = Path().apply {
        moveTo(u(3.5f), u(10.5f))
        lineTo(u(12f), u(3.5f))
        lineTo(u(20.5f), u(10.5f))
    }
    drawPath(roof, c, style = stroke)
    val walls = Path().apply {
        moveTo(u(5.5f), u(10f))
        lineTo(u(5.5f), u(20.5f))
        lineTo(u(18.5f), u(20.5f))
        lineTo(u(18.5f), u(10f))
    }
    drawPath(walls, c, style = stroke)
    val door = Path().apply {
        moveTo(u(10.2f), u(20.5f))
        lineTo(u(10.2f), u(14.8f))
        lineTo(u(13.8f), u(14.8f))
        lineTo(u(13.8f), u(20.5f))
    }
    drawPath(door, c, style = stroke)
}

/** Rounded square frame; the tab count is painted as text by [BarButton]. */
private fun DrawScope.drawTabs(color: Color, alpha: Float) {
    val c = color.copy(alpha = color.alpha * alpha)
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
    drawPath(p, c, style = Stroke(width = hairline(), cap = StrokeCap.Round))
}

/** Three evenly spaced rules. */
private fun DrawScope.drawMenu(color: Color, alpha: Float) {
    val c = color.copy(alpha = color.alpha * alpha)
    val width = hairline()
    listOf(7f, 12f, 17f).forEach { y ->
        drawLine(c, Offset(u(4.5f), u(y)), Offset(u(19.5f), u(y)), strokeWidth = width, cap = StrokeCap.Round)
    }
}
