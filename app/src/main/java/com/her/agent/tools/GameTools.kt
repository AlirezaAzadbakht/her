package com.her.agent.tools

import com.her.agent.prompt.Identity
import com.her.core.ToolValidationException
import com.her.core.jsonObjectOf
import com.her.core.newId
import com.her.core.normalizeForSearch
import com.her.core.optStringOrNull
import com.her.domain.AgentStateEntry
import org.json.JSONArray

internal const val HANGMAN_MISSES = 6
private val HANGMAN_NOTE = Regex("""^Hangman\. Secret: (\S+)\. Guessed: ?(.*?)\.""")

/** One hangman position check, done by the app because models misread letters in a word. */
internal data class HangmanState(val secret: String, val guessed: List<String>) {
    private fun fold(s: String) = normalizeForSearch(s)
    private val secretLetters get() = secret.map { fold(it.toString()) }.toSet()
    val board get() = secret.toList().joinToString(" ") { c -> if (fold(c.toString()) in guessed) c.toString() else "_" }
    val misses get() = guessed.filter { it.length == 1 && it !in secretLetters }
    val solved get() = secretLetters.all { it in guessed } || fold(secret) in guessed
    val lost get() = !solved && misses.size >= HANGMAN_MISSES
    fun guess(raw: String) = copy(guessed = (guessed + fold(raw.trim())).distinct())
    fun note() = "Hangman. Secret: $secret. Guessed: ${guessed.joinToString(" ")}. Board: $board. Misses: ${misses.joinToString(" ")} (${misses.size} of $HANGMAN_MISSES)."

    companion object {
        fun parse(note: String) = HANGMAN_NOTE.find(note)?.let { m ->
            HangmanState(m.groupValues[1], m.groupValues[2].split(' ').filter { it.isNotBlank() })
        }
    }
}

internal fun ToolRegistry.registerGameTools() {
    register(
        "hangman",
        "Hangman: the app keeps the word and checks guesses. Start with word, then pass each guess; say the board it returns.",
        objSchema(
            "word" to str("Start: the secret word"),
            "guess" to str("A letter or the whole word"),
        ),
    ) { args ->
        val notes = repo.agentState().filter { it.kind == Identity.GAME_KIND }
        val word = args.optStringOrNull("word")?.trim()
        val state = when {
            word != null -> {
                if (word.length !in 3..20 || word.any { !it.isLetter() }) throw ToolValidationException("word must be one word of 3 to 20 letters")
                HangmanState(word.uppercase(), emptyList())
            }
            else -> {
                val guess = args.optStringOrNull("guess")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: throw ToolValidationException("Pass word to start, or guess")
                val current = notes.firstNotNullOfOrNull { HangmanState.parse(it.content) }
                    ?: throw ToolValidationException("No hangman game is running; start one with word")
                current.guess(guess)
            }
        }
        val over = state.solved || state.lost
        val now = nowMillis()
        val existing = notes.firstOrNull()
        repo.saveAgentState(
            (existing ?: AgentStateEntry(newId(), Identity.GAME_KIND, "", 0.5, now, now, repo.deviceId, 0, null)).copy(
                content = if (over) "No game." else state.note(),
                updatedAt = now,
                version = (existing?.version ?: 0) + 1,
            ),
        )
        jsonObjectOf(
            "ok" to true,
            "board" to state.board,
            "misses" to JSONArray(state.misses),
            "missesLeft" to HANGMAN_MISSES - state.misses.size,
            "solved" to state.solved,
            "lost" to state.lost,
            "word" to if (over) state.secret else null,
        )
    }
}
