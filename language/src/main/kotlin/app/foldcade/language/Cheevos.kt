package app.foldcade.language

/**
 * RetroAchievements, signed in once in Foldcade and handed to the emulators by Foldcade Thor (0.16.0,
 * `cheevos.*`). Foldcade keeps the token RetroAchievements returns, never the password. An emulator
 * already signed in to another account is left as it is. Signing out of Foldcade leaves the emulators signed in.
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
 */
data class CheevosStatus(
    val state: CheevosState,
    val user: String? = null,
)

/** A `cheevos.*` reply, or null when it isn't one. */
fun parseCheevosStatus(values: Map<String, Any?>): CheevosStatus? {
    if (values["ok"] != true) return null
    val state = CheevosState.fromId(values["state"] as? String) ?: return null
    val named = values["user"] as? String
    val user = named?.takeIf(::validCheevosUser)
    if (named != null && user == null || state == CheevosState.SignedIn && user == null) return null
    return CheevosStatus(state, user)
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
    const val typeIt = "Your RetroAchievements account"
    const val username = "Username"
    const val password = "Password"
    const val signIn = "Sign in"
    const val signingIn = "Signing in…"
    const val refused = "Wrong username or password."
    const val unverified = "Verify your email on RetroAchievements first."
    const val unreachable = "Couldn’t reach RetroAchievements. Try again."
    const val help = "Foldcade keeps a sign-in token, never your password, and signs in RetroArch, PPSSPP, Dolphin, " +
        "Flycast and ARMSX2. Hardcore mode, on by default in RetroArch, PPSSPP and Dolphin, turns off save states. " +
        "Foldcade leaves it as each emulator has it."

    // Sign out. Only Foldcade forgets: each emulator has its own sign-out.
    const val signOutTitle = "Sign out of RetroAchievements?"
    const val signOutBody = "Foldcade forgets your sign-in. Your emulators stay signed in. Sign out inside each one if you want to."
    const val staySignedIn = "Stay signed in"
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
    buttons = listOf(DialogButton.SignOut, DialogButton.StaySignedIn),
    index = 1,
    safeIndex = 1,
    screen = screen,
)
