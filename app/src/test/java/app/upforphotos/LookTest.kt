package app.upforphotos

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.test.core.app.ApplicationProvider
import app.upforphotos.data.SecretStore
import app.upforphotos.data.Settings
import app.upforphotos.ui.Brightness
import app.upforphotos.ui.ColorProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class LookTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName)
    private fun icons() = context.packageManager.queryIntentActivities(launcher, 0).map { it.activityInfo.name.substringAfterLast('.') }

    private fun switchIcons() {
        assertEquals("the entry of 0.1.0 stays", listOf("MainActivity"), icons())
        listOf("VIOLET" to "VioletIcon", "LAGOON" to "LagoonIcon", "EMBER" to "EmberIcon", "EMBER" to "EmberIcon", "PRISM" to "MainActivity")
            .forEach { (profile, icon) ->
                AppIcon.show(context, ColorProfile.valueOf(profile))
                assertEquals(listOf(icon), icons())
            }
    }

    @Test fun `exactly one icon is active`() = switchIcons()
    @Test @Config(sdk = [32]) fun `exactly one icon is active on Android 12`() = switchIcons()

    @Test fun `every icon has its own colours`() {
        val colours = listOf("MainActivity", "VioletIcon", "LagoonIcon", "EmberIcon").map { name ->
            val icon = context.packageManager.getActivityInfo(
                ComponentName(context, "app.upforphotos.$name"), PackageManager.MATCH_DISABLED_COMPONENTS,
            ).loadIcon(context.packageManager)
            val image = Bitmap.createBitmap(216, 216, Bitmap.Config.ARGB_8888)
            icon.setBounds(0, 0, 216, 216)
            icon.draw(Canvas(image))
            File("build/screens").mkdirs()
            File("build/screens/icon_$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            image.getPixel(108, 190)
        }
        assertEquals(4, colours.toSet().size)
    }

    @Test fun `text is readable in every profile`() {
        fun contrast(a: Color, b: Color) = (maxOf(a.luminance(), b.luminance()) + 0.05f) / (minOf(a.luminance(), b.luminance()) + 0.05f)
        for (profile in ColorProfile.entries) for (dark in listOf(false, true)) profile.colors(dark).run {
            mapOf(
                "button" to contrast(onPrimary, primary), "text" to contrast(onSurface, surfaceContainerHighest),
                "hint" to contrast(onSurfaceVariant, surfaceContainerHighest), "link" to contrast(primary, surfaceContainerHighest),
                "panel" to contrast(onPrimaryContainer, primaryContainer), "error" to contrast(error, surfaceContainerHighest),
            ).forEach { (what, value) -> assertTrue("$profile dark=$dark $what $value", value >= 4.5f) }
        }
    }

    @Test fun `the choice is kept`() {
        val secrets = object : SecretStore {
            override fun encrypt(plain: String) = plain
            override fun decrypt(stored: String) = stored
        }
        Settings(context, secrets).update { it.copy(brightness = Brightness.DARK, profile = ColorProfile.LAGOON) }
        val restored = Settings(context, secrets).current
        assertEquals(Brightness.DARK to ColorProfile.LAGOON, restored.brightness to restored.profile)
    }
}
