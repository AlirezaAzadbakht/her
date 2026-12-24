package com.her

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import android.graphics.Canvas
import org.robolectric.shadows.ShadowDialog
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import com.her.data.db.CompanionRecord
import com.her.ui.her.TogetherButton
import com.her.ui.her.TogetherPanel
import com.her.ui.theme.HerTheme
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TogetherUiTest {
    @get:Rule val ui = createEmptyComposeRule()
    private var draft = ""
    private var note = ""
    private var cleared = false
    private lateinit var activity: ActivityController<ComponentActivity>
    private lateinit var screen: @Composable () -> Unit
    private fun open(fa: Boolean, count: Int = 1) {
        val title = if (fa) "کلید مرجانی" else "The coral key"
        val text = if (fa) "مینا صدای فردا را از کلید شنید." else "Mina heard tomorrow through the key."
        val row = CompanionRecord("a","a","SHARED_ACTIVITY",
            """{"title":"$title","mode":"STORY","status":"ACTIVE","bookmark":"$text"}""", 1,1,"device",1)
        val rows = (1 until count).map {
            row.copy(id = "paused$it", content = """{"title":"Book $it","mode":"BOOK","status":"PAUSED"}""")
        } + row
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        screen = {
            HerTheme {
                var open by rememberSaveable { mutableStateOf(false) }
                var until by remember { mutableLongStateOf(0L) }
                TogetherButton(until) { open = true }
                if (open) TogetherPanel(rows, until, { open = false }, { draft = it }, { until = it },
                    { "**The lantern** went out." }, { _, edit, text ->
                        note = text
                        cleared = edit == com.her.companion.ActivityEdit.CLEAR
                        true
                    })
            }
        }
        activity.get().setContent(content = screen)
        val label = activity.get().getString(R.string.together)
        ui.onNode(hasContentDescription(label) or hasText(label)).performClick()
        ui.onNodeWithText(title).assertIsDisplayed()
        if (count > 1) return
        val out = File("build/reports/together/" + (if (fa) "fa" else "en") + ".png")
        out.parentFile!!.mkdirs()
        val bitmap = ui.runOnIdle {
            val view = ShadowDialog.getLatestDialog().window!!.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test @Config(qualifiers = "en-w360dp-h760dp-mdpi")
    fun english() {
        open(false)
        ui.onNodeWithText("Continue").performClick()
        ui.runOnIdle { Assert.assertTrue(draft.contains("The coral key")) }
    }

    @Test @Config(qualifiers = "fa-ldrtl-w320dp-h640dp-night-mdpi")
    fun persian() {
        open(true)
        val presets = listOf(10, 30, 60).map {
            val label = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>().getString(R.string.together_minutes, it)
            ui.onNodeWithText(label).assertIsDisplayed()
        }
        Assert.assertEquals(1, presets.map { it.fetchSemanticsNode().boundsInRoot.top }.distinct().size)
        presets.last().performClick()
        ui.onNodeWithText("پایان همراهی در سکوت", substring = true).assertIsDisplayed().performClick()
        ui.onNodeWithText("ادامه").performClick()
        ui.runOnIdle { Assert.assertTrue(draft.contains("کلید مرجانی")) }
    }

    @Test @Config(qualifiers = "en-w360dp-h760dp-mdpi")
    fun fullShelfKeepsTheCurrentStoryFirst() {
        open(false, 12)
        ui.onNodeWithText("Book 11").assertDoesNotExist()
        ui.onNodeWithText("All 12").performClick()
        ui.onNodeWithText("Book 11").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Show less").performScrollTo().performClick()
        ui.onNodeWithText("The coral key").performClick()
        ui.onNodeWithText("The lantern went out.").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "en-w360dp-h760dp-mdpi")
    fun bookDraftPreservesTitleAndPage() {
        open(false)
        ui.onNodeWithText("Read a book").performClick()
        ui.onNodeWithText("Prepare message").assertIsNotEnabled()
        val fields = ui.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("The Secret Garden")
        fields[1].performTextInput("page 17")
        ui.onNodeWithText("Prepare message").performClick()
        ui.runOnIdle {
            Assert.assertTrue(draft.contains("The Secret Garden"))
            Assert.assertTrue(draft.contains("page 17"))
        }
    }

    private fun rotate() {
        activity.recreate()
        activity.get().setContent(content = screen)
    }

    @Test @Config(qualifiers = "en-w360dp-h760dp-mdpi")
    fun typedWordsSurviveARotation() {
        open(false)
        ui.onNodeWithText("Show more").performClick()
        ui.onNodeWithText("My note").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("k".repeat(500))
        rotate()
        ui.onNodeWithText("k".repeat(400)).assertExists()
        ui.onNodeWithText("Cancel").performScrollTo().performClick()
        ui.onNodeWithText("Read a book").performScrollTo().performClick()
        ui.onAllNodes(hasSetTextAction())[0].performTextInput("The Secret Garden")
        rotate()
        ui.onNodeWithText("The Secret Garden").assertExists()
    }

    @Test @Config(qualifiers = "en-w360dp-h760dp-mdpi")
    fun saveANoteAndCancelClearing() {
        open(false)
        ui.onNodeWithText("Show more").performClick()
        ui.onNodeWithText("My note").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("The key cannot lie")
        ui.onNodeWithText("Save").performScrollTo().performClick()
        ui.runOnIdle { Assert.assertEquals("The key cannot lie", note) }
        ui.onNodeWithText("Clear bookmark").performScrollTo().performClick()
        ui.onNodeWithText("Cancel").performScrollTo().performClick()
        ui.runOnIdle { Assert.assertFalse(cleared) }
    }
}
