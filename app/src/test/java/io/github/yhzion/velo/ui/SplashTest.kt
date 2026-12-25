package io.github.yhzion.velo.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashTest {
    private val eps = 1e-4f

    @Test fun theFirstFrameIsAnEmptyScreen() {
        // What Android's own splash shows before it: nothing appears at once, and nothing jumps.
        val f = splashFrame(0)
        assertEquals(0f, f.cursor, eps)
        assertEquals(0f, f.open, eps)
        assertEquals(0f, f.shade, eps)
    }

    @Test fun theCursorComesUpInTheFirst120Ms() {
        assertEquals(0.5f, splashFrame(60).cursor, eps)
        assertEquals(1f, splashFrame(120).cursor, eps)
    }

    @Test fun theCursorStandsUprightBeforeItLeans() {
        // Long enough to be seen as a cursor: whole, upright, alone.
        for (t in 120..220L) {
            assertEquals(1f, splashFrame(t).cursor, eps)
            assertEquals(0f, splashFrame(t).open, eps)
            assertEquals(0f, splashFrame(t).shade, eps)
        }
    }

    @Test fun theMarkOpensFrom220To720Ms() {
        assertEquals(0f, splashFrame(220).open, eps)
        assertTrue(splashFrame(300).open in 0.01f..0.5f)
        // It settles long: past half way well before half the time, and nearly there with a fifth of it left.
        assertTrue(splashFrame(470).open > 0.75f)
        assertTrue(splashFrame(620).open in 0.97f..0.9999f)
        assertEquals(1f, splashFrame(720).open, eps)
    }

    @Test fun theShadeShowsAsItComesOutFromBehindTheCursor() {
        assertEquals(0f, splashFrame(220).shade, eps)
        assertEquals(0.5f, splashFrame(345).shade, eps)
        assertEquals(1f, splashFrame(470).shade, eps)
    }

    @Test fun theLastFrameHoldsAndIsTheReducedMotionFrame() {
        // The mark stands whole before the timeline ends, and from then on.
        assertEquals(SplashFrame.End, splashFrame(720))
        assertEquals(SplashFrame.End, splashFrame(SplashDurationMs))
        assertEquals(SplashFrame.End, splashFrame(5000))
        assertEquals(splashFrame(0), splashFrame(-1))
        with(SplashFrame.End) {
            assertEquals(1f, cursor, eps)
            assertEquals(1f, open, eps)
            assertEquals(1f, shade, eps)
        }
    }

    @Test fun nothingLoopsOrBounces() {
        // Every part moves one way only and stays in 0..1: no loop, no overshoot.
        var last = splashFrame(0)
        for (t in 1..1200L) {
            val f = splashFrame(t)
            for ((now, was) in f.parts().zip(last.parts())) {
                assertTrue("t=$t $now", now in 0f..1f)
                assertTrue("t=$t", now >= was - eps)
            }
            last = f
        }
    }

    private fun SplashFrame.parts() = listOf(cursor, open, shade)

    @Test fun itIsShort() {
        // It keeps the first screen waiting: all of it, the fade included, in little over a second.
        assertTrue(SplashDurationMs + SplashFadeMs <= 1200L)
    }

    @Test fun theMarkIsOneSizeOnPhonesAndAStepLargerWhereThereIsRoom() {
        assertEquals(80f, splashMarkDp(393f), eps)
        assertEquals(80f, splashMarkDp(475f), eps)
        assertEquals(96f, splashMarkDp(821f), eps)
        // A phone held sideways is as wide as the open fold.
        assertEquals(splashMarkDp(821f), splashMarkDp(894f), eps)
    }

    @Test fun reducedMotionWhenAnimationsAreOff() {
        assertTrue(splashReduced(animatorScale = 0f))
        assertFalse(splashReduced(animatorScale = 1f))
        assertFalse(splashReduced(animatorScale = 0.5f))
    }

    @Test fun theAnimatorScaleStretchesTheTimeline() {
        assertEquals(700L, splashTime(elapsedMs = 700, animatorScale = 1f))
        assertEquals(350L, splashTime(elapsedMs = 700, animatorScale = 2f))
        assertEquals(1400L, splashTime(elapsedMs = 700, animatorScale = 0.5f))
    }

    @Test fun onlyAColdStartShowsTheSplash() {
        assertTrue(showSplash(shownInProcess = false, restored = false, deepLink = false))
        // The activity made again (a change it does not handle itself) or the task brought back: no splash.
        assertFalse(showSplash(shownInProcess = true, restored = false, deepLink = false))
        assertFalse(showSplash(shownInProcess = false, restored = true, deepLink = false))
        // Opened from a notification for a pane or an SSH question: straight to it.
        assertFalse(showSplash(shownInProcess = false, restored = false, deepLink = true))
    }

    @Test fun androidsOwnSplashIsTheColourTheSplashStartsOn() {
        val themes = java.io.File("src/main/res/values/themes.xml").readText()
        val colour = Regex("""<color name="velo_splash_background">#([0-9A-F]{6})</color>""").find(themes)!!.groupValues[1]
        val surface = io.github.yhzion.velo.ui.theme.VeloPalettes.dark.sidebar.surface
        assertEquals(androidx.compose.ui.graphics.Color(0xFF000000 or colour.toLong(16)), surface)
        assertTrue(themes.contains("""android:windowSplashScreenBackground">@color/velo_splash_background"""))
    }

    @Test fun theSplashLeavesAfterItsTimelineOrAShortHoldWhenReduced() {
        assertFalse(splashDone(elapsedMs = SplashDurationMs + SplashFadeMs - 1, reduced = false))
        assertTrue(splashDone(elapsedMs = SplashDurationMs + SplashFadeMs, reduced = false))
        assertFalse(splashDone(elapsedMs = SplashReducedHoldMs - 1, reduced = true))
        assertTrue(splashDone(elapsedMs = SplashReducedHoldMs, reduced = true))
    }

    @Test fun theSplashFadesOutAfterItsTimelineButNotWhenReduced() {
        assertEquals(1f, splashAlpha(elapsedMs = SplashDurationMs, reduced = false), eps)
        assertEquals(0.5f, splashAlpha(elapsedMs = SplashDurationMs + SplashFadeMs / 2, reduced = false), eps)
        assertEquals(1f, splashAlpha(elapsedMs = SplashReducedHoldMs - 1, reduced = true), eps)
    }
}
