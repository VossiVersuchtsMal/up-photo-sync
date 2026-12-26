package app.upforphotos.update

import android.content.Context
import androidx.annotation.ArrayRes
import androidx.core.content.edit
import app.upforphotos.BuildConfig
import app.upforphotos.R

class Release(val version: String, @ArrayRes val changes: Int)

/** Newest first. Every release gets an entry here and its texts in whats_new.xml. */
val RELEASES = listOf(
    Release("1.0.0", R.array.changes_1_0_0),
)

/** Shows the changes once after an update, but not after a new installation. */
class WhatsNew(private val context: Context, private val version: String = BuildConfig.VERSION_NAME) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    fun isDue(): Boolean {
        val seen = prefs.getString("seen", null)
        if (seen == version) return false
        if (seen != null || wasUpdated()) return true
        markSeen()
        return false
    }

    fun markSeen() = prefs.edit { putString("seen", version) }

    private fun wasUpdated() = context.packageManager.getPackageInfo(context.packageName, 0)
        .let { it.lastUpdateTime > it.firstInstallTime }
}
