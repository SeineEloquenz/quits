package nz.eloque.quits.di

import nz.eloque.quits.application.transfer.DraftResolver
import nz.eloque.quits.application.transfer.GroupImporter
import nz.eloque.quits.application.transfer.ImportGroup
import nz.eloque.quits.data.transfer.CospendCsvImporter
import nz.eloque.quits.data.transfer.IHateMoneyImporter
import nz.eloque.quits.data.transfer.QuitsJsonImporter
import nz.eloque.quits.data.transfer.SesterceCsvImporter
import nz.eloque.quits.data.transfer.SpliitJsonImporter
import nz.eloque.quits.data.transfer.SplitwiseCsvImporter
import org.koin.dsl.bind
import org.koin.dsl.module

val importModule =
    module {
        single { QuitsJsonImporter() } bind GroupImporter::class
        single { SesterceCsvImporter() } bind GroupImporter::class
        single { SplitwiseCsvImporter() } bind GroupImporter::class
        single { SpliitJsonImporter() } bind GroupImporter::class
        single { CospendCsvImporter() } bind GroupImporter::class
        single { IHateMoneyImporter() } bind GroupImporter::class
        factory { DraftResolver(get(), history = get()) }
        factory { ImportGroup(getAll(), get(), get()) }
    }
