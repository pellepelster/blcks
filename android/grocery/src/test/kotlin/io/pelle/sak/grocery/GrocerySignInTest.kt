package io.pelle.sak.grocery

import io.ktor.http.HttpStatusCode
import io.pelle.sak.core.SakModel
import io.pelle.sak.core.Screen
import io.pelle.sak.core.session.MemorySessionStore
import io.pelle.sak.testing.FakeBackend
import io.pelle.sak.testing.answerOn
import io.pelle.sak.testing.english
import io.pelle.sak.testing.page
import io.pelle.sak.testing.sakSetup
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// the sign-in to a node of blcks: its address, the address of the user, the code of the mail
@OptIn(ExperimentalCoroutinesApi::class)
class GrocerySignInTest {
    private val complete = "POST /login/email/complete"

    private val backend =
        FakeBackend().apply {
            answers["GET /logins"] = HttpStatusCode.OK to LOGINS
            answers["GET /grocery/lists"] = HttpStatusCode.OK to page(list(1, "Default"))
            answers[complete] = HttpStatusCode.OK to """{"type":"form","message":"…","fields":[],"state":"s1"}"""
            answers["POST /session/app"] = HttpStatusCode.OK to """{"token":"app-token","expires_in_seconds":null}"""
        }

    private val store = MemorySessionStore()

    private fun TestScope.model(): GroceryModel {
        backend.answerOn(this)
        return GroceryModel(sakSetup(store, updater = null), backend::api).also { it.start() }
    }

    private fun GroceryModel.signIn() = screen.value as Screen.SignIn

    private fun TestScope.codeSent(): GroceryModel {
        val model = model()
        advanceUntilIdle()
        model.connect("api.example.org")
        advanceUntilIdle()
        model.requestCode(" anna@example.org ")
        advanceUntilIdle()
        assertEquals("anna@example.org", model.signIn().linkSentTo)
        assertTrue(backend.requests.contains("""$complete {"address":"anna@example.org"}"""))
        return model
    }

    @Test
    fun `the code of the mail starts a session of the app that does not expire (SECURITY-1)`() =
        runTest {
            val model = codeSent()
            backend.answers[complete] = HttpStatusCode.OK to """{"token":"login-token","expires_in_seconds":28800}"""
            model.signInWithCode(" abcd-2345 ")
            advanceUntilIdle()

            assertEquals("anna@example.org", (model.screen.value as ListsScreen).user)
            assertTrue(backend.requests.contains("""$complete {"state":"s1","code":"abcd-2345"}"""))
            assertEquals("login-token", backend.tokens["/session/app"])
            assertEquals("app-token", backend.tokens["/grocery/lists"])
            val stored = store.load()
            assertEquals("https://api.example.org/v1", stored.apiUrl)
            assertEquals("app-token", stored.token)
            assertEquals(SakModel.NEVER, stored.expiresAt)

            // the next start needs no sign-in, a sign-out only forgets the token
            val next = model()
            advanceUntilIdle()
            assertTrue(next.screen.value is ListsScreen)
            next.signOut()
            advanceUntilIdle()
            assertNull(store.load().token)
            assertFalse(next.signIn().busy)
        }

    @Test
    fun `a wrong code can be corrected, too many are told, another address starts again`() =
        runTest {
            val model = codeSent()
            backend.answers[complete] = HttpStatusCode.Unauthorized to ""
            model.signInWithCode("0000-0000")
            advanceUntilIdle()
            assertEquals("The code is wrong or no longer valid.", model.signIn().error.english())
            assertEquals("s1", model.signIn().codeState)

            backend.answers[complete] = HttpStatusCode.TooManyRequests to ""
            model.signInWithCode("0000-0000")
            advanceUntilIdle()
            assertEquals("Too many attempts, please try again later.", model.signIn().error.english())
            assertNull(store.load().token)

            // nothing to send
            val asked = backend.requests.size
            model.signInWithCode("  ")
            model.otherAddress()
            assertNull(model.signIn().linkSentTo)
            assertNull(model.signIn().codeState)
            model.signInWithCode("0000-0000")
            advanceUntilIdle()
            assertEquals(asked, backend.requests.size)
        }

    @Test
    fun `without the session of an app nobody is signed in`() =
        runTest {
            val model = codeSent()
            backend.answers[complete] = HttpStatusCode.OK to """{"token":"login-token","expires_in_seconds":28800}"""
            backend.answers["POST /session/app"] = HttpStatusCode.ServiceUnavailable to ""
            model.signInWithCode("abcd-2345")
            advanceUntilIdle()
            assertEquals("The code could not be checked.", model.signIn().error.english())
            assertNull(store.load().token)
        }

    @Test
    fun `an address without a node, or without the login by mail, is refused`() =
        runTest {
            val model = model()
            advanceUntilIdle()
            backend.answers["GET /logins"] = HttpStatusCode.OK to """[{"id":"admin-token","path":"login/admin-token","name":"admin token"}]"""
            model.connect("api.example.org")
            advanceUntilIdle()
            assertEquals("Nobody can sign in by e-mail here.", (model.screen.value as Screen.Deployment).error.english())

            backend.answers["GET /logins"] = HttpStatusCode.NotFound to ""
            model.connect("api.example.org")
            advanceUntilIdle()
            assertEquals("No blcks server answers at this address.", (model.screen.value as Screen.Deployment).error.english())
            assertNull(store.load().apiUrl)
        }

    private val link = "https://api.example.org/apps/connect#token=c0de&user=anna%2Bx%40example.org"

    private fun TestScope.scanned(text: String): GroceryModel {
        val model = model()
        advanceUntilIdle()
        model.qr.open()
        model.qr.scanned(text)
        advanceUntilIdle()
        return model
    }

    @Test
    fun `the QR code of the web app signs in once the user confirmed it (SECURITY-1)`() =
        runTest {
            backend.answers["POST /logins/app"] = HttpStatusCode.OK to """{"token":"app-token","expires_in_seconds":null}"""
            backend.answers["GET /session"] = HttpStatusCode.OK to """{"name":"anna@example.org","role":"user","shared":false}"""
            val model = scanned(link)
            val confirm = model.qr.scan.value!!.confirm!!
            assertEquals("https://api.example.org" to "anna+x@example.org", confirm.to to confirm.signsInAs)
            assertTrue(backend.requests.isEmpty())
            model.qr.confirm()
            advanceUntilIdle()

            assertTrue(backend.requests.contains("""POST /logins/app {"code":"c0de"}"""))
            assertEquals("app-token", backend.tokens["/session"])
            // what the node says counts, not the link
            assertEquals("anna@example.org", (model.screen.value as ListsScreen).user)
            assertNull(model.qr.scan.value)
            val stored = store.load()
            assertEquals("app-token", stored.token)
            assertEquals(SakModel.NEVER, stored.expiresAt)
        }

    @Test
    fun `a used QR code and other codes sign nobody in`() =
        runTest {
            backend.answers["POST /logins/app"] = HttpStatusCode.Unauthorized to ""
            val model = scanned(link)
            model.qr.confirm()
            advanceUntilIdle()
            assertEquals("The QR code is invalid, expired or was already used. Show a new one in the web app.", model.qr.scan.value!!.error.english())
            assertNull(store.load().token)

            for (other in listOf(
                "https://api.example.org/connect#token=c0de&user=anna%40example.org",
                "https://api.example.org/apps/connect#token=c0de",
                "https://api.example.org/apps/connect#user=anna%40example.org",
                "https://api.example.org/apps/connect#token=c0de&token=c0de&user=anna%40example.org",
                "https://api.example.org/apps/connect#token=c0de&user=anna%40example.org%0Aevil",
                "http://api.example.org/apps/connect#token=c0de&user=anna%40example.org",
            )) {
                model.qr.scanAgain()
                model.qr.scanned(other)
                advanceUntilIdle()
                assertNull(other, model.qr.scan.value!!.confirm)
                assertTrue(other, model.qr.scan.value!!.error.english()!!.startsWith("This is not a QR code of blcks."))
            }
        }
}
