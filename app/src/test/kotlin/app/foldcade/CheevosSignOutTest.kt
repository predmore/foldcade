package app.foldcade

import app.foldcade.api.plugin.CredentialStore
import app.foldcade.api.plugin.MemoryCredentialStore
import app.foldcade.host.PluginHost
import app.foldcade.language.CheevosState
import app.foldcade.language.DeviceReply
import app.foldcade.language.parseDeviceState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Signing out of RetroAchievements only forgets Foldcade's sign-in. The emulators keep theirs. */
@OptIn(ExperimentalCoroutinesApi::class)
class CheevosSignOutTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dolphin = "org.dolphinemu.dolphinemu"

    @Before fun main() = Dispatchers.setMain(dispatcher)
    @After fun reset() = Dispatchers.resetMain()

    private class Env(
        override val scope: CoroutineScope,
        override val credentials: CredentialStore = MemoryCredentialStore(),
    ) : CheevosHostEnv {
        override val shell = ShellController(SessionStore(MemoryPrefs()), PluginHost(Dispatchers.Unconfined, credentials))
        override val version: String? = null
        val calls = mutableListOf<String>()
        override suspend fun editCredentials(block: suspend () -> Unit) = block()
        override suspend fun cheevos(method: String, pkg: String, user: String?, token: String?): DeviceReply {
            calls += method
            return DeviceReply(ok = true, values = mapOf("ok" to true, "state" to "signedIn", "user" to "FoldcadeQA"))
        }
    }

    @Test fun signOutNeverCallsThePlugin() = runTest(dispatcher) {
        val env = Env(CoroutineScope(dispatcher))
        env.shell.setDevice(parseDeviceState("app.foldcade.thor", mapOf("ok" to true, "root" to "granted",
            "device" to "ayn-thor", "capabilities" to arrayOf("cheevos"), "cheevosPackages" to arrayOf(dolphin))))
        val host = CheevosHost(env)
        host.debugSignIn()
        // Signing in hands the account to each emulator once.
        assertEquals(listOf("cheevos.apply"), env.calls)
        assertEquals("FoldcadeQA", env.shell.model.cheevosUser)
        env.calls.clear()

        host.signOut()
        assertTrue(env.calls.isEmpty())
        assertNull(env.shell.model.cheevosUser)
        assertNull(host.load())
        // The emulator still holds the account, and its row says so, with no other account to compare.
        assertEquals(CheevosState.SignedIn, env.shell.model.cheevosStatuses[dolphin]?.state)
        // Nothing is sent once signed out.
        host.apply(dolphin)
        assertTrue(env.calls.isEmpty())
    }

    @Test fun aSaveThatFailsHalfwayLeavesNoAccountRatherThanAMixedOne() = runTest(dispatcher) {
        val store = MemoryCredentialStore()
        // An earlier account is saved, then the next save fails writing the username.
        store.put(CheevosCredentials.ID, CheevosCredentials.TOKEN, app.foldcade.api.plugin.Credential.ApiToken("OldTokenOldTokenOld1"))
        store.put(CheevosCredentials.ID, CheevosCredentials.USER, app.foldcade.api.plugin.Credential.ApiToken("OldUser"))
        val failing = object : CredentialStore by store {
            override suspend fun put(pluginId: String, key: String, credential: app.foldcade.api.plugin.Credential) {
                if (key == CheevosCredentials.USER) throw java.io.IOException("disk full")
                store.put(pluginId, key, credential)
            }
        }
        val host = CheevosHost(Env(CoroutineScope(dispatcher), failing))
        host.debugSignIn()
        // Never the new token with the old username: the account reads as signed out.
        assertNull(host.load())
    }
}
