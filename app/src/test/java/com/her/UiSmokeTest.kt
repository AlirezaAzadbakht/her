package com.her

import androidx.annotation.StringRes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Opens the real app: first run, then every tab, right to left in Persian and left to right in English. It checks only
 * that each screen draws, so a crash or a missing string shows up here and not on someone's phone.
 *
 * One test, not one per language: AndroidX keeps the first Application of the process for every later view model, so a
 * second test would be looking at the first one's data.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = HerApplication::class, qualifiers = "fa-ldrtl")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // the simplified graphics can't build her fallback fonts
class UiSmokeTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<HerApplication>()

    @Test
    fun everyScreenOpensInBothDirections() {
        // Her orb never stops moving, so the test moves the clock itself instead of waiting for the screen to settle.
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            see(R.string.onboarding_ask_your_name)
            runBlocking(Dispatchers.IO) { app.graph.repo.saveProfile(app.graph.repo.getProfile().copy(userName = "Sara", assistantName = "Her")) }
            see(R.string.setup_intro)
            app.graph.settings.update { it.copy(setupSkipped = true) }
            openEveryTab()
            RuntimeEnvironment.setQualifiers("en-ldltr")
            activity.recreate()
            openEveryTab()
        }
    }

    private fun openEveryTab() {
        see(R.string.composer_hint)
        // With nothing to send, a screen reader finds Together there and not the hidden send button.
        see(R.string.together)
        compose.onNode(hasContentDescription(app.getString(R.string.send))).assertDoesNotExist()
        open(R.string.tab_lists, shows = R.string.search)
        open(R.string.tab_memory, shows = R.string.how_she_feels)
        open(R.string.settings, shows = R.string.her_mind)
        open(R.string.tab_her, shows = R.string.composer_hint)
    }

    private fun open(@StringRes tab: Int, @StringRes shows: Int) {
        compose.onNode(hasText(app.getString(tab)) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        see(shows)
    }

    private fun see(@StringRes text: Int) {
        val expected = app.getString(text)
        try {
            compose.waitUntil("“$expected” is on screen", 20_000) {
                compose.mainClock.advanceTimeBy(200)
                compose.onAllNodes(hasText(expected) or hasContentDescription(expected)).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: ComposeTimeoutException) {
            // What was there instead says more than a timeout does.
            val shown = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes()
                .flatMap { it.config[SemanticsProperties.Text] }.joinToString(" | ") { it.text }
            throw AssertionError("“$expected” never appeared. On screen: $shown", e)
        }
    }
}
