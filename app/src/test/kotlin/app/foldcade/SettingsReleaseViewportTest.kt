package app.foldcade

import androidx.compose.ui.geometry.Rect
import app.foldcade.ui.releaseRowIntersectsViewport
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsReleaseViewportTest {
    @Test fun onlyRowsOverlappingTheScrollableViewportCanCheck() {
        val viewport = Rect(20f, 100f, 400f, 300f)
        assertTrue(releaseRowIntersectsViewport(Rect(30f, 90f, 390f, 120f), viewport))
        assertTrue(releaseRowIntersectsViewport(Rect(30f, 290f, 390f, 340f), viewport))
        assertFalse(releaseRowIntersectsViewport(Rect(30f, 50f, 390f, 100f), viewport))
        assertFalse(releaseRowIntersectsViewport(Rect(30f, 300f, 390f, 360f), viewport))
        assertFalse(releaseRowIntersectsViewport(Rect.Zero, viewport))
        assertFalse(releaseRowIntersectsViewport(viewport, Rect.Zero))
    }
}
