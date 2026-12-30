package io.github.starglower.meowersip.system

import io.github.starglower.meowersip.ui.Appearance
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What belongs to this computer rather than to the account. */
class Preferences(folder: File) {
    @Serializable
    data class State(
        /** null follows the system. */
        val language: String? = null,
        val appearance: Appearance = Appearance.SYSTEM,
        /** As the engine calls them; "" is whatever the system uses. */
        val microphone: String = "",
        val speaker: String = "",
        val width: Int = 1060,
        val height: Int = 740,
    )

    private val file = File(folder, "computer.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(runCatching { json.decodeFromString<State>(file.readText()) }.getOrDefault(State()))
    val state: StateFlow<State> = _state.asStateFlow()
    val now get() = _state.value

    fun change(edit: (State) -> State) {
        val before = now
        _state.update(edit)
        if (now != before) runCatching { file.writeText(json.encodeToString(now)) }
    }
}
