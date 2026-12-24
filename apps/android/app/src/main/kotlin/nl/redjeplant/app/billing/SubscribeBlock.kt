package nl.redjeplant.app.billing

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import nl.redjeplant.app.R
import nl.redjeplant.app.data.Site
import nl.redjeplant.app.ui.common.LineButton
import nl.redjeplant.app.ui.common.MainButton
import nl.redjeplant.app.ui.theme.Rjp

/** Paying for sync, for the sync screen while the garden is not paid for. */
@Composable
fun SubscribeBlock(model: SubscribeViewModel, modifier: Modifier = Modifier) {
    val state by model.state.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    // Again on every return: a payment can be finished, or a subscription cancelled, in the Play Store itself.
    LifecycleResumeEffect(model) {
        model.open()
        onPauseOrDispose {}
    }
    SubscribeContent(state, onBuy = { activity?.let(model::buy) }, onMove = model::move, onRetry = model::open, modifier)
}

@Composable
fun SubscribeContent(state: SubscribeState, onBuy: () -> Unit, onMove: () -> Unit, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val links = LocalUriHandler.current
    Column(modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (state.step) {
            SubscribeStep.LOADING -> Text(stringResource(R.string.subscribe_loading))
            SubscribeStep.NO_SHOP -> {
                Text(stringResource(R.string.subscribe_no_shop))
                LineButton(stringResource(R.string.subscribe_retry), onRetry)
            }
            SubscribeStep.OFFER -> {
                Text(stringResource(R.string.subscribe_price, state.price.orEmpty()), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.subscribe_terms))
                MainButton(stringResource(R.string.subscribe_buy), onBuy, enabled = !state.busy)
                LineButton(stringResource(R.string.subscribe_costs), { links.openUri(COSTS) })
            }
            SubscribeStep.PENDING -> {
                Text(stringResource(R.string.subscribe_pending))
                LineButton(stringResource(R.string.subscribe_retry), onRetry)
            }
            SubscribeStep.ELSEWHERE -> {
                Text(stringResource(R.string.subscribe_elsewhere))
                MainButton(stringResource(R.string.subscribe_move), onMove, enabled = !state.busy)
            }
            SubscribeStep.NOT_CONFIRMED -> {
                Text(stringResource(R.string.subscribe_not_confirmed))
                MainButton(stringResource(R.string.subscribe_retry), onRetry, enabled = !state.busy)
            }
            SubscribeStep.PAID_ELSEWHERE -> {
                Text(stringResource(R.string.subscribe_paid_elsewhere))
                ManageSubscription()
            }
            SubscribeStep.DONE -> Text(stringResource(R.string.subscribe_done), style = MaterialTheme.typography.titleMedium)
        }
        if (state.failed) Text(stringResource(R.string.plants_action_failed), color = Rjp.colours.muted)
    }
}

/** To the page of this subscription in Google Play, where it is cancelled. For a garden that Google Play pays for. */
@Composable
fun ManageSubscription() {
    val links = LocalUriHandler.current
    val page = "https://play.google.com/store/account/subscriptions?sku=${PlayShop.PRODUCT}&package=${LocalContext.current.packageName}"
    LineButton(stringResource(R.string.subscribe_manage), { links.openUri(page) })
}

private const val COSTS = "${Site.URL}/costs"
