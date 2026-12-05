package pl.prawko.app.ui.promo

import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import pl.prawko.app.domain.premium.PremiumEntitlement
import pl.prawko.app.domain.promo.PromoAccess
import pl.prawko.app.domain.promo.PromoResult
import pl.prawko.app.domain.promo.PromoState
import pl.prawko.app.domain.promo.PromoTerm
import pl.prawko.app.ui.theme.PrawkoTheme

class PromoSectionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun entersCodeAndShowsServerExpiryAndConfirmation() {
        val promo = FakePromo()
        compose.setContent {
            PrawkoTheme { Surface { PromoSection(promo) } }
        }
        compose.onNodeWithText("Wpisz kod promocyjny").performClick()
        compose.onNodeWithText("Kod promocyjny").performTextInput("TESTPREMIUM")
        compose.onNodeWithText("Aktywuj kod").assertIsEnabled().performClick()
        compose.onNodeWithText("Gratulacje! Twój dostęp do Zdajko Premium został aktywowany.").assertIsDisplayed()
        compose.onNodeWithText("Premium – dostęp promocyjny").assertIsDisplayed()
        compose.onNodeWithText("Dostęp promocyjny wkrótce się kończy.").assertIsDisplayed()
    }

    @Test
    fun settingsShowPlayAndPromoSeparately() {
        compose.setContent {
            PrawkoTheme {
                Surface {
                    PremiumAccessDetails(
                        play = PremiumEntitlement("test", 1L, Long.MAX_VALUE),
                        promo = PromoState(term = PromoTerm(2 * 86400L), verifiedNow = 86400L),
                        onPremium = {},
                    )
                }
            }
        }
        compose.onNodeWithText("Premium – dostęp bezterminowy z Google Play").assertIsDisplayed()
        compose.onNodeWithText("Premium – dostęp promocyjny").assertIsDisplayed()
        compose.onNodeWithText("Aktywuj kolejny kod").assertIsDisplayed()
    }

    private class FakePromo : PromoAccess {
        override val state = MutableStateFlow(PromoState())
        override fun hasAccess() = state.value.term != null
        override fun refresh() = Unit
        override fun register() = Unit
        override fun redeem(code: String) {
            check(code == "TESTPREMIUM")
            state.value = PromoState(term = PromoTerm(2 * 86400L), verifiedNow = 86400L, result = PromoResult.ACTIVATED)
        }
        override fun setRecoveryKey() = Unit
        override fun restore(key: String) = Unit
        override fun hideRecoveryKey() = Unit
    }
}
