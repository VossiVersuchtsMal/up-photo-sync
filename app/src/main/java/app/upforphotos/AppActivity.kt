package app.upforphotos

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.upforphotos.data.AppSettings
import app.upforphotos.media.PhoneMedia
import app.upforphotos.ui.Brightness
import app.upforphotos.ui.ColorProfile
import app.upforphotos.ui.Selection
import app.upforphotos.ui.UpActions
import app.upforphotos.ui.UpScreen
import app.upforphotos.ui.UpTheme
import app.upforphotos.ui.UpViewModel
import app.upforphotos.ui.WhatsNewDialog

class AppActivity : ComponentActivity() {
    private val model: UpViewModel by viewModels()
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        model.onStart()
    }

    private val actions = object : UpActions {
        override fun change(update: (AppSettings) -> AppSettings) = model.change(update)
        override fun saveSelection(selection: Selection, start: Boolean) = model.saveSelection(selection, start)
        override fun uploadNow() = model.uploadNow()
        override fun stop() = model.stop()
        override fun testConnection(server: String, username: String, password: String) =
            model.testConnection(server, username, password)

        override fun answerCertificate(trust: Boolean) = model.answerCertificate(trust)
        override fun checkServer() = model.checkServer()
        override fun browse(path: List<String>) = model.browse(path)
        override fun closeBrowser() = model.closeBrowser()
        override fun useFolder(path: List<String>, newFolder: String) = model.useFolder(path, newFolder)
        override fun setUpdateCheck(on: Boolean) = model.setUpdateCheck(on)
        override fun checkForUpdate() = model.checkForUpdate()
        override fun dismissUpdate(version: String) = model.dismissUpdate(version)
        override fun openBatterySettings() {
            // Not every phone has this page.
            runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                .onFailure { openAppSettings() }
        }

        override fun setLook(brightness: Brightness, profile: ColorProfile) = model.setLook(brightness, profile)
        override fun forgetUploads() = model.forgetUploads()

        override fun requestAccess() {
            val notifications =
                if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()
            permissions.launch(PhoneMedia.permissions() + notifications)
        }

        override fun openAppSettings() = startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            val showWhatsNew by model.showWhatsNew.collectAsStateWithLifecycle()
            val look = state.settings
            val dark = look.brightness.isDark()
            // Status bar icons and the window behind the app follow the brightness chosen in the app.
            LaunchedEffect(dark, look.profile) {
                val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(bars, bars)
                window.setBackgroundDrawable(look.profile.colors(dark).background.toArgb().toDrawable())
            }
            UpTheme(look.brightness, look.profile) {
                UpScreen(state, actions)
                if (showWhatsNew) WhatsNewDialog(model::closeWhatsNew)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        model.onStop()
        // Not while the app is in use: the home screen reloads the icon and may close the app.
        if (!isChangingConfigurations) AppIcon.show(this, app.settings.current.profile)
    }

    override fun onStart() {
        super.onStart()
        model.onStart()
    }
}
