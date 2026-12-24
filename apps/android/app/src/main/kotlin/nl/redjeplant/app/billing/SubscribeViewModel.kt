package nl.redjeplant.app.billing

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

enum class SubscribeStep {
    LOADING,
    /** No Google Play on this phone, no Google account, or not for sale in this country. */
    NO_SHOP,
    OFFER,
    /** Google waits for the money. */
    PENDING,
    /** This Google account has a subscription, but for the garden of another plant code. */
    ELSEWHERE,
    /** Bought, but the server could not check it yet. */
    NOT_CONFIRMED,
    /** The garden was paid for already, in another way. */
    PAID_ELSEWHERE,
    DONE,
}

data class SubscribeState(
    val step: SubscribeStep = SubscribeStep.LOADING,
    /** A month of sync, as Google writes it. */
    val price: String? = null,
    val busy: Boolean = false,
    val failed: Boolean = false,
)

/** Starts a subscription with Google Play and gives it to the garden of this phone. [onPaid]: the garden can sync. */
class SubscribeViewModel(
    private val shop: Shop,
    private val claims: PurchaseClaims,
    private val onPaid: () -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(SubscribeState())
    val state: StateFlow<SubscribeState> = _state.asStateFlow()
    private var work: Job? = null

    /** Looks at what this Google account has: a subscription from an earlier phone is found by itself. */
    fun open() = run { look() }

    fun buy(activity: Activity) = run {
        val ref = try {
            claims.billingRef()
        } catch (_: IOException) {
            return@run fail()
        }
        when (val result = shop.buy(activity, ref)) {
            BuyResult.Cancelled -> Unit
            BuyResult.Failed -> fail()
            is BuyResult.Bought -> if (result.purchases.isEmpty()) look() else settle(result.purchases)
        }
    }

    /** The subscription pays for this garden from now on, and no longer for the other one. */
    fun move() = run {
        val token = shop.purchases()?.firstOrNull { !it.pending }?.token ?: return@run fail()
        show(claims.claim(token, move = true))
    }

    override fun onCleared() = shop.close()

    private suspend fun look() {
        val purchases = shop.purchases() ?: return step(SubscribeStep.NO_SHOP)
        if (purchases.isNotEmpty()) return settle(purchases)
        val price = shop.price() ?: return step(SubscribeStep.NO_SHOP)
        _state.update { it.copy(step = SubscribeStep.OFFER, price = price) }
    }

    private suspend fun settle(purchases: List<Bought>) {
        val paid = purchases.firstOrNull { !it.pending }
        // A purchase that waits for its money is told too, so that the app asks again at its next start.
        show(claims.claim((paid ?: purchases.first()).token))
    }

    private fun show(claim: Claim) {
        step(
            when (claim) {
                Claim.DONE -> SubscribeStep.DONE
                Claim.PENDING -> SubscribeStep.PENDING
                Claim.OTHER_GARDEN -> SubscribeStep.ELSEWHERE
                Claim.PAID_ELSEWHERE -> SubscribeStep.PAID_ELSEWHERE
                Claim.UNKNOWN, Claim.LATER -> SubscribeStep.NOT_CONFIRMED
            },
        )
        if (claim == Claim.DONE) onPaid()
    }

    private fun step(step: SubscribeStep) = _state.update { it.copy(step = step) }

    private fun fail() = _state.update { it.copy(failed = true) }

    /** One thing at a time: a second press while Google's sheet comes up does nothing. */
    private fun run(block: suspend () -> Unit) {
        if (work?.isActive == true) return
        _state.update { it.copy(busy = true, failed = false) }
        work = viewModelScope.launch {
            try {
                block()
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }
}
