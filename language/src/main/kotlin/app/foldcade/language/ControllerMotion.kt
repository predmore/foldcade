package app.foldcade.language

import android.view.InputDevice
import android.view.MotionEvent

/** Left stick motion. Hat axes and pointer motion keep their normal Android dispatch. */
fun MotionEvent.leftStickVertical(): Float? =
    if (isFromSource(InputDevice.SOURCE_JOYSTICK) && actionMasked == MotionEvent.ACTION_MOVE) {
        getAxisValue(MotionEvent.AXIS_Y)
    } else {
        null
    }
