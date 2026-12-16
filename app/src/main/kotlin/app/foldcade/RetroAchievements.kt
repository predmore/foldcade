package app.foldcade

import app.foldcade.language.validCheevosToken
import app.foldcade.language.validCheevosUser
import app.foldcade.net.PublicHttps
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** Where Foldcade keeps its RetroAchievements sign-in. The token only, never a password. */
object CheevosCredentials {
    const val ID = "retroachievements"
    const val USER = "user"
    const val TOKEN = "token"
}

/** What `login2` said. */
sealed interface CheevosLoginResult {
    /** [user] as RetroAchievements spells it, and the connect token emulators sign in with. Never printed. */
    class SignedIn(val user: String, val token: String) : CheevosLoginResult {
        override fun toString() = "SignedIn(user=$user)"
    }

    /** Wrong username or password. */
    data object Refused : CheevosLoginResult

    /** The account must verify its email before RetroAchievements lets it sign in. */
    data object Unverified : CheevosLoginResult

    /** No answer, or one Foldcade can't read. */
    data object Unreachable : CheevosLoginResult
}

/**
 * RetroAchievements' own sign-in, `dorequest.php?r=login2`, as the emulators use it. The username and
 * password go in a POST body over HTTPS to retroachievements.org only, with no redirects. Neither is kept.
 * See [LoginAction](https://github.com/RetroAchievements/RAWeb/blob/master/app/Connect/Actions/LoginAction.php).
 */
internal class RetroAchievementsLogin(
    private val userAgent: String,
    private val http: PublicHttps = PublicHttps(setOf(HOST), followRedirects = false),
) {
    suspend fun login(user: String, password: String): CheevosLoginResult {
        if (!validCheevosUser(user) || password.isEmpty()) return CheevosLoginResult.Refused
        val response = try {
            http.postForm(URL, mapOf("r" to "login2", "u" to user, "p" to password),
                headers = mapOf("User-Agent" to userAgent), maxBytes = MAX_BYTES)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return CheevosLoginResult.Unreachable
        }
        return parseLogin2(response.status, response.body.decodeToString())
    }

    companion object {
        const val HOST = "retroachievements.org"
        const val URL = "https://retroachievements.org/dorequest.php"
        private const val MAX_BYTES = 64 * 1024
    }
}

/** Only a success with a well-formed username and token signs in. Anything unexpected is unreachable. */
internal fun parseLogin2(status: Int, body: String): CheevosLoginResult {
    val json = try {
        Json.parseToJsonElement(body) as? JsonObject
    } catch (_: Exception) {
        null
    } ?: return CheevosLoginResult.Unreachable
    fun text(key: String) = (json[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    if ((json["Success"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull == true && status == 200) {
        val user = text("User")
        val token = text("Token")
        return if (user != null && token != null && validCheevosUser(user) && validCheevosToken(token))
            CheevosLoginResult.SignedIn(user, token) else CheevosLoginResult.Unreachable
    }
    return when {
        text("Code") == "invalid_credentials" -> CheevosLoginResult.Refused
        text("Code") == "access_denied" || status == 403 -> CheevosLoginResult.Unverified
        status == 401 -> CheevosLoginResult.Refused
        else -> CheevosLoginResult.Unreachable
    }
}
