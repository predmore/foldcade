package app.foldcade

import app.foldcade.api.plugin.Credential
import app.foldcade.api.plugin.CredentialLookup
import app.foldcade.language.CheevosCopy
import app.foldcade.language.CheevosStatus
import app.foldcade.language.DeviceReply
import app.foldcade.language.HostScreen
import app.foldcade.language.cheevosApplyMayHaveWritten
import app.foldcade.language.cheevosCloseFirstNotice
import app.foldcade.language.cheevosCouldNotNotice
import app.foldcade.language.cheevosPackages
import app.foldcade.language.cheevosRestored
import app.foldcade.language.cheevosSignOutPlan
import app.foldcade.language.cheevosSignedIn
import app.foldcade.language.cheevosSignedInValue
import app.foldcade.language.parseCheevosSignedIn
import app.foldcade.language.parseCheevosStatus
import app.foldcade.language.validCheevosToken
import app.foldcade.language.validCheevosUser
import app.foldcade.plugins.romm.RommAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * RetroAchievements, signed in once. The form, typed on the Thor only, gives a username and password, which
 * go over HTTPS to RetroAchievements' `login2` and nowhere else. There's no phone page: a password must never
 * cross the Wi-Fi in the clear. Foldcade keeps the returned token in the credential store and hands it to
 * Foldcade Thor for the emulators it supports, before each launch and once after sign-in.
 * Main thread, except where it says.
 */
internal class CheevosHost(private val app: FoldcadeApp) {
    private val login by lazy {
        val version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull()
        RetroAchievementsLogin("Foldcade/${version ?: "dev"}")
    }

    /**
     * Held for each emulator write and for a whole sign-out, so an apply already in flight can't sign an
     * emulator back in after Sign out everywhere put it back, and a token being forgotten is never sent.
     */
    private val writes = Mutex()

    /** Only in memory while signed in. Never logged. */
    @Volatile
    private var token: String? = null

    /**
     * Which emulators Foldcade may have signed in, per account: names only, nothing secret. Outside the credential
     * store, so Just Foldcade keeps it, as those emulators stay signed in. Sign out everywhere reads it when the
     * plugin can't be asked, and names them.
     */
    private val remembered by lazy { app.getSharedPreferences(REMEMBERED, android.content.Context.MODE_PRIVATE) }

    /** For [user], or null when Foldcade doesn't know: a sign-in kept from before this record. */
    @Synchronized
    private fun signedIn(user: String): Set<String>? =
        remembered.getString(rememberedKey(user), null)?.let(::parseCheevosSignedIn)

    /** Changes what's remembered for [user]. Nothing starts a record but a sign-in ([startRemembering]). */
    @Synchronized
    private fun remember(user: String, change: (Set<String>) -> Set<String>) {
        val now = signedIn(user) ?: return
        val next = change(now)
        if (next != now) remembered.edit().putString(rememberedKey(user), cheevosSignedInValue(next)).commit()
    }

    @Synchronized
    private fun startRemembering(user: String) {
        if (signedIn(user) == null) remembered.edit().putString(rememberedKey(user), "").commit()
    }

    private fun rememberedKey(user: String) = "signedIn:" + user.lowercase(java.util.Locale.ROOT)

    /** Still installed, even disabled: an uninstalled emulator took Foldcade's record of it along. */
    private fun installed(pkg: String) =
        runCatching { app.packageManager.getPackageInfo(pkg, 0) }.isSuccess

    fun open() {
        app.shell.openCheevos(null)
        val visit = app.shell.connectVisit
        app.scope.launch {
            val user = withTimeoutOrNull(ROMM_HINT_MS) { RommAccount.retroAchievementsUser() }?.takeIf(::validCheevosUser) ?: return@launch
            withContext(Dispatchers.Main.immediate) { app.shell.prefillCheevosUser(visit, user) }
        }
    }

    /** Signs in with what the form holds. The password leaves memory with the form. */
    fun save() {
        val shell = app.shell
        val user = shell.model.connectOrigin.trim()
        val password = shell.connectToken
        if (password.isEmpty()) return
        if (!validCheevosUser(user)) {
            shell.showConnectNote(CheevosCopy.refused)
            return
        }
        val ticket = shell.beginSetupValidation() ?: return
        app.scope.launch {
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
        app.editCredentials {
            if (!withContext(Dispatchers.Main.immediate) { current() }) return@editCredentials
            val saved = try {
                app.credentials.put(CheevosCredentials.ID, CheevosCredentials.USER, Credential.ApiToken(user))
                app.credentials.put(CheevosCredentials.ID, CheevosCredentials.TOKEN, Credential.ApiToken(newToken))
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            if (saved) {
                startRemembering(user)
                token = newToken
            }
            withContext(Dispatchers.Main.immediate) { if (saved) app.shell.setCheevosUser(user) }
            outcome = saved
        }
        return outcome
    }

    /**
     * Debug builds only: signs in as the fake account Foldcade Thor's QA buttons use, without asking
     * RetroAchievements, so sign-out and each emulator's row can be checked with no real account.
     */
    fun debugSignIn() {
        app.scope.launch { if (keep(DEBUG_USER, DEBUG_TOKEN) == true) for (pkg in packages()) apply(pkg) }
    }

    /** Off Main, under the credential gate. The saved account, or null. */
    suspend fun load(): String? {
        val user = (lookupOrUnreadable(app.credentials, CheevosCredentials.ID, CheevosCredentials.USER) as? CredentialLookup.Present)
            ?.credential as? Credential.ApiToken
        val saved = (lookupOrUnreadable(app.credentials, CheevosCredentials.ID, CheevosCredentials.TOKEN) as? CredentialLookup.Present)
            ?.credential as? Credential.ApiToken
        val valid = user != null && saved != null && validCheevosUser(user.value) && validCheevosToken(saved.value)
        token = if (valid) saved!!.value else null
        return if (valid) user!!.value else null
    }

    private suspend fun packages(): Set<String> = withContext(Dispatchers.Main.immediate) { app.shell.model.cheevosPackages() }

    /** Signs [pkg] in when it has no account or this one. Any other account is left as it is. */
    suspend fun apply(pkg: String) {
        writes.withLock {
            // Read under the lock: a sign-out that finished meanwhile leaves nothing to send.
            val current = token ?: return
            val user = withContext(Dispatchers.Main.immediate) { app.shell.model.cheevosUser } ?: return
            if (pkg !in packages()) return
            // Remembered before it's sent: a reply lost after the write still leaves it named.
            val before = signedIn(user)
            remember(user) { it + pkg }
            val reply = app.deviceControl.cheevos("cheevos.apply", pkg, user, current)
            if (!cheevosApplyMayHaveWritten(reply) && before != null && pkg !in before) remember(user) { it - pkg }
            show(pkg, reply, user)
        }
    }

    suspend fun refresh(pkg: String) {
        if (pkg !in packages()) return
        // As Foldcade's account, so what it can undo is only that account's.
        val user = withContext(Dispatchers.Main.immediate) { app.shell.model.cheevosUser }
        show(pkg, app.deviceControl.cheevos("cheevos.status", pkg, user), user)
    }

    /** [user] is the account the call asked as: what it says Foldcade signed in is remembered for that account. */
    private suspend fun show(pkg: String, reply: DeviceReply?, user: String?): CheevosStatus? {
        // A refused write, such as a running emulator, says nothing new about its sign-in.
        val status = reply?.takeIf { it.ok }?.let { parseCheevosStatus(it.values) } ?: return null
        if (user != null) remember(user) { cheevosSignedIn(it, pkg, status) }
        withContext(Dispatchers.Main.immediate) { app.shell.setCheevosStatus(pkg, status) }
        return status
    }

    /** A on an emulator's row: sign it in now, or read it again when it can't be. */
    fun signInNow(pkg: String) {
        app.scope.launch {
            apply(pkg)
            refresh(pkg)
        }
    }

    /**
     * Forgets the sign-in. [everywhere] first signs out each emulator Foldcade signed in for this account, and
     * must read every one to know which. An emulator that can't be read, or asked at all, or is open, or doesn't
     * confirm it signed out, stops it all with a note, and the player stays signed in: Foldcade never forgets a
     * token an emulator still uses. Just Foldcade always can.
     */
    fun signOut(everywhere: Boolean, screen: HostScreen) {
        app.scope.launch { writes.withLock {
            if (everywhere) {
                val user = withContext(Dispatchers.Main.immediate) { app.shell.model.cheevosUser } ?: return@launch
                val statuses = packages().associateWith { pkg ->
                    show(pkg, app.deviceControl.cheevos("cheevos.status", pkg, user), user)
                }
                val plan = cheevosSignOutPlan(statuses, signedIn(user)?.filterTo(mutableSetOf(), ::installed))
                val stopped = when {
                    plan.unasked || plan.failed.isNotEmpty() -> cheevosCouldNotNotice(screen, plan.failed)
                    plan.open.isNotEmpty() -> cheevosCloseFirstNotice(screen, plan.open)
                    else -> plan.restore.filterNot { pkg ->
                        cheevosRestored(show(pkg, app.deviceControl.cheevos("cheevos.restore", pkg, user), user))
                    }.takeIf { it.isNotEmpty() }?.let { cheevosCouldNotNotice(screen, it) }
                }
                if (stopped != null) {
                    withContext(Dispatchers.Main.immediate) { app.shell.showDialog(stopped) }
                    return@launch
                }
            }
            app.editCredentials {
                val forgotten = try {
                    app.credentials.forgetPlugin(CheevosCredentials.ID)
                    true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
                // What's remembered stays: each restore's reply took its emulator off, and Just Foldcade leaves them.
                if (forgotten) token = null
                withContext(Dispatchers.Main.immediate) { if (forgotten) app.shell.setCheevosUser(null) }
            }
        } }
    }

    private companion object {
        /** RomM's username is only a hint: the form never waits long for it. */
        const val ROMM_HINT_MS = 5_000L

        /** Foldcade Thor's QA account. Never a real one. */
        const val DEBUG_USER = "FoldcadeQA"
        const val DEBUG_TOKEN = "FoldcadeQaToken0"

        const val REMEMBERED = "cheevos_emulators"
    }
}
