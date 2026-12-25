package com.her.data.secure

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.her.core.QuietHours
import com.her.core.newId
import com.her.data.backup.AutoBackupProblem
import com.her.focus.FocusSession
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class LlmSettings(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    /** The embedding model the imported settings name, if any. Carried from a scan or paste only, never stored with the key. */
    val embeddingModel: String? = null,
) {
    val isConfigured: Boolean
        get() = baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank()

    companion object {
        private fun labelled(names: String, value: String) =
            Regex("""(?:$names)["']?[ \t]*[:=][ \t]*["']?($value)""", RegexOption.IGNORE_CASE)

        private const val URL = """https?://[^\s"'`,;<>()\{\}]+"""
        private const val WORD = """[^\s"'`,;<>()\{\}]+"""
        private val baseUrlField = labelled("""base[ _-]?url|api[ _-]?(?:base|url)|endpoint""", URL)
        private val keyField = labelled("""api[ _-]?key|api[ _-]?token|auth[ _-]?token""", WORD)
        private val modelField = labelled("""(?<!embedding[ _-])model(?:[ _-]?(?:name|id))?""", WORD)
        private val embeddingField = labelled("""embedding[ _-]model(?:[ _-]?name)?""", WORD)
        private val anyUrl = Regex(URL, RegexOption.IGNORE_CASE)
        private val bareKey = Regex("""\bBearer[ \t]+([\w.-]{8,})|\b(sk-[\w-]{8,})""")
        private val requestPath = Regex("""/(?:chat/completions|models)?/*$""")
        private val versionedPath = Regex("""/v\d+\w*$""")

        /**
         * Reads model settings from any provider out of copied text or a QR code: Her Cloud's JSON, other JSON,
         * .env lines, "Base URL: …" notes, or a curl example. What the text lacks is left blank, so check
         * [isConfigured]; null means it holds neither a Base URL nor a key.
         */
        fun fromText(text: String): LlmSettings? {
            val plain = text.replace("\\", "") // JSON and shell escapes, as in https:\/\/
            fun Regex.value() = find(plain)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }.orEmpty()
            val key = keyField.value().ifEmpty { bareKey.value() }
            // An unlabelled link counts only beside a key or when it looks like an API, so a store link isn't taken for one.
            val url = baseUrlField.value().replace(requestPath, "").ifEmpty {
                anyUrl.find(plain)?.value.orEmpty().replace(requestPath, "").takeIf { key.isNotEmpty() || versionedPath.containsMatchIn(it) }.orEmpty()
            }
            if (url.isEmpty() && key.isEmpty()) return null
            return LlmSettings(url, key, modelField.value(), embeddingField.value().ifEmpty { null })
        }
    }
}

/**
 * API keys, encrypted with a key that never leaves this phone's key store.
 *
 * When they can't be read (a phone-to-phone transfer copies the file without its key, or the key store itself fails) she
 * still opens, with no model connected, instead of crashing on every launch. The file is replaced only once they connect
 * a model again, so a passing failure loses nothing.
 */
class SecureSettingsStore(
    private val context: Context,
    private val open: (Context) -> SharedPreferences = ::openEncrypted,
) {
    @Volatile private var prefs: SharedPreferences? = tryOpen()

    /** What they entered while [prefs] couldn't be opened; lasts until the app closes. */
    private val unsaved = ConcurrentHashMap<String, String>()

    /** False while the key store can't be used, so nothing written now would still be there tomorrow. */
    val canSave: Boolean get() = prefs != null

    /** The key for their own web search endpoint, if they set one. */
    var searchKey: String
        get() = get(KEY_SEARCH)
        set(value) = put(mapOf(KEY_SEARCH to value.trim()))

    fun read(): LlmSettings = LlmSettings(baseUrl = get(KEY_BASE), apiKey = get(KEY_API), model = get(KEY_MODEL))

    @Synchronized
    fun write(settings: LlmSettings) {
        put(mapOf(KEY_BASE to settings.baseUrl.trim().trimEnd('/'), KEY_API to settings.apiKey.trim(), KEY_MODEL to settings.model.trim()))
        if (prefs != null) return
        // They have just entered it all again, so nothing in the file that wouldn't open is worth keeping.
        context.deleteSharedPreferences(FILE)
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS) }
        prefs = tryOpen()
        if (prefs != null) put(unsaved.toMap())
    }

    private fun get(key: String): String = prefs.let { saved ->
        if (saved == null) unsaved[key] else runCatching { saved.getString(key, null) }.getOrNull()
    }.orEmpty()

    private fun put(values: Map<String, String>) {
        prefs?.edit { values.forEach { (key, value) -> putString(key, value) } } ?: unsaved.putAll(values)
    }

    private fun tryOpen(): SharedPreferences? = runCatching { open(context) }
        .onFailure { Log.w("Her", "Saved keys can't be read on this phone; starting without them", it) }.getOrNull()

    companion object {
        private const val FILE = "her_secure_settings"
        private const val KEY_BASE = "llm_base_url"
        private const val KEY_API = "llm_api_key"
        private const val KEY_MODEL = "llm_model"
        private const val KEY_SEARCH = "web_search_key"

        private fun openEncrypted(context: Context): SharedPreferences = EncryptedSharedPreferences.create(
            context,
            FILE,
            MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }
}

data class AppSettings(
    val deviceId: String,
    val quietHours: QuietHours,
    val developerMode: Boolean,
    val webSearchEnabled: Boolean,
    val embeddingsEnabled: Boolean,
    val webSearchEndpoint: String,
    val calendarEnabled: Boolean,
    val chatToolCallLimit: Int,
    val lastHourlyRunAt: Long,
    val lastNightlyDate: String,
    val lastBriefingDate: String,
    val onboardingSeeded: Boolean,
    val apiConfiguredOnce: Boolean,
    /** They went on without a model at first run; she answers once one is connected in Settings. */
    val setupSkipped: Boolean = false,
    val lastNotificationKey: String,
    val lastNotificationAt: Long,
    val memoryTabEnabled: Boolean,
    val runtimePermissionsAsked: Boolean,
    val hourlyDuringQuietHours: Boolean = false,
    val showReceipts: Boolean = true,
    val embeddingModel: String = DEFAULT_EMBEDDING_MODEL,
    /** What the last hourly model call already saw; a skipped hour leaves it alone. */
    val lastHourlyTriggers: Set<String> = emptySet(),
    val lastNightlyRunAt: Long = 0L,
    /** "<day>:<steps finished>", so a nightly review that stopped partway resumes at the next step. */
    val nightlyProgress: String = "",
    /** She may look people up in the phone's contacts. Off until they turn it on and grant the permission. */
    val contactsEnabled: Boolean = false,
    /** Set once contacts was part of a launch-time permission ask; older installs had already used runtimePermissionsAsked. */
    val contactsPermissionAsked: Boolean = false,
    /** Place reminders fire on arrival. On by default; the location permission is asked when first needed. */
    val placeRemindersEnabled: Boolean = true,
    /** She may look up the forecast. Off by default: a rounded location goes to Open-Meteo. */
    val weatherEnabled: Boolean = false,
    /** Last rounded "lat,lng" for the forecast, so the morning note works without background location. */
    val weatherPoint: String = "",
    /** She may start a conversation on her own; how often is up to her personality. */
    val initiativeEnabled: Boolean = true,
    /** Model for hourly, nightly and briefing passes; blank uses the chat model. */
    val backgroundModel: String = "",
    /** Daily input plus output tokens for hourly, nightly and briefing passes; 0 means no limit. */
    val backgroundTokenCap: Long = 0L,
    /** Her notifications swiped away since they last wrote to her. */
    val swipedNudges: Int = 0,
    /** The running pomodoro, if any. */
    val focus: FocusSession? = null,
    /** Opening Her asks for the phone's screen lock, and widgets hide her words. Kept out of backups: it depends on this phone's lock. */
    val appLock: Boolean = false,
    /** Low-demand mode runs until this time; 0 when off. Messages she would send first wait until it ends. */
    val lowDemandUntil: Long = 0L,
    val quietCompanyUntil: Long = 0L,
    /** When the morning note last mentioned a drop in their energy; once a week at most. */
    val energyDropNotedAt: Long = 0L,
    val listsTabEnabled: Boolean = true,
    /** The one file automatic backup saves over, as a document URI; blank when off. The permission to it is this phone's, so these four stay out of backups. */
    val autoBackupUri: String = "",
    /** When it last saved, and how big that copy was, to notice a database that has been wiped since. */
    val autoBackupAt: Long = 0L,
    val autoBackupBytes: Long = 0L,
    /** Why the last try left the older copy alone; null once one works. */
    val autoBackupProblem: AutoBackupProblem? = null,
)

const val DEFAULT_EMBEDDING_MODEL = "text-embedding-3-small"
const val HER_CLOUD_EMBEDDING_MODEL = "her-embedding"

/**
 * The embedding model to call. Her Cloud never served the old default, so on Her Cloud a model left at the default (or
 * blank) means Her Cloud's own: that covers codes and gift cards made before they named one. Read, not migrated, so it
 * follows a later switch to or from Her Cloud.
 */
fun embeddingModelFor(baseUrl: String, chosen: String): String {
    val model = chosen.trim()
    val herCloud = runCatching { java.net.URI(baseUrl.trim()).host }.getOrNull()?.lowercase()
        ?.let { it == "her-project.ir" || it.endsWith(".her-project.ir") } == true
    return if (herCloud && (model.isEmpty() || model == DEFAULT_EMBEDDING_MODEL)) HER_CLOUD_EMBEDDING_MODEL else model.ifEmpty { DEFAULT_EMBEDDING_MODEL }
}

class AppSettingsStore(context: Context, prefsName: String = "her_app_settings") {
    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    fun read(): AppSettings {
        val deviceId = prefs.getString(KEY_DEVICE, null) ?: newId().also {
            prefs.edit { putString(KEY_DEVICE, it) }
        }
        return AppSettings(
            deviceId = deviceId,
            quietHours = QuietHours(
                startMinutes = prefs.getInt(KEY_QH_START, 23 * 60 + 30),
                endMinutes = prefs.getInt(KEY_QH_END, 8 * 60),
            ),
            developerMode = prefs.getBoolean(KEY_DEV, false),
            webSearchEnabled = prefs.getBoolean(KEY_WEB, false),
            embeddingsEnabled = prefs.getBoolean(KEY_EMBED, false),
            webSearchEndpoint = prefs.getString(KEY_WEB_URL, "") ?: "",
            calendarEnabled = prefs.getBoolean(KEY_CAL, false),
            chatToolCallLimit = prefs.getInt(KEY_CHAT_LIMIT, 12),
            lastHourlyRunAt = prefs.getLong(KEY_HOURLY, 0L),
            lastNightlyDate = prefs.getString(KEY_NIGHTLY, "") ?: "",
            lastBriefingDate = prefs.getString(KEY_BRIEFING, "") ?: "",
            onboardingSeeded = prefs.getBoolean(KEY_ONBOARD, false),
            apiConfiguredOnce = prefs.getBoolean(KEY_API_ONCE, false),
            setupSkipped = prefs.getBoolean(KEY_SETUP_SKIPPED, false),
            lastNotificationKey = prefs.getString(KEY_NOTIF, "") ?: "",
            lastNotificationAt = prefs.getLong(KEY_NOTIF_AT, 0L),
            memoryTabEnabled = prefs.getBoolean(KEY_MEMORY_TAB, true),
            runtimePermissionsAsked = prefs.getBoolean(KEY_PERM_ASKED, false),
            hourlyDuringQuietHours = prefs.getBoolean(KEY_HOURLY_QUIET, false),
            showReceipts = prefs.getBoolean(KEY_RECEIPTS, true),
            embeddingModel = prefs.getString(KEY_EMBED_MODEL, DEFAULT_EMBEDDING_MODEL) ?: DEFAULT_EMBEDDING_MODEL,
            lastHourlyTriggers = prefs.getStringSet(KEY_HOURLY_TRIGGERS, null)?.toSet().orEmpty(),
            lastNightlyRunAt = prefs.getLong(KEY_NIGHTLY_AT, 0L),
            nightlyProgress = prefs.getString(KEY_NIGHTLY_PROGRESS, "") ?: "",
            contactsEnabled = prefs.getBoolean(KEY_CONTACTS, false),
            contactsPermissionAsked = prefs.getBoolean(KEY_CONTACTS_ASKED, false),
            placeRemindersEnabled = prefs.getBoolean(KEY_PLACES, true),
            weatherEnabled = prefs.getBoolean(KEY_WEATHER, false),
            weatherPoint = prefs.getString(KEY_WEATHER_POINT, "") ?: "",
            initiativeEnabled = prefs.getBoolean(KEY_INITIATIVE, true),
            backgroundModel = prefs.getString(KEY_BG_MODEL, "") ?: "",
            backgroundTokenCap = prefs.getLong(KEY_BG_CAP, 0L),
            swipedNudges = prefs.getInt(KEY_SWIPED, 0),
            focus = FocusSession.fromJson(prefs.getString(KEY_FOCUS, null)),
            appLock = prefs.getBoolean(KEY_APP_LOCK, false),
            lowDemandUntil = prefs.getLong(KEY_LOW_DEMAND, 0L),
            quietCompanyUntil = prefs.getLong(KEY_QUIET_COMPANY, 0L),
            energyDropNotedAt = prefs.getLong(KEY_ENERGY_NOTED, 0L),
            listsTabEnabled = prefs.getBoolean(KEY_LISTS_TAB, true),
            autoBackupUri = prefs.getString(KEY_AUTO_BACKUP, "") ?: "",
            autoBackupAt = prefs.getLong(KEY_AUTO_BACKUP_AT, 0L),
            autoBackupBytes = prefs.getLong(KEY_AUTO_BACKUP_BYTES, 0L),
            autoBackupProblem = prefs.getString(KEY_AUTO_BACKUP_PROBLEM, null)?.let { name -> AutoBackupProblem.entries.firstOrNull { it.name == name } },
        )
    }

    /** Read, change and write back in one step, so the UI and background runs don't undo each other's changes. */
    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(read())
        prefs.edit {
            putString(KEY_DEVICE, next.deviceId)
            putInt(KEY_QH_START, next.quietHours.startMinutes)
            putInt(KEY_QH_END, next.quietHours.endMinutes)
            putBoolean(KEY_DEV, next.developerMode)
            putBoolean(KEY_WEB, next.webSearchEnabled)
            putBoolean(KEY_EMBED, next.embeddingsEnabled)
            putString(KEY_WEB_URL, next.webSearchEndpoint)
            putBoolean(KEY_CAL, next.calendarEnabled)
            putInt(KEY_CHAT_LIMIT, next.chatToolCallLimit)
            putLong(KEY_HOURLY, next.lastHourlyRunAt)
            putString(KEY_NIGHTLY, next.lastNightlyDate)
            putString(KEY_BRIEFING, next.lastBriefingDate)
            putBoolean(KEY_ONBOARD, next.onboardingSeeded)
            putBoolean(KEY_API_ONCE, next.apiConfiguredOnce)
            putBoolean(KEY_SETUP_SKIPPED, next.setupSkipped)
            putString(KEY_NOTIF, next.lastNotificationKey)
            putLong(KEY_NOTIF_AT, next.lastNotificationAt)
            putBoolean(KEY_MEMORY_TAB, next.memoryTabEnabled)
            putBoolean(KEY_LISTS_TAB, next.listsTabEnabled)
            putBoolean(KEY_PERM_ASKED, next.runtimePermissionsAsked)
            putBoolean(KEY_HOURLY_QUIET, next.hourlyDuringQuietHours)
            putBoolean(KEY_RECEIPTS, next.showReceipts)
            putString(KEY_EMBED_MODEL, next.embeddingModel)
            putStringSet(KEY_HOURLY_TRIGGERS, next.lastHourlyTriggers)
            putLong(KEY_NIGHTLY_AT, next.lastNightlyRunAt)
            putString(KEY_NIGHTLY_PROGRESS, next.nightlyProgress)
            putBoolean(KEY_CONTACTS, next.contactsEnabled)
            putBoolean(KEY_CONTACTS_ASKED, next.contactsPermissionAsked)
            putBoolean(KEY_PLACES, next.placeRemindersEnabled)
            putBoolean(KEY_WEATHER, next.weatherEnabled)
            putString(KEY_WEATHER_POINT, next.weatherPoint)
            putBoolean(KEY_INITIATIVE, next.initiativeEnabled)
            putString(KEY_BG_MODEL, next.backgroundModel)
            putLong(KEY_BG_CAP, next.backgroundTokenCap)
            putInt(KEY_SWIPED, next.swipedNudges)
            putString(KEY_FOCUS, next.focus?.toJson())
            putBoolean(KEY_APP_LOCK, next.appLock)
            putLong(KEY_LOW_DEMAND, next.lowDemandUntil)
            putLong(KEY_QUIET_COMPANY, next.quietCompanyUntil)
            putLong(KEY_ENERGY_NOTED, next.energyDropNotedAt)
            putString(KEY_AUTO_BACKUP, next.autoBackupUri)
            putLong(KEY_AUTO_BACKUP_AT, next.autoBackupAt)
            putLong(KEY_AUTO_BACKUP_BYTES, next.autoBackupBytes)
            putString(KEY_AUTO_BACKUP_PROBLEM, next.autoBackupProblem?.name)
        }
        _state.value = next
    }

    /** The web search key used to be kept here in plain text. It goes only once the encrypted copy reads back. */
    fun moveSearchKeyTo(secure: SecureSettingsStore) {
        val plain = prefs.getString(KEY_WEB_KEY, null) ?: return
        if (plain.isNotBlank()) {
            if (!secure.canSave) return
            secure.searchKey = plain
            if (secure.searchKey != plain.trim()) return
        }
        prefs.edit { remove(KEY_WEB_KEY) }
    }

    fun readScheduleFingerprint(): String = prefs.getString(KEY_SCHEDULE, "") ?: ""

    fun writeScheduleFingerprint(value: String) {
        prefs.edit { putString(KEY_SCHEDULE, value) }
    }

    companion object {
        private const val KEY_DEVICE = "device_id"
        private const val KEY_QH_START = "quiet_start"
        private const val KEY_QH_END = "quiet_end"
        private const val KEY_DEV = "developer_mode"
        private const val KEY_WEB = "web_search"
        private const val KEY_EMBED = "embeddings"
        private const val KEY_WEB_URL = "web_search_url"
        private const val KEY_WEB_KEY = "web_search_key"
        private const val KEY_CAL = "calendar_enabled"
        private const val KEY_CONTACTS = "contacts_enabled"
        private const val KEY_CONTACTS_ASKED = "contacts_permission_asked"
        private const val KEY_PLACES = "place_reminders"
        private const val KEY_WEATHER = "weather_enabled"
        private const val KEY_WEATHER_POINT = "weather_point"
        private const val KEY_INITIATIVE = "initiative_enabled"
        private const val KEY_CHAT_LIMIT = "chat_tool_limit"
        private const val KEY_HOURLY = "last_hourly"
        private const val KEY_NIGHTLY = "last_nightly"
        private const val KEY_BRIEFING = "last_briefing"
        private const val KEY_ONBOARD = "onboarding_seeded"
        private const val KEY_API_ONCE = "api_configured_once"
        private const val KEY_SETUP_SKIPPED = "setup_skipped"
        private const val KEY_NOTIF = "last_notif_key"
        private const val KEY_NOTIF_AT = "last_notif_at"
        private const val KEY_MEMORY_TAB = "memory_tab_enabled"
        private const val KEY_LISTS_TAB = "lists_tab_enabled"
        private const val KEY_PERM_ASKED = "runtime_permissions_asked"
        private const val KEY_HOURLY_QUIET = "hourly_during_quiet_hours"
        private const val KEY_RECEIPTS = "show_receipts"
        private const val KEY_EMBED_MODEL = "embedding_model"
        private const val KEY_SCHEDULE = "schedule_fingerprint"
        private const val KEY_HOURLY_TRIGGERS = "last_hourly_triggers"
        private const val KEY_NIGHTLY_AT = "last_nightly_at"
        private const val KEY_NIGHTLY_PROGRESS = "nightly_progress"
        private const val KEY_BG_MODEL = "background_model"
        private const val KEY_BG_CAP = "background_token_cap"
        private const val KEY_SWIPED = "swiped_nudges"
        private const val KEY_FOCUS = "focus_session"
        private const val KEY_APP_LOCK = "app_lock"
        private const val KEY_LOW_DEMAND = "low_demand_until"
        private const val KEY_QUIET_COMPANY = "quiet_company_until"
        private const val KEY_ENERGY_NOTED = "energy_drop_noted_at"
        private const val KEY_AUTO_BACKUP = "auto_backup_uri"
        private const val KEY_AUTO_BACKUP_AT = "auto_backup_at"
        private const val KEY_AUTO_BACKUP_BYTES = "auto_backup_bytes"
        private const val KEY_AUTO_BACKUP_PROBLEM = "auto_backup_problem"
    }
}
