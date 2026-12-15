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

/**
 * One emulator's sign-in, as Foldcade Thor read it. [state] is [CheevosState.SignedIn] only with a token.
 * [user] is the name the emulator holds, even signed out (PPSSPP keeps it), and never a token.
 * [signedInByFoldcade] and [canRestore] are for the account Foldcade asked as.
 */
data class CheevosStatus(
    val state: CheevosState,
    val user: String? = null,
    val running: Boolean = false,
    val canRestore: Boolean = false,
    val signedInByFoldcade: Boolean = false,
)

/** A `cheevos.*` reply, or null when it isn't one. */
fun parseCheevosStatus(values: Map<String, Any?>): CheevosStatus? {
    if (values["ok"] != true) return null
    val state = CheevosState.fromId(values["state"] as? String) ?: return null
    val named = values["user"] as? String
    val user = named?.takeIf(::validCheevosUser)
    if (named != null && user == null || state == CheevosState.SignedIn && user == null) return null
    return CheevosStatus(state, user, values["running"] == true, values["canRestore"] == true, values["signedInByFoldcade"] == true)
}

/**
 * What Sign out everywhere must do first, from each emulator's status (null where the call failed).
 * Foldcade forgets the sign-in only once every emulator it signed in can be signed out.
 */
data class CheevosSignOutPlan(
    /** Couldn't read, or can't sign out, an emulator Foldcade may have signed in. */
    val failed: List<String>,
    /** Signed in by Foldcade and open. */
    val open: List<String>,
    /** Signed in by Foldcade, closed, and ready to sign out. */
    val restore: List<String>,
)

fun cheevosSignOutPlan(statuses: Map<String, CheevosStatus?>): CheevosSignOutPlan {
    // A failed read can't say whether Foldcade signed it in. One Foldcade did, but can no longer read, stays signed in.
    val failed = statuses.filter { (_, status) -> status == null || status.signedInByFoldcade && status.state == CheevosState.Unknown }.keys
    val ours = statuses.filter { (pkg, status) -> pkg !in failed && status!!.canRestore }
    return CheevosSignOutPlan(
        failed = failed.toList(),
        open = ours.filter { it.value!!.running }.keys.toList(),
        restore = ours.filter { !it.value!!.running }.keys.toList(),
    )
}

/** "A", "A and B", "A, B and C": each emulator once, by name. */
fun cheevosNames(packages: List<String>): String {
    val names = packages.map { CHEEVOS_EMULATORS[it] ?: it }.distinct()
    return if (names.size <= 1) names.joinToString() else names.dropLast(1).joinToString(", ") + " and " + names.last()
}

/** RetroAchievements usernames: 2 to 20 letters and digits. */
fun validCheevosUser(user: String): Boolean = CHEEVOS_USER.matches(user)

/** The connect token RetroAchievements hands out: 16 letters and digits today, never more than 31. */
fun validCheevosToken(token: String): Boolean = CHEEVOS_TOKEN.matches(token)

private val CHEEVOS_USER = Regex("[A-Za-z0-9]{2,20}")
private val CHEEVOS_TOKEN = Regex("[A-Za-z0-9]{16,31}")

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
    /** Another account in the emulator: named against Foldcade's when Foldcade has one. */
    fun otherAccount(user: String, foldcadeUser: String?) =
        if (foldcadeUser == null) signedIn(user) else "Signed in as $user, not $foldcadeUser"
    const val nextPlay = "Signs in when you next play"
    const val firstStart = "Signs in after you open it once"
    fun signInThere(emulator: String) = "Sign in inside $emulator"

    // The connect form. It's typed here only: a password never crosses the Wi-Fi to a phone page.
    const val lead = "One sign-in for your emulators"
    const val typeIt = "Type your sign-in"
    const val username = "Username"
    const val password = "Password"
    const val signIn = "Sign in"
    const val signingIn = "Signing in…"
    const val refused = "Wrong username or password."
    const val unverified = "Verify your email on RetroAchievements first."
    const val unreachable = "Couldn’t reach RetroAchievements. Try again."
    const val help = "Foldcade keeps a sign-in token, never your password, and signs in RetroArch, PPSSPP, Dolphin, " +
        "Flycast and ARMSX2. Hardcore mode stays as each has it. It’s on by default in RetroArch, PPSSPP and Dolphin, " +
        "and turns off save states."

    // Sign out.
    const val signOutTitle = "Sign out of RetroAchievements?"
    const val signOutBody = "Foldcade forgets your sign-in. Sign out everywhere also signs out the emulators Foldcade signed in."
    const val signOutEverywhere = "Sign out everywhere"
    // "Sign out of Foldcade only" wraps the three buttons onto two lines on the bottom screen.
    const val signOutHere = "Just Foldcade"
    const val staySignedIn = "Stay signed in"
    fun closeFirstTitle(packages: List<String>) = "Close ${cheevosNames(packages)} first"
    const val closeFirstBody = "Foldcade can’t sign out an emulator while it’s open. You’re still signed in."
    fun couldNotTitle(packages: List<String>) = "Couldn’t sign out ${cheevosNames(packages)}"
    const val stillSignedIn = "You’re still signed in."
}

/** Settings › Library's row. */
fun cheevosValue(model: PickerModel): String =
    model.cheevosUser?.let(CheevosCopy::signedIn) ?: CheevosCopy.notSignedIn

/** An emulator page's row, from the emulator's own sign-in and Foldcade's. */
fun cheevosEmulatorValue(status: CheevosStatus?, foldcadeUser: String?, emulator: String): String {
    // The same account in another case is still this one, named as Foldcade spells it.
    val same = foldcadeUser != null && status?.user.equals(foldcadeUser, ignoreCase = true)
    return when (status?.state) {
        CheevosState.SignedIn -> if (same) CheevosCopy.signedIn(foldcadeUser!!) else CheevosCopy.otherAccount(status.user.orEmpty(), foldcadeUser)
        // Signed out, though the emulator may keep its name. Another name is never replaced: that's done inside it.
        CheevosState.SignedOut -> when {
            foldcadeUser == null -> CheevosCopy.notSignedIn
            status.user == null || same -> CheevosCopy.nextPlay
            else -> CheevosCopy.signInThere(emulator)
        }
        CheevosState.Missing -> if (foldcadeUser != null) CheevosCopy.firstStart else CheevosCopy.notSignedIn
        CheevosState.Unknown -> CheevosCopy.signInThere(emulator)
        // Not read yet: nothing to claim.
        null -> ""
    }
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

/** Sign out everywhere stopped: [packages] are open, and Foldcade kept the sign-in. */
fun cheevosCloseFirstNotice(screen: HostScreen, packages: List<String>): DialogState =
    cheevosNotice(screen, CheevosCopy.closeFirstTitle(packages), CheevosCopy.closeFirstBody)

/** Sign out everywhere stopped: [packages] couldn't be read or signed out while closed. Foldcade kept the sign-in. */
fun cheevosCouldNotNotice(screen: HostScreen, packages: List<String>): DialogState =
    cheevosNotice(screen, CheevosCopy.couldNotTitle(packages), CheevosCopy.stillSignedIn)

private fun cheevosNotice(screen: HostScreen, title: String, body: String) = DialogState(
    kind = DialogKind.CheevosSignOut,
    title = title,
    body = body,
    buttons = listOf(DialogButton.Ok),
    index = 0,
    safeIndex = 0,
    screen = screen,
)
