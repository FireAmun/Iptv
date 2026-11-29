package com.fireamun.iptv.prototype

import com.fireamun.iptv.core.data.ImportFailure
import com.fireamun.iptv.core.data.XtreamConnection
import com.fireamun.iptv.core.model.AccountState
import com.fireamun.iptv.core.model.ImportError
import com.fireamun.iptv.core.model.ProviderAccount
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AccountCheckerTest {
    private val server = XtreamConnection.create("https://provider.invalid/", "fixture-user", "fixture-password")!!

    @Test fun showingSettingsAsksNothingAndAResultStaysWithItsPlaylist() = runTest {
        var asked = 0
        val checker = AccountChecker(backgroundScope, { asked++; ProviderAccount(AccountState.ACTIVE, maxConnections = 2) }, clock = { 42L })
        checker.show("a")
        runCurrent()
        assertEquals("Opening Settings sends nothing", 0, asked)
        assertEquals("a", checker.state.value.sourceId); assertNull(checker.state.value.checkedAtMs)

        checker.check("a", server)
        assertTrue(checker.state.value.checking)
        runCurrent()
        assertEquals(1, asked)
        assertEquals(2, checker.state.value.account?.maxConnections); assertEquals(42L, checker.state.value.checkedAtMs)

        checker.show("b"); runCurrent()
        assertNull("Another playlist never shows this one's details", checker.state.value.account)
        checker.show("a"); runCurrent()
        assertEquals(2, checker.state.value.account?.maxConnections)
        assertEquals("Coming back shows the earlier answer without asking again", 1, asked)
    }

    @Test fun refusedAndUnreachableAreToldApart() = runTest {
        var failure: Exception = ImportFailure(ImportError.AUTH_FAILED)
        val checker = AccountChecker(backgroundScope, { throw failure })
        checker.show("a"); checker.check("a", server); runCurrent()
        assertTrue(checker.state.value.refused); assertFalse(checker.state.value.failed)
        failure = ImportFailure(ImportError.NETWORK)
        checker.check("a", server); runCurrent()
        assertFalse(checker.state.value.refused); assertTrue(checker.state.value.failed)
        failure = IllegalStateException("unexpected")
        checker.check("a", server); runCurrent()
        assertTrue(checker.state.value.failed)
    }

    @Test fun switchingPlaylistsMidCheckDropsTheOldAnswer() = runTest {
        val answer = CompletableDeferred<ProviderAccount>()
        val checker = AccountChecker(backgroundScope, { answer.await() })
        checker.show("a"); checker.check("a", server); runCurrent()
        checker.show("b"); runCurrent()
        answer.complete(ProviderAccount(AccountState.EXPIRED)); runCurrent()
        assertEquals("b", checker.state.value.sourceId)
        assertNull(checker.state.value.account); assertFalse(checker.state.value.checking)
        checker.show("a"); runCurrent()
        assertNull("A cancelled check leaves nothing behind", checker.state.value.account)
    }
}
