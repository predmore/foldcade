package app.foldcade.language

/**
 * RetroAchievements, signed in once in Foldcade and handed to the emulators by Foldcade Thor (0.16.0,
 * `cheevos.*`). Foldcade keeps the token RetroAchievements returns, never the password. An emulator
 * already signed in to another account is left as it is.
 */
enum class CheevosState(val id: String) {
    SignedOut("signedOut"),
    SignedIn("signedIn"),
    /** The emulator hasn't written its settings yet: it signs in after its first start. */
    Missing("missing"),
    /** Settings Foldcade doesn't edit, such as a custom folder. */
    Unknown("unknown"),
    ;

    companion object {
        fun fromId(id: String?): CheevosState? = entries.firstOrNull { it.id == id }
    }
}

/** One emulator's sign-in, as Foldcade Thor read it. [user] is the emulator's own account, never a token. */
data class CheevosStatus(
    val state: CheevosState,
    val user: String? = null,
    val running: Boolean = false,
    val canRestore: Boolean = false,
)

/** A `cheevos.*` reply, or null when it isn't one. */
fun parseCheevosStatus(values: Map<String, Any?>): CheevosStatus? {
    if (values["ok"] != true) return null
    val state = CheevosState.fromId(values["state"] as? String) ?: return null
    val user = (values["user"] as? String)?.takeIf { state == CheevosState.SignedIn && validCheevosUser(it) }
    if (state == CheevosState.SignedIn && user == null) return null
    return CheevosStatus(state, user, values["running"] == true, values["canRestore"] == true)
}

/** RetroAchievements usernames: 2 to 20 letters and digits. */
fun validCheevosUser(user: String): Boolean = CHEEVOS_USER.matches(user)

/** The connect token RetroAchievements hands out: 16 letters and digits today, never more than 31. */
fun validCheevosToken(token: String): Boolean = CHEEVOS_TOKEN.matches(token)

private val CHEEVOS_USER = Regex("[A-Za-z0-9]{2,20}")
private val CHEEVOS_TOKEN = Regex("[A-Za-z0-9]{16,31}")

/** What the phone sent. Never printed. */
class CheevosLogin(val user: String, val password: String) {
    override fun toString(): String = "CheevosLogin(user=$user)"
}

/** The phone's form body, or null when it holds nothing usable. The password is taken as typed. */
fun readCheevosLogin(fields: Map<String, String>?): CheevosLogin? {
    val user = fields?.get("user")?.trim() ?: return null
    val password = fields["password"] ?: return null
    if (!validCheevosUser(user) || password.isEmpty() || password.length > 256 || password.any { it.isISOControl() }) return null
    return CheevosLogin(user, password)
}

/** Each supported emulator's name, by package. Foldcade Thor decides which are installed and signable. */
val CHEEVOS_EMULATORS: Map<String, String> = mapOf(
    "com.retroarch.aarch64" to "RetroArch",
    "com.retroarch" to "RetroArch",
    "com.retroarch.ra32" to "RetroArch",
    "org.ppsspp.ppsspp" to "PPSSPP",
    "org.dolphinemu.dolphinemu" to "Dolphin",
    "com.flycast.emulator" to "Flycast",
    "com.armsx2" to "ARMSX2",
    "com.armsx2.nightly" to "ARMSX2",
)

/** The emulators Foldcade can sign in on this device, from the granted plugin. */
fun PickerModel.cheevosPackages(): Set<String> =
    device?.takeIf { it.has(DeviceCapability.Cheevos) }?.cheevosPackages.orEmpty()

object CheevosCopy {
    const val title = "RetroAchievements"
    fun signedIn(user: String) = "Signed in as $user"
    const val notSignedIn = "Not signed in"
    fun otherAccount(user: String, emulator: String) = "Signed in as $user in $emulator"
    const val nextPlay = "Signs in when you next play"
    const val firstStart = "Signs in after its first start"
    fun signInThere(emulator: String) = "Sign in from $emulator"

    // The connect form.
    const val scan = "Scan on this Wi-Fi to sign in"
    const val phoneHere = "Sign in on your phone"
    const val sent = "Signing in…"
    const val offline = "Join Wi-Fi to use your phone, or type here"
    const val username = "Username"
    const val password = "Password"
    const val signIn = "Sign in"
    const val signingIn = "Signing in…"
    const val refused = "Wrong username or password."
    const val unverified = "Verify your email on RetroAchievements first."
    const val unreachable = "Couldn’t reach RetroAchievements. Try again."
    const val help = "Foldcade keeps a sign-in token, never your password, and signs in RetroArch, PPSSPP, Dolphin, Flycast and ARMSX2. Each keeps its own hardcore setting."

    // The phone's page.
    const val pageTitle = "RetroAchievements for Foldcade"
    const val pageHeading = "Sign in to RetroAchievements"
    const val pageHint = "Foldcade keeps a sign-in token, never your password."
    const val pageSent = "Sent. Foldcade is signing in."

    // Sign out.
    const val signOutTitle = "Sign out of RetroAchievements?"
    const val signOutBody = "Foldcade forgets your sign-in. Sign out everywhere also signs out the emulators Foldcade signed in."
    const val signOutEverywhere = "Sign out everywhere"
    const val signOutHere = "Only Foldcade"
    const val staySignedIn = "Stay signed in"
    fun closeFirstTitle(names: List<String>) = "Close ${names.joinToString(" and ")} first"
    const val closeFirstBody = "Foldcade can’t sign out an emulator while it’s open. You’re still signed in."
}

/** Settings › Library's row. */
fun cheevosValue(model: PickerModel): String =
    model.cheevosUser?.let(CheevosCopy::signedIn) ?: CheevosCopy.notSignedIn

/** An emulator page's row, from the emulator's own sign-in and Foldcade's. */
fun cheevosEmulatorValue(status: CheevosStatus?, foldcadeUser: String?, emulator: String): String = when (status?.state) {
    // The same account in another case is still this one, named as Foldcade spells it.
    CheevosState.SignedIn -> if (foldcadeUser != null && status.user.equals(foldcadeUser, ignoreCase = true)) CheevosCopy.signedIn(foldcadeUser)
        else if (foldcadeUser == null && status.canRestore) CheevosCopy.signedIn(status.user.orEmpty())
        else CheevosCopy.otherAccount(status.user.orEmpty(), emulator)
    CheevosState.SignedOut -> if (foldcadeUser != null) CheevosCopy.nextPlay else CheevosCopy.notSignedIn
    CheevosState.Missing -> if (foldcadeUser != null) CheevosCopy.firstStart else CheevosCopy.notSignedIn
    CheevosState.Unknown -> CheevosCopy.signInThere(emulator)
    // Not read yet: nothing to claim.
    null -> ""
}

/** The line under the phone's QR code. */
fun cheevosDropLine(drop: KeyDrop?): String = when (drop) {
    null -> KeyDropCopy.opening
    KeyDrop.Offline -> CheevosCopy.offline
    is KeyDrop.Open -> if (drop.phoneHere) CheevosCopy.phoneHere else CheevosCopy.scan
    KeyDrop.Sent -> CheevosCopy.sent
}

/** The phone's page: username, prefilled when RomM or an earlier sign-in knows it, and password. No scripts. */
object CheevosPhonePage {
    fun form(action: String, colors: KeyDropPage.Colors, user: String?): String = KeyDropPage.page(colors, """
        <h1>${CheevosCopy.pageHeading}</h1>
        <form method="post" action="${KeyDropPage.escape(action)}">
          <label for="user">${CheevosCopy.username}</label>
          <input id="user" name="user" value="${KeyDropPage.escape(user?.takeIf(::validCheevosUser).orEmpty())}" required maxlength="20"
                 autocomplete="username" autocapitalize="off" autocorrect="off" spellcheck="false">
          <label for="password">${CheevosCopy.password}</label>
          <input id="password" name="password" type="password" required maxlength="256" autocomplete="current-password">
          <button type="submit">${CheevosCopy.signIn}</button>
        </form>
        <p>${CheevosCopy.pageHint}</p>
    """, CheevosCopy.pageTitle)

    fun done(received: Boolean, colors: KeyDropPage.Colors): String = KeyDropPage.page(colors,
        "<h1>${if (received) CheevosCopy.pageSent else KeyDropCopy.pageEmpty}</h1>", CheevosCopy.pageTitle)
}

/** Sign out opens on Stay signed in, and Back stays too. */
fun cheevosSignOutPrompt(screen: HostScreen): DialogState = DialogState(
    kind = DialogKind.CheevosSignOut,
    title = CheevosCopy.signOutTitle,
    body = CheevosCopy.signOutBody,
    buttons = listOf(DialogButton.SignOutEverywhere, DialogButton.SignOutHere, DialogButton.StaySignedIn),
    index = 2,
    safeIndex = 2,
    screen = screen,
)

/** Sign out everywhere stopped: [names] are open, and Foldcade kept the sign-in. */
fun cheevosCloseFirstNotice(screen: HostScreen, names: List<String>): DialogState = DialogState(
    kind = DialogKind.CheevosSignOut,
    title = CheevosCopy.closeFirstTitle(names),
    body = CheevosCopy.closeFirstBody,
    buttons = listOf(DialogButton.Ok),
    index = 0,
    safeIndex = 0,
    screen = screen,
)
