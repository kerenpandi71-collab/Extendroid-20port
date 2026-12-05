package dev.legendsayantan.extendroid

import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import java.lang.reflect.Method

/** Injects touch, mouse and key events into a specific display with shell identity. */
object InputInjector {
    private const val IFACE = "android.hardware.input.IInputManager"
    private const val MODE_ASYNC = 0

    @Volatile
    private var manager: Any? = null

    private val injectOp: Method by lazy {
        Class.forName(IFACE).getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
    }
    private val setDisplayIdOp: Method by lazy {
        InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
    }

    private fun manager(): Any = manager ?: Privileged.service("input", IFACE).also { manager = it }

    fun inject(event: InputEvent, displayId: Int): Boolean = try {
        setDisplayIdOp.invoke(event, displayId)
        injectOp.invoke(manager(), event, MODE_ASYNC) as? Boolean ?: true
    } catch (t: Throwable) {
        manager = null // Shizuku may have restarted; rebuild the binder next time.
        false
    }

    fun key(keyCode: Int, displayId: Int) {
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(
            now, now, KeyEvent.ACTION_DOWN, keyCode, 0, 0,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
            KeyEvent.FLAG_FROM_SYSTEM or KeyEvent.FLAG_VIRTUAL_HARD_KEY,
            InputDevice.SOURCE_KEYBOARD
        )
        inject(down, displayId)
        inject(KeyEvent.changeAction(down, KeyEvent.ACTION_UP), displayId)
    }
}
