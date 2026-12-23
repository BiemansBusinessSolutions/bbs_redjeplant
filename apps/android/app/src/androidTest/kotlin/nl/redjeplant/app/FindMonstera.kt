package nl.redjeplant.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput

/**
 * Types the name in the plant guide and opens the plant from the names under the text field. The Monstera is also on the
 * first shelf, which is still there until the search has answered and then moves; only the shelves have a description.
 */
fun ComposeTestRule.findMonstera() {
    onNode(hasSetTextAction()).performTextInput("monstera deliciosa")
    val name = hasText("Monstera deliciosa") and hasClickAction() and SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription)
    waitUntil(10_000) { onAllNodes(name).fetchSemanticsNodes().isNotEmpty() }
    onAllNodes(name)[0].performClick()
}
