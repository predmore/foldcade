package app.foldcade.credentials

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class SteadyBoxTest {
    private class Flaky(vararg results: Opened) : SecretBox {
        val queue = ArrayDeque(results.toList())
        var opens = 0
        override fun seal(plain: ByteArray, aad: ByteArray) = plain
        override fun open(sealed: ByteArray, aad: ByteArray): Opened { opens++; return queue.removeFirst() }
    }

    @Test
    fun aPrunedKeystoreOperationIsTriedAgain() {
        // Thor #447: keystore2 pruned the token read mid-decrypt during a Wi-Fi reconnect.
        val inner = Flaky(Opened.Unavailable, Opened.Plain(byteArrayOf(7)))
        val waits = mutableListOf<Long>()
        val opened = SteadyBox(inner, pause = { waits += it }).open(byteArrayOf(), byteArrayOf())
        assertArrayEquals(byteArrayOf(7), (opened as Opened.Plain).bytes)
        assertEquals(listOf(100L), waits)
    }

    @Test
    fun aKeystoreThatStaysDownIsStillUnavailable() {
        val inner = Flaky(Opened.Unavailable, Opened.Unavailable, Opened.Unavailable)
        assertSame(Opened.Unavailable, SteadyBox(inner, pause = {}).open(byteArrayOf(), byteArrayOf()))
        assertEquals(3, inner.opens)
    }

    @Test
    fun aGoneKeyOrBadBlobIsNotRetried() {
        for (final in listOf(Opened.KeyGone, Opened.BadBlob)) {
            val inner = Flaky(final)
            assertSame(final, SteadyBox(inner, pause = { error("No retry") }).open(byteArrayOf(), byteArrayOf()))
            assertEquals(1, inner.opens)
        }
    }
}

class KeyGoneTest {
    @Test
    fun onlyABareUnrecoverableKeyMeansTheKeyIsGone() {
        org.junit.Assert.assertTrue(keyGone(java.security.UnrecoverableKeyException("Key permanently invalidated")))
        val busy = java.security.UnrecoverableKeyException("Failed to obtain information about key").apply { initCause(java.security.KeyStoreException("busy")) }
        org.junit.Assert.assertFalse(keyGone(busy))
    }
}
