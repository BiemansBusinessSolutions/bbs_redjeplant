package nl.redjeplant.app.billing

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import nl.redjeplant.app.ui.theme.RedJePlantTheme
import nl.redjeplant.app.ui.theme.Rjp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

/** Buying, with a played shop and server. The server's own side is in server/site/tests/GoogleBillingTest.php. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class SubscribeTest {
    private class PlayedShop(var has: List<Bought>? = emptyList(), var price: String? = "€ 2,00") : Shop {
        var result: BuyResult = BuyResult.Cancelled
        var boughtFor: String? = null
        override suspend fun price() = price
        override suspend fun purchases() = has
        override suspend fun buy(activity: Activity, billingRef: String) = result.also { boughtFor = billingRef }
        override fun close() = Unit
    }

    private class PlayedGarden : PaidGarden {
        val asked = mutableListOf<String>()
        var answer: GardenAnswer? = GardenAnswer(200, "{}")
        override suspend fun billingRef() = "ref-1"
        override suspend fun post(path: String, json: String): GardenAnswer {
            asked += "$path $json"
            return answer ?: throw IOException("offline")
        }
        fun refuses(status: Int, error: String) { answer = GardenAnswer(status, """{"error":"$error"}""") }
    }

    private val shop = PlayedShop()
    private val garden = PlayedGarden()
    private lateinit var kept: SharedPreferences
    private var paid = 0
    private val claims by lazy { PurchaseClaims(garden, kept) }
    private val model by lazy { SubscribeViewModel(shop, claims) { paid++ } }
    private val activity by lazy { Robolectric.buildActivity(Activity::class.java).get() }
    private val step get() = model.state.value.step

    @Before
    fun empty() {
        kept = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("billing", Context.MODE_PRIVATE)
        kept.edit().clear().commit()
    }

    @Test
    fun `a new subscription is bought for this garden and told to the server`() {
        model.open()
        assertEquals(SubscribeState(SubscribeStep.OFFER, "€ 2,00"), model.state.value)
        assertTrue(garden.asked.isEmpty())
        shop.result = BuyResult.Bought(listOf(Bought("tok", pending = false)))
        model.buy(activity)
        assertEquals("ref-1", shop.boughtFor)
        assertEquals(listOf("""/v1/billing/google {"token":"tok","move":false}"""), garden.asked)
        assertEquals(SubscribeStep.DONE, step)
        assertEquals(1, paid)
        assertNull(runBlocking { claims.retry() })
    }

    @Test
    fun `closing the payment sheet changes nothing, and a failure says so`() {
        model.open()
        model.buy(activity)
        assertEquals(SubscribeState(SubscribeStep.OFFER, "€ 2,00"), model.state.value)
        shop.result = BuyResult.Failed
        model.buy(activity)
        assertTrue(model.state.value.failed)
        assertFalse(model.state.value.busy)
    }

    @Test
    fun `a purchase that the server did not hear about is told again at the next start`() {
        garden.answer = null
        shop.has = listOf(Bought("tok", pending = false))
        model.open()
        assertEquals(SubscribeStep.NOT_CONFIRMED, step)
        assertEquals(0, paid)
        garden.answer = GardenAnswer(502, "<html>")
        assertEquals(Claim.LATER, runBlocking { claims.retry() })
        garden.answer = GardenAnswer(200, "{}")
        assertEquals(Claim.DONE, runBlocking { claims.retry() })
        assertNull(runBlocking { claims.retry() })
    }

    @Test
    fun `a payment that is not in yet stays waiting`() {
        shop.has = listOf(Bought("tok", pending = true))
        garden.refuses(409, "payment_pending")
        model.open()
        assertEquals(SubscribeStep.PENDING, step)
        assertEquals(Claim.PENDING, runBlocking { claims.retry() })
    }

    @Test
    fun `a subscription of another garden only moves when the user says so`() {
        shop.has = listOf(Bought("tok", pending = false))
        garden.refuses(409, "other_garden")
        model.open()
        assertEquals(SubscribeStep.ELSEWHERE, step)
        assertNull(runBlocking { claims.retry() })
        garden.answer = GardenAnswer(200, "{}")
        model.move()
        assertEquals("""/v1/billing/google {"token":"tok","move":true}""", garden.asked.last())
        assertEquals(SubscribeStep.DONE, step)
    }

    @Test
    fun `a garden with another subscription, and a phone without Google Play`() {
        shop.has = listOf(Bought("tok", pending = false))
        garden.refuses(409, "has_subscription")
        model.open()
        assertEquals(SubscribeStep.PAID_ELSEWHERE, step)
        shop.has = null
        model.open()
        assertEquals(SubscribeStep.NO_SHOP, step)
    }
}

/** Every step in one picture, in build/screenshots/. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "nl-w411dp-h2400dp-420dpi")
class SubscribePictureTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun steps() {
        compose.setContent {
            RedJePlantTheme {
                Column(Modifier.background(Rjp.colours.background).fillMaxWidth().padding(20.dp)) {
                    for (step in SubscribeStep.entries) {
                        SubscribeContent(SubscribeState(step, "€ 2,00", failed = step == SubscribeStep.ELSEWHERE), {}, {}, {}, Modifier.padding(bottom = 36.dp))
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("build/screenshots/subscribe.png")
    }
}
