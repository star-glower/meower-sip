package io.github.starglower.meowersip.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import io.github.starglower.meowersip.MeowerApp
import io.github.starglower.meowersip.core.DialString
import io.github.starglower.meowersip.phone.ActiveCall

/**
 * Typing a number works everywhere, without clicking into anything first: digits land on the keypad,
 * Enter calls or answers, Escape goes back. Text fields get their keys before this does.
 */
class Keyboard(private val app: MeowerApp, private val escape: KeyAction, private val enter: KeyAction) {
    fun handle(event: KeyEvent): Boolean {
        // Digits come as typed characters, so that "*" and "#" work on every keyboard layout.
        val typed = event.utf16CodePoint.takeIf { it in 32..126 }?.toChar()
        val isDown = event.type == KeyEventType.KeyDown
        val hasCommand = event.isCtrlPressed || event.isMetaPressed
        if (isDown && event.key == Key.Escape) return escape.press()
        val isEnter = isDown && (event.key == Key.Enter || event.key == Key.NumPadEnter)
        if (!app.store.now.isSetUp) return isEnter && enter.press()

        val call = app.phone.call.value?.takeUnless { it.isOver }
        if (call != null) return duringCall(call, event, typed, isEnter, isDown, hasCommand)
        if (app.phone.call.value != null) return false
        if (app.navigator.pages.isNotEmpty()) return isEnter && enter.press()

        val nav = app.navigator
        when {
            isDown && hasCommand && event.key == Key.V -> type(DialString.clean(TextClipboard.paste().orEmpty()))
            hasCommand -> return false
            isEnter && nav.number.isNotEmpty() -> {
                app.phone.place(nav.number)
                nav.number = ""
            }
            isDown && event.key == Key.Backspace && nav.number.isNotEmpty() -> nav.number = nav.number.dropLast(1)
            isDown && typed != null && typed in "0123456789*#+" -> type(typed.toString())
            else -> return false
        }
        return true
    }

    private fun type(text: String) {
        if (text.isEmpty()) return
        // Where the window is too narrow for a keypad beside the calls, its own page opens.
        if (app.navigator.tab != AppTab.CALLS || !hasPadBesideCalls) app.navigator.tab = if (hasPadBesideCalls) AppTab.CALLS else AppTab.KEYPAD
        app.navigator.number += text
    }

    private fun duringCall(call: ActiveCall, event: KeyEvent, typed: Char?, isEnter: Boolean, isDown: Boolean, hasCommand: Boolean): Boolean {
        if (!isDown || hasCommand) return false
        when {
            call.phase == ActiveCall.Phase.Incoming && isEnter -> app.phone.answer()
            call.connectedSince != null && typed != null && typed in "0123456789*#" -> app.phone.send(typed)
            call.connectedSince != null && event.key == Key.M -> app.phone.toggleMute()
            else -> return false
        }
        return true
    }

    /** Kept up to date by the window. */
    var hasPadBesideCalls = true
}
