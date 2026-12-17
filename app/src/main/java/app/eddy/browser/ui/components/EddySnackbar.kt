package app.eddy.browser.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.eddy.browser.browser.SnackbarMessage
import app.eddy.browser.browser.SnackbarTone
import app.eddy.browser.ui.animation.spatialSpring

/**
 * The app's one message style: a rounded card that floats over the page with a tinted badge,
 * the message, and an optional action. It replaces the stock Material snackbar, whose square-ish
 * look and generic surface treatment sat apart from the rest of Eddy's shapes.
 */
@Composable
fun EddySnackbar(data: SnackbarData, message: SnackbarMessage) {
    val tone = message.tone
    val colors = MaterialTheme.colorScheme
    val badge: Color = when (tone) {
        SnackbarTone.SUCCESS -> colors.primaryContainer
        SnackbarTone.ERROR -> colors.errorContainer
        SnackbarTone.NEUTRAL -> colors.secondaryContainer
    }
    val onBadge: Color = when (tone) {
        SnackbarTone.SUCCESS -> colors.onPrimaryContainer
        SnackbarTone.ERROR -> colors.onErrorContainer
        SnackbarTone.NEUTRAL -> colors.onSecondaryContainer
    }
    val icon = when (tone) {
        SnackbarTone.SUCCESS -> Icons.Rounded.CheckCircle
        SnackbarTone.ERROR -> Icons.Rounded.ErrorOutline
        SnackbarTone.NEUTRAL -> Icons.Rounded.Info
    }
    Row(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .clip(MaterialTheme.shapes.large)
            .background(colors.surfaceContainerHigh)
            .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(32.dp).clip(CircleShape).background(badge),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(19.dp), tint = onBadge)
        }
        Text(
            data.visuals.message,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        val action = data.visuals.actionLabel
        if (!action.isNullOrEmpty()) {
            Spacer(Modifier.width(4.dp))
            SnackbarAction(action) {
                data.performAction()
                data.dismiss()
            }
        }
    }
}

/** A quiet pill rather than a loud button: the card itself already carries the emphasis. */
@Composable
private fun SnackbarAction(label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f, spatialSpring(bouncy = false), label = "snackActionScale")
    Box(
        Modifier
            .scale(scale)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
        )
    }
}