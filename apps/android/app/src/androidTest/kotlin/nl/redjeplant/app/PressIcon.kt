package nl.redjeplant.app

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks

/**
 * Presses a button that is an icon. Not with a touch: one that lasts half a second shows the button's name instead, which can
 * happen on a slow emulator, and a touch misses while the page still moves. scripts/smoke-release.py does touch buttons like these.
 */
fun ComposeTestRule.pressIcon(label: String) {
    onNodeWithContentDescription(label).tryPerformAccessibilityChecks().performSemanticsAction(SemanticsActions.OnClick)
}
