package app.foldcade

import android.net.ConnectivityManager
import app.foldcade.api.plugin.Credential
import app.foldcade.api.plugin.CredentialLookup
import app.foldcade.language.CHEEVOS_EMULATORS
import app.foldcade.language.CheevosCopy
import app.foldcade.language.CheevosLogin
import app.foldcade.language.CheevosPhonePage
import app.foldcade.language.CheevosStatus
import app.foldcade.language.ConnectKind
import app.foldcade.language.HostScreen
import app.foldcade.language.KeyDropPage
import app.foldcade.language.cheevosCloseFirstNotice
import app.foldcade.language.cheevosPackages
import app.foldcade.language.parseCheevosStatus
import app.foldcade.language.readCheevosLogin
import app.foldcade.language.validCheevosToken
import app.foldcade.language.validCheevosUser
import app.foldcade.net.LanDrop
import app.foldcade.plugins.romm.RommAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * RetroAchievements, signed in once. The phone page (or the form) gives a username and password, which go
 * to RetroAchievements' `login2` and nowhere else. Foldcade keeps the returned token in the credential store
 * and hands it to Foldcade Thor for the emulators it supports, before each launch and once after sign-in.
 * Main thread, except where it says.
 */
internal class CheevosHost(private val app: FoldcadeApp) {
    private val login by lazy {
        val version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull()
        RetroAchievementsLogin("Foldcade/${version ?: "dev"}")
    }

    /** Only in memory while signed in. Never logged. */
    @Volatile
    private var token: String? = null

    /** The phone's page. [user] is the form's username when the drop opened. */
    private val page = object : KeyDropHost.Page<CheevosLogin> {
        @Volatile
        var user: String? = null
        override fun form(action: String, colors: KeyDropPage.Colors) = CheevosPhonePage.form(action, colors, user)
        override fun done(received: Boolean, colors: KeyDropPage.Colors) = CheevosPhonePage.done(received, colors)
        override fun read(body: String) = readCheevosLogin(LanDrop.formFields(body))
    }

    val drop by lazy {
        KeyDropHost(app.getSystemService(ConnectivityManager::class.java), app.scope, app::phonePageColors, page) { sent ->
            val shell = app.shell
            if (shell.model.connectOpen && shell.model.connectKind == ConnectKind.Cheevos) {
                shell.editOrigin(sent.user)
                shell.editToken(sent.password)
                save()
            }
        }
    }

    /** The form is open on a shown screen, or not: the phone page follows. */
    fun want(open: Boolean, busy: Boolean) {
        if (open) page.user = app.shell.model.connectOrigin.trim().takeIf(::validCheevosUser)
        drop.want(open)
        drop.checking(busy)
    }

    fun open() {
        app.shell.openCheevos(null)
        val visit = app.shell.connectVisit
        app.scope.launch {
            val user = withTimeoutOrNull(ROMM_HINT_MS) { RommAccount.retroAchievementsUser() }?.takeIf(::validCheevosUser) ?: return@launch
            withContext(Dispatchers.Main.immediate) {
                app.shell.prefillCheevosUser(visit, user)
                // A page already open gets it when it next opens. The form shows it now.
            }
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
                app.editCredentials {
                    if (!withContext(Dispatchers.Main.immediate) { shell.setupValidationCurrent(ticket) }) return@editCredentials
                    val saved = try {
                        app.credentials.put(CheevosCredentials.ID, CheevosCredentials.USER, Credential.ApiToken(result.user))
                        app.credentials.put(CheevosCredentials.ID, CheevosCredentials.TOKEN, Credential.ApiToken(result.token))
                        true
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        false
                    }
                    if (saved) token = result.token
                    withContext(Dispatchers.Main.immediate) {
                        if (saved) shell.setCheevosUser(result.user)
                        if (shell.setupValidationCurrent(ticket)) {
                            if (saved) shell.closeConnect() else shell.showConnectNote(CheevosCopy.unreachable)
                        }
                    }
                }
                // Once now, for every emulator that's closed. The rest sign in before their next launch.
                if (token != null) for (pkg in packages()) apply(pkg)
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) { shell.finishSetupValidation(ticket) }
            }
        }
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
        val current = token ?: return
        val user = withContext(Dispatchers.Main.immediate) { app.shell.model.cheevosUser } ?: return
        if (pkg !in packages()) return
        show(pkg, app.deviceControl.cheevos("cheevos.apply", pkg, user, current))
    }

    suspend fun refresh(pkg: String) {
        if (pkg !in packages()) return
        show(pkg, app.deviceControl.cheevos("cheevos.status", pkg))
    }

    private suspend fun show(pkg: String, reply: app.foldcade.language.DeviceReply?): CheevosStatus? {
        // A refused write, such as a running emulator, says nothing new about its sign-in.
        val status = reply?.takeIf { it.ok }?.let { parseCheevosStatus(it.values) } ?: return null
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
     * Forgets the sign-in. [everywhere] first puts back each emulator Foldcade signed in. One still open
     * stops it all, with a note, so a sign-out never leaves an emulator Foldcade can no longer sign out.
     */
    fun signOut(everywhere: Boolean, screen: HostScreen) {
        app.scope.launch {
            if (everywhere) {
                val signed = packages().mapNotNull { pkg ->
                    show(pkg, app.deviceControl.cheevos("cheevos.status", pkg))?.takeIf { it.canRestore }?.let { pkg to it }
                }
                val open = signed.filter { it.second.running }.map { CHEEVOS_EMULATORS[it.first] ?: it.first }.distinct()
                if (open.isNotEmpty()) {
                    withContext(Dispatchers.Main.immediate) { app.shell.showDialog(cheevosCloseFirstNotice(screen, open)) }
                    return@launch
                }
                val stuck = signed.filter { (pkg, _) ->
                    val reply = app.deviceControl.cheevos("cheevos.restore", pkg)
                    show(pkg, reply)?.canRestore != false || reply?.ok != true
                }.map { CHEEVOS_EMULATORS[it.first] ?: it.first }.distinct()
                if (stuck.isNotEmpty()) {
                    withContext(Dispatchers.Main.immediate) { app.shell.showDialog(cheevosCloseFirstNotice(screen, stuck)) }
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
                if (forgotten) token = null
                withContext(Dispatchers.Main.immediate) { if (forgotten) app.shell.setCheevosUser(null) }
            }
        }
    }

    private companion object {
        /** RomM's username is only a hint: the form never waits long for it. */
        const val ROMM_HINT_MS = 5_000L
    }
}
