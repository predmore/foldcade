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

class RetiredRecompStateTest {
    @Test fun aPortThatLeftTheCatalogLeavesNoChoiceOrUpdateSwitchBehind() {
        val kept = RecompCatalog.entries.first()
        val own = RecompCatalog.ownApps.first()
        val prefs = MemoryPrefs()
        SessionStore(prefs).apply {
            setGamePlayerChoice("game-a", app.foldcade.language.PlayerChoice("recomp.retired-port", label = "Old name"))
            setSystemPlayerChoice("xbox360", app.foldcade.language.PlayerChoice("recomp.retired-port", label = "Old name"))
            setGamePlayerChoice("game-b", app.foldcade.language.PlayerChoice("recomp.${kept.id}", label = kept.title))
            setGamePlayerChoice("game-c", app.foldcade.language.PlayerChoice("recomp.${own.id}", label = "Label"))
            setGamePlayerChoice("game-d", app.foldcade.language.PlayerChoice("retroarch", label = "RetroArch"))
            setRecompAutoUpdate("com.example.retired", true)
            setRecompAutoUpdate(kept.packageId, true)
            setRecompAutoUpdate("dev.lichii.android", true)
        }
        val store = SessionStore(prefs)
        assertTrue(store.gamePlayerChoice("game-a") == null)
        assertTrue(store.systemPlayerChoice("xbox360") == null)
        assertTrue(store.gamePlayerChoice("game-b")?.playerId == "recomp.${kept.id}")
        assertTrue(store.gamePlayerChoice("game-c")?.playerId == "recomp.${own.id}")
        assertTrue(store.gamePlayerChoice("game-d")?.playerId == "retroarch")
        assertFalse(store.recompAutoUpdate("com.example.retired"))
        assertFalse(prefs.all.keys.any { it.endsWith("com.example.retired") })
        assertTrue(store.recompAutoUpdate(kept.packageId))
        assertTrue(store.recompAutoUpdate("dev.lichii.android"))
    }
}
