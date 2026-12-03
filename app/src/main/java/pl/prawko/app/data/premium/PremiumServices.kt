package pl.prawko.app.data.premium

import android.app.Activity
import pl.prawko.app.domain.premium.BillingRepository
import pl.prawko.app.domain.premium.PlayCode

internal data class PremiumServices(val billing: BillingRepository, val launch: (Activity) -> PlayCode)
