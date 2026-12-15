package app.foldcade

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `login2` replies, as RAWeb's LoginAction writes them. Only a clean success signs in. */
class RetroAchievementsLoginTest {
    @Test
    fun aSuccessKeepsTheSpelledUsernameAndToken() {
        val body = """{"Success":true,"User":"Player1","AvatarUrl":"https://media.retroachievements.org/UserPic/Player1.png",""" +
            """"AvatarUpdatedAt":0,"Token":"AbCdEfGh12345678","Score":10,"SoftcoreScore":2,"Messages":0,"Permissions":1,"AccountType":"Registered"}"""
        val result = parseLogin2(200, body)
        assertTrue(result is CheevosLoginResult.SignedIn)
        result as CheevosLoginResult.SignedIn
        assertEquals("Player1", result.user)
        assertEquals("AbCdEfGh12345678", result.token)
        assertFalse(result.toString().contains("AbCdEfGh12345678"))
    }

    @Test
    fun refusalsAndAnythingOddNeverSignIn() {
        assertEquals(CheevosLoginResult.Refused, parseLogin2(401,
            """{"Success":false,"Status":401,"Code":"invalid_credentials","Error":"Invalid user/password combination. Please try again."}"""))
        assertEquals(CheevosLoginResult.Unverified, parseLogin2(403,
            """{"Success":false,"Status":403,"Code":"access_denied","Error":"Access denied. Please verify your email address."}"""))
        // A token Foldcade can't hand to every emulator, or a name that isn't one, is unreadable.
        assertEquals(CheevosLoginResult.Unreachable, parseLogin2(200, """{"Success":true,"User":"Player1","Token":"short"}"""))
        assertEquals(CheevosLoginResult.Unreachable, parseLogin2(200, """{"Success":true,"User":"a b","Token":"AbCdEfGh12345678"}"""))
        assertEquals(CheevosLoginResult.Unreachable, parseLogin2(200, """{"Success":"true","User":"Player1","Token":"AbCdEfGh12345678"}"""))
        assertEquals(CheevosLoginResult.Unreachable, parseLogin2(500, "<html>Server Error</html>"))
        assertEquals(CheevosLoginResult.Unreachable, parseLogin2(429, """{"Success":false,"Error":"Too many attempts"}"""))
        assertEquals(CheevosLoginResult.Refused, parseLogin2(401, """{"Success":false}"""))
    }
}
