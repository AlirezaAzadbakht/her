package com.her

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import com.her.data.secure.AppSettingsStore
import com.her.data.secure.LlmSettings
import com.her.data.secure.SecureSettingsStore
import javax.crypto.AEADBadTagException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class SecureSettingsStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val model = LlmSettings("https://api.example/v1", "sk-test", "small")

    // Robolectric has no Android key store, so ordinary preferences in the real file stand in for the encrypted ones.
    private fun working(context: Context) = context.getSharedPreferences("her_secure_settings", Context.MODE_PRIVATE)

    /** Fails on the first [times] tries, the way a file whose key stayed on another phone does. */
    private fun failing(times: Int): (Context) -> android.content.SharedPreferences {
        var left = times
        return { if (left-- > 0) throw AEADBadTagException() else working(it) }
    }

    @Test
    fun sheOpensWhenThePhonesKeyStoreDoesNotWork() {
        // The real thing, not a stand-in: it used to throw here, inside Application.onCreate, on every launch.
        val store = SecureSettingsStore(context)
        assertFalse(store.read().isConfigured)
        store.write(model)
        assertEquals("kept until the app closes", model, store.read())
    }

    @Test
    fun aPassingFailureLosesNothing() {
        SecureSettingsStore(context, ::working).write(model)
        val store = SecureSettingsStore(context, failing(times = 1))
        assertFalse(store.read().isConfigured)
        store.searchKey = "typed-meanwhile"
        assertEquals("the next start reads the file again", model, SecureSettingsStore(context, ::working).read())
    }

    @Test
    fun aFileThatCanNeverBeReadIsReplacedWhenTheyConnectAgain() {
        working(context).edit(commit = true) { putString("left_from_the_old_phone", "unreadable") }
        val store = SecureSettingsStore(context, failing(times = 1))
        store.searchKey = "search"
        store.write(model)
        assertEquals(model, store.read())

        val next = SecureSettingsStore(context, ::working)
        assertEquals(model, next.read())
        assertEquals("search", next.searchKey)
        assertFalse(working(context).contains("left_from_the_old_phone"))
    }

    @Test
    fun theSearchKeyLeavesPlainStorageOnlyOnceItIsEncrypted() {
        val plain = context.getSharedPreferences("search_key_move", Context.MODE_PRIVATE)
        plain.edit(commit = true) { putString("web_search_key", "secret") }
        val settings = AppSettingsStore(context, "search_key_move")

        settings.moveSearchKeyTo(SecureSettingsStore(context, failing(times = 1)))
        assertEquals("no working store yet, so it stays", "secret", plain.getString("web_search_key", null))

        val store = SecureSettingsStore(context, ::working)
        settings.moveSearchKeyTo(store)
        assertEquals("secret", store.searchKey)
        assertFalse(plain.contains("web_search_key"))

        // Later starts and settings changes neither bring it back nor clear the encrypted one.
        settings.update { it.copy(webSearchEnabled = true) }
        settings.moveSearchKeyTo(store)
        assertFalse(plain.contains("web_search_key"))
        assertEquals("secret", store.searchKey)
        assertTrue(settings.read().webSearchEnabled)
    }
}
