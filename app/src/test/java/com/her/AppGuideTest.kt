package com.her

import android.app.Application
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import androidx.room.Room
import com.her.agent.runner.AgentOrchestrator
import com.her.agent.tools.ToolRegistry
import com.her.agent.tools.appGuide
import com.her.data.calendar.CalendarDataSource
import com.her.data.db.HerDatabase
import com.her.data.remote.WebSearchClient
import com.her.data.repository.HerRepository
import com.her.data.retrieval.HybridRanker
import com.her.domain.AgentRunType
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import com.her.data.secure.AppSettingsStore
import java.util.Locale
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class AppGuideTest {
    @Test
    fun theGuideShowsThisPhonesLabelsAndSwitchesButNoKeys() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val app = AppSettingsStore(context, "app_guide_test").read().copy(weatherEnabled = false, webSearchEndpoint = "https://private.example")
        val guide = appGuide(context, app)
        assertTrue(guide, guide.contains("Settings → What she can use: Calendar access"))
        assertTrue(guide, guide.contains("Weather (off)"))
        assertTrue(appGuide(context, app.copy(weatherEnabled = true)).contains("Weather (on)"))
        assertFalse(guide.contains("private.example"))

        val persian = context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Locale("fa")) })
        assertTrue(appGuide(persian, app).contains("تنظیمات → به چه دسترسی دارد"))
        // Tool results are cut off at the end, where "what they can ask for" is, and she would never know.
        listOf(guide, appGuide(persian, app)).map { JSONObject().put("ok", true).put("guide", it).toString().length }.forEach {
            println("app guide: $it characters")
            assertTrue("the guide is $it characters", it <= AgentOrchestrator.MAX_TOOL_PAYLOAD_CHARS)
        }
    }

    @Test
    fun sheCanReadTheGuideInChatButNotInBackgroundRuns() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, HerDatabase::class.java).allowMainThreadQueries().build()
        try {
            val settings = AppSettingsStore(context, "app_guide_tool_test_${System.nanoTime()}")
            settings.update { it.copy(weatherEnabled = true) }
            val repo = HerRepository(db, settings)
            val tools = ToolRegistry(repo, HybridRanker(repo), settings, CalendarDataSource(context), WebSearchClient(), appGuide = { appGuide(context, settings.read()) })
            val result = tools.execute("get_app_guide", "{}")
            assertTrue(result.payloadJson, result.ok)
            assertTrue(JSONObject(result.payloadJson).getString("guide").contains("Weather (on)"))
            assertTrue(tools.specsFor(AgentRunType.CHAT).any { it.name == "get_app_guide" })
            assertFalse(tools.specsFor(AgentRunType.HOURLY).any { it.name == "get_app_guide" })
        } finally {
            db.close()
        }
    }
}
