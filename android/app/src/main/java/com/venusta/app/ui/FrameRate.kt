package com.venusta.app.ui

import android.os.Build
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Velocity

/**
 * Tells Android how fast the screen needs to refresh. Android 15 and later use it; older phones ignore it.
 *
 * | What is on screen | Request | Typical rate |
 * |---|---|---|
 * | Nothing changes | no frames are drawn | the panel idles, down to 1 Hz on LTPO screens |
 * | Micro changes: cursor, spinner, streamed text | LOW | about 30 Hz |
 * | Normal changes: screen changes, small animations | NORMAL | 60 Hz |
 * | Scrolling, flinging, dragging | HIGH | the phone's highest rate |
 *
 * These are requests, not orders: the phone's refresh-rate setting stays the upper limit.
 */
class FrameRateGovernor internal constructor(private val view: View) {
    private var microRequests = 0
    private var fastRequests = 0

    internal val scrollConnection = object : NestedScrollConnection {
        private var scrolling = false

        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (!scrolling) { scrolling = true; fastStarted() }
            return Offset.Zero
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            if (scrolling) { scrolling = false; fastEnded() }
            return Velocity.Zero
        }
    }

    fun fastStarted() { fastRequests++; apply() }
    fun fastEnded() { fastRequests = (fastRequests - 1).coerceAtLeast(0); apply() }

    internal fun microStarted() { microRequests++; apply() }
    internal fun microEnded() { microRequests = (microRequests - 1).coerceAtLeast(0); apply() }

    private fun apply() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        view.requestedFrameRate = when {
            fastRequests > 0 -> View.REQUESTED_FRAME_RATE_CATEGORY_HIGH
            microRequests > 0 -> View.REQUESTED_FRAME_RATE_CATEGORY_LOW
            else -> View.REQUESTED_FRAME_RATE_CATEGORY_NORMAL
        }
    }

    internal fun start() = apply()
}

val LocalFrameRate = staticCompositionLocalOf<FrameRateGovernor?> { null }

/** Wraps the whole app: every scroll inside asks for the highest rate until its fling ends. */
@Composable
fun FrameRateRoot(content: @Composable () -> Unit) {
    val view = LocalView.current
    val governor = remember(view) { FrameRateGovernor(view).also { it.start() } }
    CompositionLocalProvider(LocalFrameRate provides governor) {
        Box(Modifier.nestedScroll(governor.scrollConnection)) { content() }
    }
}

/** While this is shown, only small things move, so about 30 Hz is enough. Scrolling still gets the full rate. */
@Composable
fun MicroMotionScreen() {
    val governor = LocalFrameRate.current ?: return
    DisposableEffect(governor) {
        governor.microStarted()
        onDispose { governor.microEnded() }
    }
}
