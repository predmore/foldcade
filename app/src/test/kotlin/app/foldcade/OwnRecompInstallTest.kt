package app.foldcade

import app.foldcade.plugins.recomp.RecompCatalog
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnRecompInstallTest {
    private val expected = "a".repeat(64)
    private val other = "b".repeat(64)

    @Test fun onlyTheExpectedSignerCounts() {
        assertTrue(ownRecompSignerAccepted(expected, setOf(expected)))
        assertFalse(ownRecompSignerAccepted(expected, setOf(other)))
        assertFalse(ownRecompSignerAccepted(expected, emptySet()))
        assertFalse(ownRecompSignerAccepted(expected, setOf(expected, other)))
    }

    @Test fun aDebugBuildAlsoTakesAStubSignedLikeItself() {
        assertTrue(ownRecompSignerAccepted(expected, setOf(other), testSigners = setOf(other)))
        assertFalse(ownRecompSignerAccepted(expected, setOf("c".repeat(64)), testSigners = setOf(other)))
        assertFalse(ownRecompSignerAccepted(expected, emptySet(), testSigners = emptySet()))
    }

    @Test fun everyRecompPackageIsVisibleAndFiledAsAGame() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        for (name in RecompCatalog.packageIds) assertTrue(name, manifest.contains("<package android:name=\"$name\" />"))
        assertTrue(RecompCatalog.ownApps.all { it.packageId in RecompCatalog.packageIds })
        assertTrue(RecompCatalog.ownApps.none { it.packageId in VerifiedAppCatalog.packageIds })
    }
}
