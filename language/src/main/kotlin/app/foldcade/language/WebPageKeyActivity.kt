package app.foldcade.language

import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.KeyEvent

/** Turns Foldcade's meanings into the navigation keys an embedded web page expects. */
abstract class WebPageKeyActivity : PanelKeyActivity() {
    protected abstract fun sendWebKey(event: KeyEvent)
    protected abstract fun goBackInPage()
    protected abstract fun openBrowser()
    protected open fun webInputCovered(): Boolean = false

    final override fun pickerIsFocused() = true

    final override fun onMeaning(meaning: Meaning) = onMeaningRepeated(meaning, 0)

    override fun onMeaningRepeated(meaning: Meaning, repeatCount: Int) {
        when (meaning) {
            Meaning.Back -> goBackInPage()
            Meaning.Options -> openBrowser()
            else -> webKey(meaning)?.let { key ->
                // The companion sends meanings without the original key event.
                val time = SystemClock.uptimeMillis()
                sendWebKey(KeyEvent(time, time, KeyEvent.ACTION_DOWN, key, repeatCount))
                sendWebKey(KeyEvent(time, time, KeyEvent.ACTION_UP, key, 0))
            }
        }
    }

    // Chromium can consume gamepad events as input to the site. Foldcade owns the face buttons.
    @SuppressLint("RestrictedApi")
    final override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val meaning = meaningOf(code, faces = faceMap())
        if (webInputCovered() && code != KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN && meaning != null) onMeaningRepeated(meaning, event.repeatCount)
            return true
        }
        val key = meaning?.let(::webKey)
        if (key != null) {
            val webEvent = if (meaning == Meaning.Activate && consumesUnmapped(code)) {
                KeyEvent(event.downTime, event.eventTime, event.action, key, event.repeatCount)
            } else event
            sendWebKey(webEvent)
            return true
        }
        if (consumesUnmapped(code) || meaning == Meaning.Back && code != KeyEvent.KEYCODE_BACK) {
            return when (event.action) {
                KeyEvent.ACTION_DOWN -> onKeyDown(code, event)
                KeyEvent.ACTION_UP -> onKeyUp(code, event) || meaning == Meaning.Back
                else -> true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun webKey(meaning: Meaning): Int? = when (meaning) {
        Meaning.MoveUp -> KeyEvent.KEYCODE_DPAD_UP
        Meaning.MoveDown -> KeyEvent.KEYCODE_DPAD_DOWN
        Meaning.MoveLeft -> KeyEvent.KEYCODE_DPAD_LEFT
        Meaning.MoveRight -> KeyEvent.KEYCODE_DPAD_RIGHT
        Meaning.Activate -> KeyEvent.KEYCODE_DPAD_CENTER
        else -> null
    }
}
