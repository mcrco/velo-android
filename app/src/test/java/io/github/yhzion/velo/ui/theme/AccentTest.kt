package io.github.yhzion.velo.ui.theme

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** The accent is the phone's own (Material You) where Android has one, and the palette's where it has none. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AccentTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @After fun back() = VeloTheme.followAccent(null)

    @Test fun everySurfaceTakesTheAccentAndKeepsTheRest() {
        val accent = Color(0xFFFFB59D)
        val own = VeloPalettes.dark
        VeloTheme.followAccent(accent)
        val now = VeloTheme.colors
        for ((a, b) in listOf(own.backdrop to now.backdrop, own.sidebar to now.sidebar, own.chrome to now.chrome, own.overlay to now.overlay, own.sheet to now.sheet)) {
            assertEquals(accent, b.accent)
            assertEquals(listOf(a.surface, a.text, a.secondary, a.disabled, a.glass, a.glassEdge, a.onGlass, a.glassSelected, a.selected, a.divider, a.onAccent,
                a.ok, a.warning, a.danger, a.dangerText, a.onDanger, a.selectedEdge, a.groupEdge),
                listOf(b.surface, b.text, b.secondary, b.disabled, b.glass, b.glassEdge, b.onGlass, b.glassSelected, b.selected, b.divider, b.onAccent,
                    b.ok, b.warning, b.danger, b.dangerText, b.onDanger, b.selectedEdge, b.groupEdge))
        }
        assertEquals(accent.copy(alpha = own.paneFocus.alpha), now.paneFocus)
        assertEquals(own.raised, now.raised)
        VeloTheme.followAccent(accent)
        assertSame("the same accent draws nothing again", now, VeloTheme.colors)
        VeloTheme.followAccent(null)
        assertSame(own, VeloTheme.colors)
    }

    @Test fun thePhonesAccentReadsOnTheDarkSurfaces() {
        val accent = checkNotNull(systemAccent(context))
        assertTrue("$accent", (accent.luminance() + 0.05f) / (VeloPalettes.dark.chrome.surface.luminance() + 0.05f) >= 4.5f)
    }

    @Test fun android12HasOneTooAndAndroid11None() {
        val sdk = Build.VERSION.SDK_INT
        try {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", 31)
            checkNotNull(systemAccent(context))
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", 30)
            assertNull(systemAccent(context))
        } finally { ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", sdk) }
    }
}
