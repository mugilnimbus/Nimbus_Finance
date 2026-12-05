package com.venusta.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.venusta.app.ui.theme.VenustaVisuals

/**
 * The aurora behind every screen: three soft glows on a dark or pearl base.
 * Radial gradients give the blurred look without a blur pass, so it costs almost nothing to draw.
 */
@Composable
fun AuroraBackground(modifier: Modifier = Modifier) {
    val accents = VenustaVisuals.accents
    Canvas(modifier.fillMaxSize()) {
        drawRect(accents.background)
        fun glow(color: Color, center: Offset, radius: Float, alpha: Float) = drawCircle(
            brush = Brush.radialGradient(
                listOf(color.copy(alpha = alpha), color.copy(alpha = alpha * .35f), Color.Transparent),
                center = center, radius = radius
            ),
            radius = radius, center = center
        )
        val w = size.width
        val h = size.height
        glow(accents.glowA, Offset(w * .05f, h * .02f), w * .95f, accents.glowAlpha)
        glow(accents.glowB, Offset(w * 1.05f, h * .38f), w * .85f, accents.glowAlpha * .85f)
        glow(accents.glowC, Offset(w * .1f, h * 1.02f), w * .8f, accents.glowAlpha * .6f)
    }
}

/** A frosted card: a light tint and a bright hairline edge over the aurora. */
fun Modifier.glass(shape: Shape, fill: Color, edge: Color): Modifier =
    clip(shape).background(fill, shape).border(BorderStroke(1.dp, edge), shape)

@Composable
fun Modifier.glass(shape: Shape = RoundedCornerShape(22.dp)): Modifier {
    val accents = VenustaVisuals.accents
    return glass(shape, accents.glass, accents.glassEdge)
}

/** The gradient used only for AI and for the one main action on a screen. */
@Composable
fun auroraGradient(): Brush {
    val accents = VenustaVisuals.accents
    return Brush.linearGradient(listOf(accents.gradientStart, accents.gradientEnd))
}

@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
    leading: @Composable (RowScope.() -> Unit)? = null
) {
    val accents = VenustaVisuals.accents
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(minHeight = 40.dp),
        shape = RoundedCornerShape(50),
        color = Color.Transparent,
        contentColor = accents.onGradient
    ) {
        Box(
            Modifier.background(if (enabled) auroraGradient() else Brush.linearGradient(listOf(accents.muted.copy(alpha = .4f), accents.muted.copy(alpha = .4f))))
                .padding(contentPadding),
            contentAlignment = Alignment.Center
        ) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    leading?.invoke(this)
                    androidx.compose.material3.Text(text)
                }
            }
        }
    }
}

/** A small round glass button, for icons on the aurora. */
@Composable
fun GlassIconButton(onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 40.dp, content: @Composable BoxScope.() -> Unit) {
    val accents = VenustaVisuals.accents
    Surface(
        onClick = onClick,
        modifier = modifier.size(size),
        shape = RoundedCornerShape(50),
        color = accents.glass,
        border = BorderStroke(1.dp, accents.glassEdge),
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Box(contentAlignment = Alignment.Center, content = content)
        }
    }
}
