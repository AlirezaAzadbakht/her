package com.her

import android.app.Application
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import com.her.agent.tools.appGuide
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
        val app = AppSettingsStore(context, "app_guide_test").read().copy(weatherEnabled = false, webSearchApiKey = "sk-secret", webSearchEndpoint = "https://private.example")
        val guide = appGuide(context, app)
        assertTrue(guide, guide.contains("Settings → What she can use: Calendar access"))
        assertTrue(guide, guide.contains("Weather (off)"))
        assertTrue(appGuide(context, app.copy(weatherEnabled = true)).contains("Weather (on)"))
        assertFalse(guide.contains("sk-secret") || guide.contains("private.example"))

        val persian = context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Locale("fa")) })
        assertTrue(appGuide(persian, app).contains("تنظیمات → به چه دسترسی دارد"))
    }
}
