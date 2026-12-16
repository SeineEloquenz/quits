package nz.eloque.quits.di

import nz.eloque.quits.data.db.QuitsDatabase
import nz.eloque.quits.data.fx.CachingFxRateProvider
import nz.eloque.quits.data.fx.FrankfurterFxRateProvider
import nz.eloque.quits.data.fx.FxRates
import nz.eloque.quits.domain.FxHistory
import nz.eloque.quits.util.nowMillis
import org.koin.dsl.module

val fxModule =
    module {
        single { FrankfurterFxRateProvider(get()) }
        single<FxHistory> { get<FrankfurterFxRateProvider>() }
        single<FxRates> {
            CachingFxRateProvider(
                delegate = get<FrankfurterFxRateProvider>(),
                dao = get<QuitsDatabase>().fxRateDao(),
                now = { nowMillis() },
            )
        }
    }
