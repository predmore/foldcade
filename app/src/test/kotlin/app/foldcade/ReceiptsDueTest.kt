package app.foldcade

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReceiptsDueTest {
    @Test fun oneGamesSyncOwesOnlyThatGame() {
        val due = ReceiptsDue()
        due.owe("romm", "41")
        due.owe("romm", "53")
        due.owe("local", "zelda")
        assertEquals(setOf("41", "53"), due.take("romm"))
        assertEquals(emptySet<String>(), due.take("romm"))
        assertEquals(setOf("zelda"), due.take("local"))
    }

    @Test fun aWholeLibraryReadCoversItsGamesBeforeAndAfter() {
        val due = ReceiptsDue()
        due.owe("romm", "41")
        due.owe("romm")
        due.owe("romm", "53")
        assertNull(due.take("romm"))
        assertEquals(emptySet<String>(), due.take("romm"))
    }

    @Test fun aReplacedReadGivesItsGamesToTheNextOne() {
        val due = ReceiptsDue()
        due.owe("romm", "41")
        val first = due.take("romm")
        due.owe("romm", "53")
        due.giveBack("romm", first)
        assertEquals(setOf("41", "53"), due.take("romm"))

        due.owe("romm")
        val whole = due.take("romm")
        due.owe("romm", "64")
        due.giveBack("romm", whole)
        assertNull(due.take("romm"))
    }
}
