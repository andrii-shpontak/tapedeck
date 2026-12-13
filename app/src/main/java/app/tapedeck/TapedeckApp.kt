package app.tapedeck

import android.app.Application
import androidx.room.Room
import app.tapedeck.data.AppDatabase
import app.tapedeck.data.MIGRATION_1_2
import app.tapedeck.data.Repository
import app.tapedeck.engine.YtDlp
import app.tapedeck.storage.Storage
import app.tapedeck.ui.theme.ThemePreference
import app.tapedeck.work.Scheduler
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class TapedeckApp : Application() {
    private val engineFailureState = MutableStateFlow<String?>(null)
    private val warnMobileDataState = MutableStateFlow(true)
    private val themePreferenceState = MutableStateFlow(ThemePreference.SYSTEM)

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var database: AppDatabase
        private set
    lateinit var storage: Storage
        private set
    lateinit var ytDlp: YtDlp
        private set
    lateinit var scheduler: Scheduler
        private set
    lateinit var repository: Repository
        private set
    lateinit var engineReady: Deferred<Unit>
        private set

    val engineFailure: StateFlow<String?> = engineFailureState.asStateFlow()
    val warnMobileData: StateFlow<Boolean> = warnMobileDataState.asStateFlow()
    val themePreference: StateFlow<ThemePreference> = themePreferenceState.asStateFlow()

    fun setWarnMobileData(enabled: Boolean) {
        getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit().putBoolean(KEY_WARN_MOBILE_DATA, enabled).apply()
        warnMobileDataState.value = enabled
    }

    fun setThemePreference(preference: ThemePreference) {
        getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit().putString(KEY_THEME, preference.name).apply()
        themePreferenceState.value = preference
    }

    override fun onCreate() {
        super.onCreate()
        themePreferenceState.value = ThemePreference.entries.firstOrNull {
            it.name == getSharedPreferences(UI_PREFS, MODE_PRIVATE).getString(KEY_THEME, null)
        } ?: ThemePreference.SYSTEM
        warnMobileDataState.value =
            getSharedPreferences(UI_PREFS, MODE_PRIVATE).getBoolean(KEY_WARN_MOBILE_DATA, true)
        database = Room.databaseBuilder(this, AppDatabase::class.java, "tapedeck.db")
            .addMigrations(MIGRATION_1_2)
            .build()
        storage = Storage(this)
        scheduler = Scheduler(this)
        engineReady = appScope.async(Dispatchers.IO) { initEngine() }
        ytDlp = YtDlp(this, engineReady, appScope) { database.downloadDao().countRunning() > 0 }
        repository = Repository(database, storage, scheduler, ytDlp)
        appScope.launch(Dispatchers.IO) {
            storage.refresh()
            repository.recoverInterrupted()
        }
    }

    private fun initEngine() {
        try {
            YoutubeDL.init(this)
            FFmpeg.init(this)
        } catch (e: Throwable) {
            val message = e.message ?: e.javaClass.simpleName
            engineFailureState.value = message
            throw IllegalStateException(message, e)
        }
    }

    companion object {
        const val UI_PREFS = "tapedeck_ui"
        private const val KEY_WARN_MOBILE_DATA = "warn_mobile_data"
        private const val KEY_THEME = "theme"
    }
}
