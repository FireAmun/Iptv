package com.fireamun.iptv.prototype

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeTestRule

@OptIn(ExperimentalTestApi::class)
internal fun ComposeTestRule.openDestination(tag: String, tv: Boolean) {
    waitUntil(10_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    val selected = onNodeWithTag(tag).fetchSemanticsNode().config.getOrElse(SemanticsProperties.Selected) { false }
    if (!selected) {
        if (tv) {
            onNodeWithTag(tag).performSemanticsAction(SemanticsActions.RequestFocus)
            waitUntil(5000) { onNodeWithTag(tag).fetchSemanticsNode().config.getOrElse(SemanticsProperties.Focused) { false } }
            onNodeWithTag(tag).performKeyInput { pressKey(Key.DirectionCenter) }
        } else onNodeWithTag(tag).performClick()
        waitUntil(5000) { onNodeWithTag(tag).fetchSemanticsNode().config.getOrElse(SemanticsProperties.Selected) { false } }
        if (tv && tag == "nav_settings") waitUntil(5000) { onAllNodesWithTag("language_switch").fetchSemanticsNodes().any { it.config.getOrElse(SemanticsProperties.Focused) { false } } }
    }
}

/**
 * A phone tap on a control. A two-sided switch is flipped as a whole, as a screen reader does: a tap there picks the
 * side under the finger, and the middle of the control can fall on either side.
 */
internal fun SemanticsNodeInteraction.press(): SemanticsNodeInteraction =
    if (SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Switch).matches(fetchSemanticsNode())) performSemanticsAction(SemanticsActions.OnClick)
    else performClick()

/** The side a two-sided switch shows as chosen. */
internal fun switchShows(name: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, name)
