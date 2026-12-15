package app.foldcade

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
        assertEquals(emptyList<CatalogGame>(), parseGameNativeGames(reply + ("ids" to intArrayOf(1))))
        assertEquals(emptyList<CatalogGame>(), parseGameNativeGames(reply + ("titles" to "Steam")))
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