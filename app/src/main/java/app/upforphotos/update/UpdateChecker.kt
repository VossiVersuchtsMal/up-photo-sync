package app.upforphotos.update

import android.content.Context
import androidx.core.content.edit
import app.upforphotos.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class UpdateState(
    val enabled: Boolean = true,
    val installed: String = BuildConfig.VERSION_NAME,
    /** Newest version found by the last check. */
    val latest: String? = null,
    val dismissed: String? = null,
    val checkedMillis: Long = 0,
    val checking: Boolean = false,
    val failed: Boolean = false,
) {
    val available get() = latest?.takeIf { enabled && isNewer(it, installed) }
    val announced get() = available?.takeIf { it != dismissed }
}

/** Looks for newer versions among the releases on GitHub. Sends nothing but the request itself. */
class UpdateChecker(
    context: Context,
    http: OkHttpClient,
    private val url: String = "https://api.github.com/repos/$REPOSITORY/releases/latest",
    installed: String = BuildConfig.VERSION_NAME,
) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val client = http.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
    private val current = MutableStateFlow(
        UpdateState(
            enabled = prefs.getBoolean("enabled", true), installed = installed,
            latest = prefs.getString("latest", null), dismissed = prefs.getString("dismissed", null),
            checkedMillis = prefs.getLong("checked", 0),
        ),
    )
    val state = current.asStateFlow()

    fun setEnabled(on: Boolean) {
        prefs.edit { putBoolean("enabled", on) }
        current.update { it.copy(enabled = on) }
    }

    fun dismiss(version: String) {
        prefs.edit { putString("dismissed", version) }
        current.update { it.copy(dismissed = version) }
    }

    /** Checks at most once a day, and only if the user has not turned it off. */
    suspend fun checkIfDue(now: Long = System.currentTimeMillis()) {
        val s = current.value
        // A time in the future means that the clock was changed.
        if (s.enabled && (s.checkedMillis > now || now - s.checkedMillis >= TimeUnit.DAYS.toMillis(1))) checkNow(now)
    }

    suspend fun checkNow(now: Long = System.currentTimeMillis()) {
        if (current.value.checking) return
        current.update { it.copy(checking = true, failed = false) }
        val result = withContext(Dispatchers.IO) { runCatching { fetch() } }
        result.onSuccess { latest ->
            prefs.edit { putString("latest", latest).putLong("checked", now) }
            current.update { it.copy(latest = latest, checkedMillis = now) }
        }
        current.update { it.copy(checking = false, failed = result.isFailure) }
    }

    /** GitHub leaves out drafts and pre-releases. Null means that nothing is released yet. */
    private fun fetch(): String? {
        val request = Request.Builder().url(url).header("Accept", "application/vnd.github+json").build()
        return client.newCall(request).execute().use { response ->
            when {
                response.code == 404 -> null
                !response.isSuccessful -> throw IOException("HTTP ${response.code}")
                else -> JSONObject(response.body.string()).getString("tag_name").removePrefix("v")
            }
        }
    }

    companion object {
        private const val REPOSITORY = "VossiVersuchtsMal/up-photo-sync"
        const val PROJECT_PAGE = "https://github.com/$REPOSITORY"
        const val DOWNLOAD_PAGE = "$PROJECT_PAGE/releases/latest"
    }
}

/** Compares versions such as 1.2.0 number by number. Anything else never counts as newer. */
fun isNewer(candidate: String, installed: String): Boolean {
    fun numbers(version: String) = version.removePrefix("v").split('.').map { it.toIntOrNull() }
    val a = numbers(candidate)
    val b = numbers(installed)
    if (null in a || null in b) return false
    for (i in 0 until maxOf(a.size, b.size)) {
        val difference = (a.getOrNull(i) ?: 0).compareTo(b.getOrNull(i) ?: 0)
        if (difference != 0) return difference > 0
    }
    return false
}
