package pl.prawko.app.data.premium

import android.app.Activity
import androidx.compose.runtime.Composable
import pl.prawko.app.domain.premium.BillingRepository
import pl.prawko.app.domain.premium.PlayCode
import pl.prawko.app.domain.premium.PremiumPlan

internal data class PremiumServices(
    val billing: BillingRepository,
    val launch: (Activity, PremiumPlan, String?) -> PlayCode,
    val qaControls: (@Composable () -> Unit)? = null,
)
