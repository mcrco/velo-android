package io.github.yhzion.velo.ui.theme

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Appearance → Theme: the app is light or dark as chosen, or as the phone is; its accent is the phone's in the tone for it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AppThemeTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @After fun back() = VeloTheme.follow(dark = true, accent = null)

    @Test fun systemFollowsThePhoneAndTheOthersDoNot() {
        assertTrue(AppTheme.System.dark(systemDark = true))
        assertFalse(AppTheme.System.dark(systemDark = false))
        for (phone in listOf(true, false)) {
            assertFalse(AppTheme.Light.dark(phone))
            assertTrue(AppTheme.Dark.dark(phone))
        }
    }

    @Test fun theChoiceIsKeptByItsSavedNameAndAnUnknownOneIsSystem() {
        for (theme in AppTheme.entries) assertEquals(theme, AppTheme.parse(theme.saved))
        assertEquals(AppTheme.System, AppTheme.parse(null))
        assertEquals(AppTheme.System, AppTheme.parse("sepia"))
    }

    @Test fun nightModeIsReadFromTheConfiguration() {
        val night = Configuration().apply { uiMode = Configuration.UI_MODE_TYPE_NORMAL or Configuration.UI_MODE_NIGHT_YES }
        val day = Configuration().apply { uiMode = Configuration.UI_MODE_TYPE_NORMAL or Configuration.UI_MODE_NIGHT_NO }
        assertTrue(systemDark(night))
        assertFalse(systemDark(day))
    }

    @Test fun followingSwitchesThePaletteWithTheAccentOnIt() {
        VeloTheme.follow(dark = false, accent = null)
        assertSame(VeloPalettes.light, VeloTheme.colors)
        val accent = Color(0xFF8A3B12)
        VeloTheme.follow(dark = false, accent = accent)
        assertFalse(VeloTheme.colors.dark)
        assertEquals(accent, VeloTheme.colors.chrome.accent)
        assertEquals(VeloPalettes.light.chrome.surface, VeloTheme.colors.chrome.surface)
        val now = VeloTheme.colors
        VeloTheme.follow(dark = false, accent = accent)
        assertSame("the same theme and accent draw nothing again", now, VeloTheme.colors)
        VeloTheme.follow(dark = true, accent = null)
        assertSame(VeloPalettes.dark, VeloTheme.colors)
    }

    @Test fun thePhonesAccentReadsOnTheLightSurfacesInItsLightTone() {
        val light = checkNotNull(systemAccent(context, dark = false))
        val dark = checkNotNull(systemAccent(context, dark = true))
        assertNotEquals(light, dark)
        val surface = VeloPalettes.light.chrome.surface
        assertTrue("$light", (surface.luminance() + 0.05f) / (light.luminance() + 0.05f) >= 4.5f)
    }
}
