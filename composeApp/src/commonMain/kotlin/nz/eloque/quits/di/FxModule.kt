package nz.eloque.quits.di

import nz.eloque.quits.data.db.QuitsDatabase
import nz.eloque.quits.data.fx.CachingFxRateProvider
import nz.eloque.quits.data.fx.FrankfurterFxRateProvider
import nz.eloque.quits.data.fx.FxRateLookupAdapter
import nz.eloque.quits.data.fx.FxRates
import nz.eloque.quits.domain.FxRateLookup
import nz.eloque.quits.util.nowMillis
import org.koin.dsl.module

val fxModule =
    module {
        single { FrankfurterFxRateProvider(get()) }
        single<FxRates> {
            CachingFxRateProvider(
                delegate = get<FrankfurterFxRateProvider>(),
                dao = get<QuitsDatabase>().fxRateDao(),
                now = { nowMillis() },
            )
        }
        single<FxRateLookup> { FxRateLookupAdapter(get(), get()) }
    }
