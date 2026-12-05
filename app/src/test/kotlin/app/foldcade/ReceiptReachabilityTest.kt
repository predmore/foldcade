package app.foldcade

import app.foldcade.language.SpotFact
import app.foldcade.language.SpotIssue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReceiptReachabilityTest {
    private val card = SpotFact.Unresolved(SpotIssue.CardNotFolder, "Pick a folder card.")

    @Test fun aCardTheNextLaunchSetsUpRecordsNothing() {
        // Neither a bad game file for a game that was reachable, nor a fresh claim over the last launch's reason.
        assertNull(receiptReachability(reachable = false, found = RefreshSpot.SetUpAtLaunch))
    }

    @Test fun aReasonOrAPlaceIsRecorded() {
        assertEquals(ReceiptNote(card), receiptReachability(reachable = false, found = RefreshSpot.Reason(card)))
        assertEquals(ReceiptNote(null), receiptReachability(reachable = false, found = RefreshSpot.Reason(null)))
        assertEquals(ReceiptNote(null), receiptReachability(reachable = true, found = RefreshSpot.Reason(null)))
    }
}
