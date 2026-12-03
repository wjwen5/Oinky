package com.oinky.app.data

import android.content.Context
import com.oinky.app.widget.WidgetRefresher
import com.oinky.core.Currencies
import com.oinky.core.CustomCurrency
import com.oinky.core.Mood
import com.oinky.core.MoodFace
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Tiny SharedPreferences wrapper; the values are few and read synchronously at startup. */
class Settings(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _mainCurrency = MutableStateFlow(prefs.getString(KEY_MAIN, "SGD")!!)
    val mainCurrency: StateFlow<String> = _mainCurrency.asStateFlow()

    private val _diaryReminder = MutableStateFlow(prefs.getBoolean(KEY_DIARY_REMINDER, true))
    val diaryReminder: StateFlow<Boolean> = _diaryReminder.asStateFlow()

    private val _moodFaces = MutableStateFlow(loadFaces())

    /** The five mood faces, best (score 5) first. */
    val moodFaces: StateFlow<List<MoodFace>> = _moodFaces.asStateFlow()

    private fun loadFaces(): List<MoodFace> = Mood.entries.map { m ->
        MoodFace.decode(m.score, prefs.getString("mood_face_${m.score}", null)) ?: MoodFace.default(m)
    }

    fun setMoodFaces(faces: List<MoodFace>) {
        prefs.edit().apply { faces.forEach { putString("mood_face_${it.score}", it.encode()) } }.apply()
        _moodFaces.value = loadFaces()
        WidgetRefresher.request(appContext)
    }

    fun setMoodFace(face: MoodFace) = setMoodFaces(listOf(face))

    private val _wallpaperColors = MutableStateFlow(prefs.getBoolean("wallpaper_colors", false))

    /** Opt-in Material You colours; the DESIGN.md brand palette is the default. */
    val wallpaperColors: StateFlow<Boolean> = _wallpaperColors.asStateFlow()

    fun setWallpaperColors(on: Boolean) {
        prefs.edit().putBoolean("wallpaper_colors", on).apply()
        _wallpaperColors.value = on
    }

    fun setMainCurrency(code: String) {
        prefs.edit().putString(KEY_MAIN, code).apply()
        _mainCurrency.value = code
    }

    fun setDiaryReminder(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DIARY_REMINDER, enabled).apply()
        _diaryReminder.value = enabled
    }

    // ---- Currencies -----------------------------------------------------------------------

    private val _myCurrencies = MutableStateFlow(
        prefs.getString(KEY_MY_CURRENCIES, null)?.split(',')?.filter { it.isNotBlank() }.orEmpty(),
    )

    /** Currencies the user starred: listed first in every picker, and typeable in lowercase. */
    val myCurrencies: StateFlow<List<String>> = _myCurrencies.asStateFlow()

    fun toggleMyCurrency(code: String) {
        val now = _myCurrencies.value
        val next = if (code in now) now - code else now + code
        prefs.edit().putString(KEY_MY_CURRENCIES, next.joinToString(",")).apply()
        _myCurrencies.value = next
    }

    private val _customCurrencies = MutableStateFlow(loadCustom())

    /** Currencies the user defined (with an optional manual rate). */
    val customCurrencies: StateFlow<List<CustomCurrency>> = _customCurrencies.asStateFlow()

    private fun loadCustom(): List<CustomCurrency> =
        prefs.getString(KEY_CUSTOM_CURRENCIES, null).orEmpty().lines().mapNotNull { CustomCurrency.decode(it) }
            .also { list -> Currencies.custom = list.associateBy { it.code } }

    fun saveCustomCurrency(c: CustomCurrency) = writeCustom(_customCurrencies.value.filter { it.code != c.code } + c)

    fun deleteCustomCurrency(code: String) = writeCustom(_customCurrencies.value.filter { it.code != code })

    private fun writeCustom(list: List<CustomCurrency>) {
        prefs.edit().putString(KEY_CUSTOM_CURRENCIES, list.joinToString("\n") { it.encode() }).apply()
        Currencies.custom = list.associateBy { it.code }
        _customCurrencies.value = list
    }

    /** Extra words quick entry reads as currencies: starred codes in lowercase, custom codes and their words. */
    fun quickEntryAliases(): Map<String, String> = buildMap {
        myCurrencies.value.forEach { put(it.lowercase(), it) }
        customCurrencies.value.forEach { c ->
            put(c.code.lowercase(), c.code)
            c.aliases.forEach { put(it, c.code) }
        }
    }

    // ---- Backups --------------------------------------------------------------------------

    private val _autoBackupFolder = MutableStateFlow(prefs.getString(KEY_BACKUP_FOLDER, null))

    /** Folder (a persisted SAF tree URI) that weekly automatic backups go to; null = off. */
    val autoBackupFolder: StateFlow<String?> = _autoBackupFolder.asStateFlow()

    fun setAutoBackupFolder(uri: String?) {
        prefs.edit().putString(KEY_BACKUP_FOLDER, uri).apply()
        _autoBackupFolder.value = uri
    }

    private val _lastBackupAt = MutableStateFlow(prefs.getLong(KEY_LAST_BACKUP, 0L).takeIf { it > 0 })

    /** When the last successful backup (manual or automatic) finished, epoch millis. */
    val lastBackupAt: StateFlow<Long?> = _lastBackupAt.asStateFlow()

    fun markBackedUp(at: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(KEY_LAST_BACKUP, at).apply()
        _lastBackupAt.value = at
    }

    private val _backupError = MutableStateFlow(prefs.getString(KEY_BACKUP_ERROR, null))

    /** Why the last automatic backup failed, or null. */
    val backupError: StateFlow<String?> = _backupError.asStateFlow()

    fun setBackupError(message: String?) {
        prefs.edit().putString(KEY_BACKUP_ERROR, message).apply()
        _backupError.value = message
    }

    /** The user's choices that belong in a backup (not device-specific state like the backup folder). */
    fun snapshot(): Map<String, String> = buildMap {
        put(KEY_MAIN, mainCurrency.value)
        put(KEY_DIARY_REMINDER, diaryReminder.value.toString())
        put("wallpaper_colors", wallpaperColors.value.toString())
        moodFaces.value.forEach { put("mood_face_${it.score}", it.encode()) }
        put(KEY_MY_CURRENCIES, myCurrencies.value.joinToString(","))
        put(KEY_CUSTOM_CURRENCIES, customCurrencies.value.joinToString("\n") { it.encode() })
    }

    /**
     * Writes restored settings synchronously; the app restarts right after a restore, so the
     * in-memory flows don't need updating. [rewritePath] fixes sticker paths in mood faces.
     */
    fun restore(values: Map<String, String>, rewritePath: (String?) -> String?) {
        val e = prefs.edit()
        values[KEY_MAIN]?.let { e.putString(KEY_MAIN, it) }
        values[KEY_DIARY_REMINDER]?.let { e.putBoolean(KEY_DIARY_REMINDER, it.toBoolean()) }
        values["wallpaper_colors"]?.let { e.putBoolean("wallpaper_colors", it.toBoolean()) }
        values[KEY_MY_CURRENCIES]?.let { e.putString(KEY_MY_CURRENCIES, it) }
        values[KEY_CUSTOM_CURRENCIES]?.let { e.putString(KEY_CUSTOM_CURRENCIES, it) }
        Mood.entries.forEach { m ->
            val face = MoodFace.decode(m.score, values["mood_face_${m.score}"]) ?: return@forEach
            e.putString("mood_face_${m.score}", face.copy(stickerPath = rewritePath(face.stickerPath)).encode())
        }
        e.commit()
    }

    /** Used to notify about missed payments at most once per day. */
    var lastMissedNotifiedDay: Long
        get() = prefs.getLong(KEY_MISSED_DAY, -1)
        set(v) = prefs.edit().putLong(KEY_MISSED_DAY, v).apply()

    var lastDiaryNudgeDay: Long
        get() = prefs.getLong(KEY_DIARY_DAY, -1)
        set(v) = prefs.edit().putLong(KEY_DIARY_DAY, v).apply()

    private companion object {
        const val KEY_MAIN = "main_currency"
        const val KEY_DIARY_REMINDER = "diary_reminder"
        const val KEY_MISSED_DAY = "missed_notified_day"
        const val KEY_DIARY_DAY = "diary_nudge_day"
        const val KEY_BACKUP_FOLDER = "auto_backup_folder"
        const val KEY_LAST_BACKUP = "last_backup_at"
        const val KEY_BACKUP_ERROR = "auto_backup_error"
        const val KEY_MY_CURRENCIES = "my_currencies"
        const val KEY_CUSTOM_CURRENCIES = "custom_currencies"
    }
}
