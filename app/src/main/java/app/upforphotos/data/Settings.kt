package app.upforphotos.data

import android.content.Context
import androidx.core.content.edit
import app.upforphotos.net.Certificates
import app.upforphotos.net.ErrorKind
import app.upforphotos.net.RemotePaths
import app.upforphotos.net.WebDavClient
import app.upforphotos.sync.Schedule
import app.upforphotos.sync.SyncOptions
import app.upforphotos.sync.nextStart
import app.upforphotos.ui.Brightness
import app.upforphotos.ui.ColorProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

val REMIND_DAYS = listOf(3, 7, 14, 30)

data class AppSettings(
    val server: String = "",
    val username: String = "",
    val passwordStored: String = "",
    /** Fingerprint of a certificate for [server] that Android does not trust but the user has confirmed. */
    val certificate: String = "",
    /** Folder below "originals" that receives the photos; exactly as it is named on the server. */
    val target: String = "",
    val targetChosen: Boolean = false,
    /** Address and sign-in were tested successfully. */
    val connected: Boolean = false,
    /** The password may also query the index for photos that are already on the server. */
    val canAskIndex: Boolean = false,
    val autoUpload: Boolean = false,
    val schedule: Schedule = Schedule.ON_NEW_MEDIA,
    val intervalHours: Int = 6,
    /** Minutes since midnight. */
    val dailyMinute: Int = 2 * 60,
    /** Start of the last planned upload (interval or daily). */
    val lastStartMillis: Long = 0,
    /** A planned upload has started but not finished, for example because there is no Wi-Fi yet. */
    val due: Boolean = false,
    val allFolders: Boolean = false,
    val folders: Set<String> = emptySet(),
    /** The user has confirmed the folder selection. Nothing is uploaded before. */
    val foldersChosen: Boolean = false,
    val includeVideos: Boolean = true,
    val includeExisting: Boolean = false,
    /** Start time for "new media only". */
    val sinceSec: Long = 0,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val lastRunMillis: Long = 0,
    /** End of the last run that got through all files. */
    val lastSyncMillis: Long = 0,
    val lastStopped: Boolean = false,
    val lastError: ErrorKind? = null,
    val lastErrorDetail: String = "",
    /** Show a hint when the last synchronisation is long ago. */
    val remind: Boolean = false,
    val remindDays: Int = 7,
    val brightness: Brightness = Brightness.SYSTEM,
    val profile: ColorProfile = ColorProfile.PRISM,
) {
    val targetPath get() = target.split('/').filter { it.isNotEmpty() }

    /** Setup is complete: signed in, target folder chosen, folders on the phone confirmed. */
    val ready get() = connected && targetChosen && foldersChosen

    /** An error that only the user can solve: pause automatic uploads until the connection works again. */
    val paused get() = lastError?.stopsRun == true && lastError.needsUser

    val autoActive get() = autoUpload && ready && !paused

    fun nextStart(now: ZonedDateTime = ZonedDateTime.now()): ZonedDateTime? {
        val last = if (lastStartMillis > 0) Instant.ofEpochMilli(lastStartMillis).atZone(now.zone) else null
        return nextStart(schedule, intervalHours, dailyMinute, last, now)
    }

    /** Calendar days since the last complete synchronisation; null = never. */
    fun daysSinceSync(now: ZonedDateTime = ZonedDateTime.now()): Int? {
        if (lastSyncMillis <= 0) return null
        val last = Instant.ofEpochMilli(lastSyncMillis).atZone(now.zone).toLocalDate()
        return ChronoUnit.DAYS.between(last, now.toLocalDate()).toInt().coerceAtLeast(0)
    }

    val syncOverdue get() = remind && ready && (daysSinceSync() ?: 0) >= remindDays

    fun options() = SyncOptions(
        allFolders, folders, includeVideos, if (includeExisting) 0 else sinceSec, targetPath, canAskIndex,
    )
}

class Settings(context: Context, private val secrets: SecretStore) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(load())
    val flow: StateFlow<AppSettings> = state.asStateFlow()
    val current get() = state.value

    private fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            server = prefs.getString("server", null) ?: d.server,
            username = prefs.getString("username", null) ?: d.username,
            passwordStored = prefs.getString("password", null) ?: d.passwordStored,
            certificate = prefs.getString("certificate", null) ?: d.certificate,
            target = prefs.getString("target", null) ?: d.target,
            targetChosen = prefs.getBoolean("targetChosen", d.targetChosen),
            connected = prefs.getBoolean("connected", d.connected),
            canAskIndex = prefs.getBoolean("canAskIndex", d.canAskIndex),
            autoUpload = prefs.getBoolean("autoUpload", d.autoUpload),
            schedule = Schedule.entries.find { it.name == prefs.getString("schedule", null) } ?: d.schedule,
            intervalHours = prefs.getInt("intervalHours", d.intervalHours),
            dailyMinute = prefs.getInt("dailyMinute", d.dailyMinute),
            lastStartMillis = prefs.getLong("lastStartMillis", 0),
            due = prefs.getBoolean("due", d.due),
            allFolders = prefs.getBoolean("allFolders", d.allFolders),
            folders = prefs.getStringSet("folders", null)?.toSet() ?: d.folders,
            includeVideos = prefs.getBoolean("includeVideos", d.includeVideos),
            includeExisting = prefs.getBoolean("includeExisting", d.includeExisting),
            sinceSec = prefs.getLong("sinceSec", 0).takeIf { it > 0 }
                ?: (System.currentTimeMillis() / 1000).also { now -> prefs.edit { putLong("sinceSec", now) } },
            wifiOnly = prefs.getBoolean("wifiOnly", d.wifiOnly),
            chargingOnly = prefs.getBoolean("chargingOnly", d.chargingOnly),
            foldersChosen = prefs.getBoolean("foldersChosen", d.foldersChosen),
            // 0.1.1 only stored the last run.
            lastSyncMillis = prefs.getLong(
                "lastSyncMillis",
                if (prefs.getString("lastError", null) == null && !prefs.getBoolean("lastStopped", false)) prefs.getLong("lastRunMillis", 0) else 0,
            ),
            remind = prefs.getBoolean("remind", d.remind),
            remindDays = prefs.getInt("remindDays", d.remindDays),
            lastStopped = prefs.getBoolean("lastStopped", false),
            lastRunMillis = prefs.getLong("lastRunMillis", 0),
            lastError = prefs.getString("lastError", null)?.let { name -> ErrorKind.entries.find { it.name == name } },
            lastErrorDetail = prefs.getString("lastErrorDetail", null).orEmpty(),
            brightness = Brightness.entries.find { it.name == prefs.getString("brightness", null) } ?: d.brightness,
            profile = ColorProfile.entries.find { it.name == prefs.getString("profile", null) } ?: d.profile,
        )
    }

    @Synchronized
    fun update(change: (AppSettings) -> AppSettings) {
        val s = change(state.value)
        prefs.edit {
            putString("server", s.server)
            putString("username", s.username)
            putString("password", s.passwordStored)
            putString("certificate", s.certificate)
            putString("target", s.target)
            putBoolean("targetChosen", s.targetChosen)
            putBoolean("connected", s.connected)
            putBoolean("canAskIndex", s.canAskIndex)
            putBoolean("autoUpload", s.autoUpload)
            putString("schedule", s.schedule.name)
            putInt("intervalHours", s.intervalHours)
            putInt("dailyMinute", s.dailyMinute)
            putLong("lastStartMillis", s.lastStartMillis)
            putBoolean("due", s.due)
            putBoolean("allFolders", s.allFolders)
            putStringSet("folders", s.folders)
            putBoolean("includeVideos", s.includeVideos)
            putBoolean("includeExisting", s.includeExisting)
            putLong("sinceSec", s.sinceSec)
            putBoolean("wifiOnly", s.wifiOnly)
            putBoolean("chargingOnly", s.chargingOnly)
            putBoolean("foldersChosen", s.foldersChosen)
            putLong("lastSyncMillis", s.lastSyncMillis)
            putBoolean("remind", s.remind)
            putInt("remindDays", s.remindDays)
            putBoolean("lastStopped", s.lastStopped)
            putLong("lastRunMillis", s.lastRunMillis)
            putString("lastError", s.lastError?.name)
            putString("lastErrorDetail", s.lastErrorDetail)
            putString("brightness", s.brightness.name)
            putString("profile", s.profile.name)
        }
        state.value = s
    }

    fun password(): String? = current.passwordStored.takeIf { it.isNotEmpty() }?.let(secrets::decrypt)
    fun encrypt(password: String) = secrets.encrypt(password)

    fun client(): WebDavClient? {
        val url = RemotePaths.parseServer(current.server) ?: return null
        return WebDavClient(url, current.username, password() ?: return null, Certificates.client(url, current.certificate))
    }
}
