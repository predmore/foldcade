package app.foldcade

import app.foldcade.api.plugin.Credential
import app.foldcade.api.plugin.CredentialLookup
import app.foldcade.api.plugin.CredentialStore
import app.foldcade.language.CheevosCopy
import app.foldcade.language.DeviceReply
import app.foldcade.language.cheevosPackages
import app.foldcade.language.parseCheevosStatus
import app.foldcade.language.validCheevosToken
import app.foldcade.language.validCheevosUser
import app.foldcade.plugins.romm.RommAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What [CheevosHost] needs from the app. */
internal interface CheevosHostEnv {
    val scope: CoroutineScope
    val shell: ShellController
    val credentials: CredentialStore
    /** Foldcade's versionName, for RetroAchievements' User-Agent. */
    val version: String?
    suspend fun editCredentials(block: suspend () -> Unit)
    /** [DeviceControl.cheevos]. */
    suspend fun cheevos(method: String, pkg: String, user: String? = null, token: String? = null): DeviceReply?
}

/**
 * RetroAchievements, signed in once. The form, typed on the Thor only, gives a username and password, which
 * go over HTTPS to RetroAchievements' `login2` and nowhere else. There's no phone page: a password must never
 * cross the Wi-Fi in the clear. Foldcade keeps the returned token in the credential store and hands it to
 * Foldcade Thor for the emulators it supports, before each launch and once after sign-in. Signing out only
 * forgets Foldcade's sign-in: each emulator keeps its own, and has its own sign-out.
 * Main thread, except where it says.
 */
internal class CheevosHost(private val env: CheevosHostEnv) {
    private val login by lazy { RetroAchievementsLogin("Foldcade/${env.version ?: "dev"}") }

    /** Held for each emulator write and for sign-out, so a token being forgotten is never sent. */
    private val writes = Mutex()

    /** Only in memory while signed in. Never logged. */
    @Volatile
    private var token: String? = null

    fun open() {
        env.shell.openCheevos(null)
        val visit = env.shell.connectVisit
        env.scope.launch {
            val user = withTimeoutOrNull(ROMM_HINT_MS) { RommAccount.retroAchievementsUser() }?.takeIf(::validCheevosUser) ?: return@launch
            withContext(Dispatchers.Main.immediate) { env.shell.prefillCheevosUser(visit, user) }
        }
    }

    /** Signs in with what the form holds. The password leaves memory with the form. */
    fun save() {
        val shell = env.shell
        val user = shell.model.connectOrigin.trim()
        val password = shell.connectToken
        if (password.isEmpty()) return
        if (!validCheevosUser(user)) {
            shell.showConnectNote(CheevosCopy.refused)
            return
        }
        val ticket = shell.beginSetupValidation() ?: return
        env.scope.launch {
            try {
                val result = login.login(user, password)
                if (result !is CheevosLoginResult.SignedIn) {
                    withContext(Dispatchers.Main.immediate) {
                        if (shell.setupValidationCurrent(ticket)) shell.showConnectNote(when (result) {
                            CheevosLoginResult.Refused -> CheevosCopy.refused
                            CheevosLoginResult.Unverified -> CheevosCopy.unverified
                            else -> CheevosCopy.unreachable
                        })
                    }
                    return@launch
                }
                val saved = keep(result.user, result.token) { shell.setupValidationCurrent(ticket) }
                withContext(Dispatchers.Main.immediate) {
                    if (saved != null && shell.setupValidationCurrent(ticket)) {
                        if (saved) shell.closeConnect() else shell.showConnectNote(CheevosCopy.unreachable)
                    }
                }
                // Once now, for every emulator that's closed. The rest sign in before their next launch.
                if (saved == true) for (pkg in packages()) apply(pkg)
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) { shell.finishSetupValidation(ticket) }
            }
        }
    }

    /** Saves the account. Null when [current] said the form moved on first, else whether it saved. */
    private suspend fun keep(user: String, newToken: String, current: () -> Boolean = { true }): Boolean? {
        var outcome: Boolean? = null
        env.editCredentials {
            if (!withContext(Dispatchers.Main.immediate) { current() }) return@editCredentials
            // The username is written last and is what load() needs, so a failed or interrupted save can
            // leave the account signed out, never a new username paired with an old token.
            val saved = try {
                env.credentials.forget(CheevosCredentials.ID, CheevosCredentials.USER)
                env.credentials.put(CheevosCredentials.ID, CheevosCredentials.TOKEN, Credential.ApiToken(newToken))
                env.credentials.put(CheevosCredentials.ID, CheevosCredentials.USER, Credential.ApiToken(user))
                true
            } catch (cancelled: CancellationException) {
                runCatching { env.credentials.forget(CheevosCredentials.ID, CheevosCredentials.USER) }
                throw cancelled
            } catch (_: Exception) {
                runCatching { env.credentials.forget(CheevosCredentials.ID, CheevosCredentials.USER) }
                false
            }
            if (saved) token = newToken
            withContext(Dispatchers.Main.immediate) { if (saved) env.shell.setCheevosUser(user) }
            outcome = saved
        }
        return outcome
    }

    /**
     * Debug builds only: signs in as the fake account Foldcade Thor's QA buttons use, without asking
     * RetroAchievements, so sign-out and each emulator's row can be checked with no real account.
     */
    fun debugSignIn() {
        env.scope.launch { if (keep(DEBUG_USER, DEBUG_TOKEN) == true) for (pkg in packages()) apply(pkg) }
    }

    /** Off Main, under the credential gate. The saved account, or null. */
    suspend fun load(): String? {
        val user = (lookupOrUnreadable(env.credentials, CheevosCredentials.ID, CheevosCredentials.USER) as? CredentialLookup.Present)
            ?.credential as? Credential.ApiToken
        val saved = (lookupOrUnreadable(env.credentials, CheevosCredentials.ID, CheevosCredentials.TOKEN) as? CredentialLookup.Present)
            ?.credential as? Credential.ApiToken
        val valid = user != null && saved != null && validCheevosUser(user.value) && validCheevosToken(saved.value)
        token = if (valid) saved!!.value else null
        return if (valid) user!!.value else null
    }

    private suspend fun packages(): Set<String> = withContext(Dispatchers.Main.immediate) { env.shell.model.cheevosPackages() }

    /** Signs [pkg] in when it has no account or this one. Any other account is left as it is. */
    suspend fun apply(pkg: String) {
        writes.withLock {
            // Read under the lock: a sign-out that finished meanwhile leaves nothing to send.
            val current = token ?: return
            val user = withContext(Dispatchers.Main.immediate) { env.shell.model.cheevosUser } ?: return
            if (pkg !in packages()) return
            show(pkg, env.cheevos("cheevos.apply", pkg, user, current))
        }
    }

    suspend fun refresh(pkg: String) {
        if (pkg !in packages()) return
        show(pkg, env.cheevos("cheevos.status", pkg))
    }

    private suspend fun show(pkg: String, reply: DeviceReply?) {
        // A refused write, such as a running emulator, says nothing new about its sign-in.
        val status = reply?.takeIf { it.ok }?.let { parseCheevosStatus(it.values) } ?: return
        withContext(Dispatchers.Main.immediate) { env.shell.setCheevosStatus(pkg, status) }
    }

    /** A on an emulator's row: sign it in now, or read it again when it can't be. */
    fun signInNow(pkg: String) {
        env.scope.launch {
            apply(pkg)
            refresh(pkg)
        }
    }

    /**
     * Forgets Foldcade's sign-in, after any write in flight. Never asks the plugin: each emulator stays signed in
     * with the player's own account, and has its own sign-out.
     */
    fun signOut() {
        env.scope.launch { writes.withLock {
            env.editCredentials {
                val forgotten = try {
                    env.credentials.forgetPlugin(CheevosCredentials.ID)
                    true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
                if (forgotten) token = null
                withContext(Dispatchers.Main.immediate) { if (forgotten) env.shell.setCheevosUser(null) }
            }
        } }
    }

    private companion object {
        /** RomM's username is only a hint: the form never waits long for it. */
        const val ROMM_HINT_MS = 5_000L

        /** Foldcade Thor's QA account. Never a real one. */
        const val DEBUG_USER = "FoldcadeQA"
        const val DEBUG_TOKEN = "FoldcadeQaToken0"
    }
}
