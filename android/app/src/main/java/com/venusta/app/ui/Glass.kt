package com.venusta.app.ui

import android.os.Build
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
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

/**
 * The AI bars (dock and chat composer): a soft glow in the glow colour around the bar.
 * Put it before `clip`, so the glow can spread outside the bar; pair it with [aiEdge] after `clip`.
 * Android 8 draws no blur for it, so the glow is skipped there and only the edge shows.
 */
@Composable
fun Modifier.aiGlow(cornerRadius: Dp, spread: Dp = 12.dp): Modifier {
    val accents = VenustaVisuals.accents
    val start = accents.gradientStart.copy(alpha = .42f).toArgb()
    val end = accents.gradientEnd.copy(alpha = .42f).toArgb()
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return this
    return this.drawWithCache {
        val corner = cornerRadius.toPx()
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(0f, 0f, size.width, size.height, start, end, android.graphics.Shader.TileMode.CLAMP)
            maskFilter = android.graphics.BlurMaskFilter(spread.toPx(), android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        // The bar is see-through, so cut the bar's own area out: the glow shows only around it.
        val bar = android.graphics.Path().apply {
            addRoundRect(0f, 0f, size.width, size.height, corner, corner, android.graphics.Path.Direction.CW)
        }
        onDrawBehind {
            drawIntoCanvas {
                val canvas = it.nativeCanvas
                canvas.save()
                canvas.clipOutPath(bar)
                canvas.drawPath(bar, paint)
                canvas.restore()
            }
        }
    }
}

/** The bright gradient hairline of an AI bar, so it stands out from the plain glass cards. */
@Composable
fun Modifier.aiEdge(shape: Shape): Modifier {
    val accents = VenustaVisuals.accents
    return this.border(1.5.dp, Brush.linearGradient(listOf(accents.gradientStart.copy(alpha = .9f), accents.gradientEnd.copy(alpha = .9f))), shape)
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
