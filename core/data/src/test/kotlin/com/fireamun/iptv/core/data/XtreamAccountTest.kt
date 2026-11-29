package com.fireamun.iptv.core.data

import com.fireamun.iptv.core.model.AccountState
import com.fireamun.iptv.core.model.ImportError
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class XtreamAccountTest {
    private fun parse(json: String) = XtreamJson(ParserLimits()).account(json.byteInputStream()) {}

    @Test fun activeAccountWithExpiryAndConnections() {
        val account = parse("""{"user_info":{"auth":1,"status":"Active","exp_date":"4102444800","is_trial":"0","active_cons":"1","max_connections":"2","password":"private"}}""")
        assertEquals(AccountState.ACTIVE, account.state)
        assertEquals(4_102_444_800_000L, account.expiresAtMs)
        assertEquals(1, account.activeConnections); assertEquals(2, account.maxConnections)
        assertFalse(account.trial)
    }

    @Test fun expiredDisabledTrialAndMissingValuesAreReportedNotThrown() {
        assertEquals(AccountState.EXPIRED, parse("""{"user_info":{"auth":"1","status":"Expired"}}""").state)
        assertEquals("A past date means expired even if the status says otherwise",
            AccountState.EXPIRED, parse("""{"user_info":{"auth":"1","status":"Active","exp_date":"1000"}}""").state)
        assertEquals(AccountState.DISABLED, parse("""{"user_info":{"auth":"1","status":"Banned"}}""").state)
        val loose = parse("""{"user_info":{"auth":"1","exp_date":null,"is_trial":"1","active_cons":"x","max_connections":-3}}""")
        assertEquals(AccountState.ACTIVE, loose.state)
        assertTrue(loose.trial)
        assertNull(loose.expiresAtMs); assertNull(loose.activeConnections); assertNull(loose.maxConnections)
    }

    @Test fun refusedLoginIsAnError() {
        val failure = assertThrows(ImportFailure::class.java) { parse("""{"user_info":{"auth":0}}""") }
        assertEquals(ImportError.AUTH_FAILED, failure.code)
    }

    @Test fun loaderAsksOnlyForTheAccount() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse(body = """{"user_info":{"auth":"1","status":"Active","max_connections":"3","active_cons":"0"}}"""))
            server.start()
            val account = XtreamLoader().account(XtreamConnection.create(server.url("/").toString(), "fixture-user", "fixture-password")!!)
            assertEquals(3, account.maxConnections)
            assertEquals(1, server.requestCount)
            assertNull("No catalogue action is requested", server.takeRequest().url.queryParameter("action"))
        }
    }
}
