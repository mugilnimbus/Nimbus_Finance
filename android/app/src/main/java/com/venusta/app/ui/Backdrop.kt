package com.venusta.app.ui

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp

/**
 * Frosted glass without a library. The screen content is recorded once into a graphics layer;
 * a glass element draws that layer again, blurred, behind itself. Blur needs Android 12 or later;
 * older phones get a plain tinted fill.
 *
 * The glass holds a reference to the content layer, not a copy, so it follows scrolling without
 * redrawing itself. Never write Compose state while drawing here: that redraws the screen in a loop.
 */
class BackdropState internal constructor(internal val layer: GraphicsLayer) {
    internal var origin by mutableStateOf(Offset.Zero)
}

@Composable
fun rememberBackdropState(): BackdropState {
    val layer = rememberGraphicsLayer()
    return remember(layer) { BackdropState(layer) }
}

/** Marks the content that glass elements blur. */
fun Modifier.backdropSource(state: BackdropState): Modifier =
    onGloballyPositioned { state.origin = it.positionInRoot() }
        .drawWithContent {
            state.layer.record { this@drawWithContent.drawContent() }
            drawLayer(state.layer)
        }

/** Draws the blurred content behind this element, then the tint. Clip the element first. */
@Composable
fun Modifier.backdropBlur(state: BackdropState, radius: Dp, tint: Color, fallback: Color): Modifier {
    val blurLayer = rememberGraphicsLayer()
    var origin by remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { origin = it.positionInRoot() }.drawBehind {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val px = radius.toPx()
            blurLayer.renderEffect = BlurEffect(px, px, TileMode.Clamp)
            blurLayer.record {
                translate(state.origin.x - origin.x, state.origin.y - origin.y) { drawLayer(state.layer) }
            }
            drawLayer(blurLayer)
            drawRect(tint)
        } else {
            drawRect(fallback)
        }
    }
}
