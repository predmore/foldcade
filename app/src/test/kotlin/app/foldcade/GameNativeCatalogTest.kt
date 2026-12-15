package app.foldcade

import app.foldcade.language.HOME_ALL
import app.foldcade.language.HomeBoard
import app.foldcade.language.HomeItem
import app.foldcade.language.HomeKind
import app.foldcade.language.mergeHome
import app.foldcade.plugins.gamenative.CatalogGame
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

class GameNativeCatalogTest {
    @Test fun deviceRowsRequireAlignedBoundedValuesAndKnownStores() {
        val reply = mapOf(
            "ids" to intArrayOf(1, 2, 3, 4, 0, 5, 6),
            "titles" to arrayOf(" Steam ", "GOG", "Epic", "Unsupported", "Invalid", " ", "a".repeat(161)),
            "sources" to arrayOf("STEAM", "GOG", "EPIC", "EA", "GOG", "EPIC", "STEAM"),
        )
        assertEquals(listOf(CatalogGame("Steam", 1, "STEAM"), CatalogGame("GOG", 2, "GOG"),
            CatalogGame("Epic", 3, "EPIC")), parseGameNativeGames(reply))
        assertEquals(null, parseGameNativeGames(reply + ("ids" to intArrayOf(1))))
        assertEquals(null, parseGameNativeGames(reply + ("titles" to "Steam")))
        assertEquals(null, parseGameNativeGames(reply + ("titles" to Array(7) { 42 })))
        assertEquals(null, parseGameNativeGames(reply + ("titles" to Array(7) { "" })))
        assertEquals(emptyList<CatalogGame>(), parseGameNativeGames(mapOf(
            "titles" to emptyArray<String>(), "sources" to emptyArray<String>(), "ids" to intArrayOf(),
        )))
    }

    @Test fun failedReadsKeepTheSortedListThroughColdHomeMergeUntilConfirmedEmpty() {
        val file = Files.createTempDirectory("installed").resolve("installed.txt").toFile()
        val catalog = InstalledGameNative(file)
        val games = listOf(CatalogGame("celeste", 17, "EPIC"), CatalogGame("Portal 2", 620, "STEAM"),
            CatalogGame("Stardew Valley", 42, "GOG"))
        catalog.accept(games.reversed())
        catalog.accept(null)
        assertEquals(games, catalog.games)
        val restored = InstalledGameNative(file)
        restored.accept(null)
        assertEquals(games, restored.games)
        val items = restored.games.map { HomeItem("gamenative.${it.remoteKey}", it.title, HomeKind.GameNative) }
        val board = HomeBoard(slots = listOf(HOME_ALL, null, items[1].id),
            hidden = setOf(items[0].id), offHome = setOf(items[2].id))
        val merged = mergeHome(board, items, emptyList())
        assertEquals(board.slots, merged.slots)
        assertEquals(board.hidden, merged.hidden)
        assertEquals(board.offHome, merged.offHome)
        restored.accept(emptyList())
        assertEquals(emptyList<CatalogGame>(), InstalledGameNative(file).games)
    }

    @Test
    fun aConfirmedListRoundTripsThroughTheCatalogFile() {
        val dir = Files.createTempDirectory("gamenative-catalog").toFile()
        val file = dir.resolve("catalog.txt")
        val games = listOf(
            CatalogGame("Counter-Strike", 730, "STEAM"),
            CatalogGame("A title", 4, "EPIC"),
        )
        writeCatalog(file, games)
        assertEquals(games, readCatalog(file))
        writeCatalog(file, emptyList())
        assertEquals(emptyList<CatalogGame>(), readCatalog(file))
    }
}