package app.upforphotos

import android.app.Application
import android.content.Context
import app.upforphotos.data.KeystoreSecrets
import app.upforphotos.data.SecretStore
import app.upforphotos.data.Settings
import app.upforphotos.data.UploadDb
import app.upforphotos.media.PhoneMedia
import app.upforphotos.net.WebDavClient
import app.upforphotos.sync.Notifications
import app.upforphotos.update.UpdateChecker

open class App : Application() {
    protected open val secrets: SecretStore = KeystoreSecrets
    val settings by lazy { Settings(this, secrets) }
    val db by lazy { UploadDb(this) }
    val updates by lazy { UpdateChecker(this, WebDavClient.defaultHttp) }
    val media by lazy { PhoneMedia(this) }

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
    }
}

val Context.app get() = applicationContext as App
