package app.foldcade

import android.view.MotionEvent
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import app.foldcade.language.Meaning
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

    internal fun releaseNoticeDirection(meaning: Meaning, canceled: Boolean) {
        when (meaning) {
            Meaning.MoveUp -> controllerScroll?.release(-1, canceled)
            Meaning.MoveDown -> controllerScroll?.release(1, canceled)
            else -> Unit
        }
    }

    override fun onMeaningReleased(meaning: Meaning, canceled: Boolean) {
        releaseNoticeDirection(meaning, canceled)
    }

    internal fun stopNoticeInput() {
        controllerScroll?.stop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) stopNoticeInput()
    }

    override fun onStop() {
        stopNoticeInput()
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

    private var heldDirection = 0
    private var repeatJob: Job? = null

    fun step(direction: Int, repeatCount: Int, theme: Theme, scale: Float) {
        if (stickRate != 0f || scroll.viewportSize <= 1) return
        if (repeatCount > 0) {
            repeat(direction)
            return
        }
        stopRepeating()
        val continuing = stepDirection == direction && stepJob?.isActive == true
        val start = if (continuing) stepTarget else scroll.value
        val target = (start + direction * noticeScrollStep(scroll.viewportSize)).coerceIn(0, scroll.maxValue)
        stepJob?.cancel()
        stepDirection = direction
        stepTarget = target
        if (target == scroll.value) return
        stepJob = scope.launch { scroll.animateScrollTo(target, theme.motion.readingStep(scale)) }
    }

    private fun repeat(direction: Int) {
        if (heldDirection == direction && repeatJob?.isActive == true) return
        if (scroll.isScrollInProgress && stepJob?.isActive != true) return
        stopRepeating()
        heldDirection = direction
        repeatJob = scope.launch {
            // Finish the initial tap even on a controller with a short repeat delay.
            stepJob?.join()
            val pixelsPerSecond = noticeScrollStep(scroll.viewportSize) / 0.24f
            var speed = 0f
            scrollFrames { seconds ->
                val nextSpeed = if (heldDirection == direction) {
                    (speed + seconds / 0.08f).coerceAtMost(1f)
                } else {
                    (speed - seconds / 0.10f).coerceAtLeast(0f)
                }
                if (!scroll.isScrollInProgress) {
                    val frameSpeed = (speed + nextSpeed) / 2f
                    scroll.scrollBy(direction * pixelsPerSecond * frameSpeed * seconds)
                }
                speed = nextSpeed
                speed > 0f || heldDirection == direction
            }
        }
    }

    fun release(direction: Int, canceled: Boolean) {
        if (heldDirection != direction) return
        if (canceled) stopRepeating() else heldDirection = 0
    }

    private fun stopRepeating() {
        heldDirection = 0
        repeatJob?.cancel()
        repeatJob = null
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
            stopRepeating()
            stickJob = scope.launch {
                scrollFrames { seconds ->
                    if (!scroll.isScrollInProgress) {
                        scroll.scrollBy(stickRate * scroll.viewportSize * seconds)
                    }
                    true
                }
            }
        }
        return true
    }

    private fun stopStick() {
        stickRate = 0f
        stickJob?.cancel()
        stickJob = null
    }

    fun stop() {
        stopStick()
        stopRepeating()
        stepJob?.cancel()
    }
}

private suspend fun scrollFrames(onFrame: suspend (seconds: Float) -> Boolean) {
    var previousFrame = withFrameNanos { it }
    do {
        val frame = withFrameNanos { it }
        val seconds = (frame - previousFrame).coerceAtMost(50_000_000) / 1_000_000_000f
        previousFrame = frame
    } while (onFrame(seconds))
}

internal fun noticeScrollStep(viewport: Int): Int = (viewport * 0.4f).roundToInt()

/** Signed viewports per second, with a continuous response above the dead zone. */
internal fun noticeStickRate(axis: Float): Float {
    val deadZone = 0.15f
    val deflection = (abs(axis).coerceAtMost(1f) - deadZone).coerceAtLeast(0f)
    return axis.sign * (deflection / (1f - deadZone)) * 1.8f
}
