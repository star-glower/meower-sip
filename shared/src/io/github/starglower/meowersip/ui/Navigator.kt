package io.github.starglower.meowersip.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.starglower.meowersip.core.DialString
import io.github.starglower.meowersip.core.SetupLink
import io.github.starglower.meowersip.core.SipAccount
import io.github.starglower.meowersip.data.Store
import io.github.starglower.meowersip.ui.screens.AccountForm

enum class AppTab { CALLS, PEOPLE, KEYPAD, VOICEMAIL, SETTINGS }

/** A screen that lies over the tabs until the person goes back. */
sealed interface Page {
    data class Account(val form: AccountForm) : Page
    data class Check(val account: SipAccount, val password: String, val link: SetupLink?) : Page {
        override fun toString() = "Check"
    }
    data class Directory(val isSetup: Boolean) : Page
    data object Voicemail : Page
    data object Scan : Page
    data object About : Page
    data class Licence(val name: String, val file: String) : Page
    data object Diagnostics : Page
}

/** Which screen is open. Lives as long as the process, so turning the device changes nothing. */
class Navigator(private val store: Store) {
    var tab by mutableStateOf(AppTab.CALLS)
    val pages = mutableStateListOf<Page>()

    /** What stands on the keypad. */
    var number by mutableStateOf("")

    fun open(page: Page) {
        if (pages.lastOrNull() != page) pages += page
    }

    fun back() {
        pages.removeLastOrNull()
    }

    fun home() = pages.clear()

    fun openAccount(link: SetupLink? = null) {
        pages.removeAll { it is Page.Scan || it is Page.Account || it is Page.Check }
        open(Page.Account(AccountForm(store, link)))
    }

    /** A number from another app is only filled in. */
    fun dial(number: String) {
        home()
        this.number = DialString.clean(number)
        tab = AppTab.KEYPAD
    }
}

val LocalNavigator = staticCompositionLocalOf<Navigator> { error("no navigator") }

/** Runs an action that needs the microphone, asking for it first if necessary. */
val LocalWithMicrophone = staticCompositionLocalOf<((() -> Unit) -> Unit)> { error("no activity") }
