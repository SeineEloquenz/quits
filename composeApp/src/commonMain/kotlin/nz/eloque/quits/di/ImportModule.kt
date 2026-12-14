package nz.eloque.quits.di

import nz.eloque.quits.application.transfer.DraftResolver
import nz.eloque.quits.application.transfer.GroupImporter
import nz.eloque.quits.application.transfer.ImportGroup
import nz.eloque.quits.data.transfer.QuitsJsonImporter
import org.koin.dsl.bind
import org.koin.dsl.module

val importModule =
    module {
        single { QuitsJsonImporter() } bind GroupImporter::class
        factory { DraftResolver(get()) }
        factory { ImportGroup(getAll(), get(), get()) }
    }
