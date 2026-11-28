package com.fireamun.iptv.prototype

import android.view.View
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The library shows each playlist, tab and level as its own page. When a new page reused the old page's nodes, the
 * list reused its focused row too: resetting that row cleared its focus, the view gave focus straight back to the
 * same row, and the rest of the reset cancelled the bring-into-view that focus had just launched. Compose's test
 * clock still ran it on the reattached row, the list kept that request from a cancelled caller and, when its scroll
 * animation next ended by cancellation, threw `IllegalStateException: uncancelled requests present`
 * (RemoteFlowTest.tvAsksBeforeAddingAPlaylistSentFromThePhone failed most local TV runs this way, after Add).
 */
@RunWith(AndroidJUnit4::class)
class FreshPageFocusTest {
    @get:Rule val compose = createComposeRule()

    @Test fun pageSwitchedAsARowGainsFocusLeavesNoRequestBehind() {
        val list = LazyListState()
        val row = FocusRequester()
        var page by mutableStateOf("first")
        var focusedOn: String? = null
        lateinit var scope: CoroutineScope
        lateinit var view: View
        compose.mainClock.autoAdvance = false
        compose.setContent {
            scope = rememberCoroutineScope()
            view = LocalView.current
            val pages = rememberSaveableStateHolder()
            pages.FreshPage(page) {
                val shown = page
                // One row, only partly visible, so gaining focus asks the list to scroll it into view.
                LazyColumn(Modifier.size(100.dp), state = list, contentPadding = PaddingValues(top = 80.dp)) {
                    item(key = "row") {
                        Box(Modifier.size(50.dp).focusRequester(row).onFocusChanged { if (it.isFocused) focusedOn = shown }.focusable())
                    }
                }
            }
        }
        compose.waitForIdle()
        // As on TV with a remote: outside touch mode, the view hands focus straight back when a focused row resets.
        val wasInTouchMode = compose.runOnIdle { view.isInTouchMode }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.setInTouchMode(false)
        try {
            pageSwitchWhileFocused(list, row, scope) { page = "second" }
            assertTrue("the row never gained focus before the page changed; this test no longer reaches the fix", focusedOn == "first")
        } finally {
            instrumentation.setInTouchMode(wasInTouchMode)
        }
    }

    private fun pageSwitchWhileFocused(list: LazyListState, row: FocusRequester, scope: CoroutineScope, switchPage: () -> Unit) {
        val holder = compose.runOnIdle {
            // A higher-priority scroll makes the list's bring-into-view animation end by cancellation as soon as it
            // starts, which is when it cancels and checks every request still queued.
            scope.launch { list.scroll(MutatePriority.PreventUserInput) { awaitCancellation() } }
        }
        compose.waitForIdle()
        // A focused row, then a new page, as when a playlist sent from the phone is added.
        compose.runOnIdle { row.requestFocus(); switchPage() }
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        compose.waitForIdle()
        holder.cancel()
        compose.waitForIdle()
    }
}
