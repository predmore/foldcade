package app.foldcade

import androidx.compose.ui.geometry.Rect
import app.foldcade.ui.CatalogBrowsePosition
import app.foldcade.ui.checkAfterCatalogSettles
import app.foldcade.ui.releaseRowIntersectsViewport
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsReleaseViewportTest {
    @Test fun fastDpadSkimDoesNotCheckUntilNavigationSettles() = runTest {
        val viewport = MutableStateFlow<CatalogBrowsePosition?>(CatalogBrowsePosition(0, 0))
        val requested = mutableListOf<CatalogBrowsePosition>()
        backgroundScope.launch { viewport.checkAfterCatalogSettles { requested += it } }
        runCurrent()

        // Even a row that remains visible across multiple presses must wait for a pause.
        repeat(30) { index ->
            advanceTimeBy(250)
            viewport.value = CatalogBrowsePosition(index / 5, index + 1)
            runCurrent()
        }
        assertTrue(requested.isEmpty())

        advanceTimeBy(699)
        runCurrent()
        assertTrue(requested.isEmpty())
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(viewport.value), requested)
    }

    @Test fun draggingAndLeavingTheRowNeverQueuesARequest() = runTest {
        val viewport = MutableStateFlow<CatalogBrowsePosition?>(CatalogBrowsePosition(0, null))
        var requests = 0
        backgroundScope.launch { viewport.checkAfterCatalogSettles { requests++ } }
        runCurrent()

        advanceTimeBy(400)
        viewport.value = null
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(0, requests)
    }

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
