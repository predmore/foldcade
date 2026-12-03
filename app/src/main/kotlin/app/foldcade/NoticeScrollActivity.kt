package app.foldcade

import android.view.MotionEvent
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import app.foldcade.language.PanelKeyActivity
import app.foldcade.language.Theme
import app.foldcade.language.leftStickVertical
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

abstract class NoticeScrollActivity : PanelKeyActivity() {
    private var controllerScroll: NoticeControllerScroll? = null

    @Composable
    protected fun controllerScroll(scroll: ScrollState, theme: Theme, scale: Float): (Int, Int) -> Unit {
        val scope = rememberCoroutineScope()
        val controls = remember(scroll, scope) { NoticeControllerScroll(scroll, scope) }
        SideEffect { controllerScroll = controls }
        return { direction, repeatCount -> controls.step(direction, repeatCount, theme, scale) }
    }

    // Consume the analog event before Android can synthesize D-pad keys from it.
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        dispatchNoticeStick(event) || super.dispatchGenericMotionEvent(event)

    internal fun dispatchNoticeStick(event: MotionEvent): Boolean {
        val axis = event.leftStickVertical() ?: return false
        val rate = noticeStickRate(axis)
        return controllerScroll?.stick(rate) ?: (rate != 0f)
    }

    internal fun stopNoticeStick() {
        controllerScroll?.stopStick()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) stopNoticeStick()
    }

    override fun onStop() {
        controllerScroll?.stop()
        super.onStop()
    }
}

private class NoticeControllerScroll(
    private val scroll: ScrollState,
    private val scope: CoroutineScope,
) {
    private var stickRate = 0f
    private var stickJob: Job? = null
    private var stepJob: Job? = null
    private var stepDirection = 0
    private var stepTarget = 0

    fun step(direction: Int, repeatCount: Int, theme: Theme, scale: Float) {
        if (stickRate != 0f || scroll.viewportSize == 0) return
        // Let each held step finish before accepting another OS repeat. A fresh tap
        // or a change in direction responds immediately.
        val continuing = stepDirection == direction && stepJob?.isActive == true
        if (repeatCount > 0 && continuing) return
        val start = if (continuing) stepTarget else scroll.value
        val target = (start + direction * noticeScrollStep(scroll.viewportSize)).coerceIn(0, scroll.maxValue)
        stepJob?.cancel()
        stepDirection = direction
        stepTarget = target
        if (target == scroll.value) return
        val animation = if (repeatCount > 0) theme.motion.readingRepeat(scale) else theme.motion.arrive(120, scale)
        stepJob = scope.launch { scroll.animateScrollTo(target, animation) }
    }

    fun stick(rate: Float): Boolean {
        val wasMoving = stickRate != 0f
        stickRate = rate
        if (rate == 0f) {
            stopStick()
            return wasMoving
        }
        if (stickJob?.isActive != true) {
            stepJob?.cancel()
            stickJob = scope.launch {
                var previousFrame = withFrameNanos { it }
                while (true) {
                    val frame = withFrameNanos { it }
                    val seconds = (frame - previousFrame).coerceAtMost(50_000_000) / 1_000_000_000f
                    previousFrame = frame
                    if (!scroll.isScrollInProgress) {
                        scroll.scrollBy(stickRate * scroll.viewportSize * seconds)
                    }
                }
            }
        }
        return true
    }

    fun stopStick() {
        stickRate = 0f
        stickJob?.cancel()
        stickJob = null
    }

    fun stop() {
        stopStick()
        stepJob?.cancel()
    }
}

internal fun noticeScrollStep(viewport: Int): Int = (viewport * 0.4f).roundToInt()

/** Signed viewports per second, with a continuous response above the dead zone. */
internal fun noticeStickRate(axis: Float): Float {
    val deadZone = 0.15f
    val deflection = (abs(axis).coerceAtMost(1f) - deadZone).coerceAtLeast(0f)
    return axis.sign * (deflection / (1f - deadZone)) * 1.8f
}
