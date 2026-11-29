package nz.eloque.quits.di

import nz.eloque.quits.application.transfer.ExportGroup
import nz.eloque.quits.application.transfer.ImportGroup
import nz.eloque.quits.data.invite.InviteResolver
import nz.eloque.quits.data.invite.PendingInvite
import nz.eloque.quits.domain.EntryId
import nz.eloque.quits.domain.EntryKind
import nz.eloque.quits.domain.GroupId
import nz.eloque.quits.domain.MemberId
import nz.eloque.quits.domain.SettlementId
import nz.eloque.quits.ui.entry.EntryDetailViewModel
import nz.eloque.quits.ui.entry.EntryEditorViewModel
import nz.eloque.quits.ui.group.DefaultSplitViewModel
import nz.eloque.quits.ui.group.GroupDetailViewModel
import nz.eloque.quits.ui.group.MemberDetailViewModel
import nz.eloque.quits.ui.group.SettlementEditorViewModel
import nz.eloque.quits.ui.groups.GroupsViewModel
import nz.eloque.quits.ui.quicksplit.QuickSplitViewModel
import nz.eloque.quits.ui.settings.RelayInfoViewModel
import nz.eloque.quits.ui.settings.SettingsViewModel
import nz.eloque.quits.ui.stats.StatsViewModel
import org.koin.core.context.startKoin
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.KoinAppDeclaration
import org.koin.dsl.module

val appModule =
    module {
        singleOf(::PendingInvite)
        singleOf(::InviteResolver)
        factoryOf(::ExportGroup)
        factoryOf(::ImportGroup)
        viewModelOf(::GroupsViewModel)
        viewModel { SettingsViewModel(get(), getOrNull()) }
        viewModelOf(::RelayInfoViewModel)
        viewModel { params -> QuickSplitViewModel(params.getOrNull<String>()) }
        viewModel { params -> GroupDetailViewModel(get(), get(), get(), params.get<GroupId>()) }
        viewModel { params ->
            EntryEditorViewModel(
                get(),
                get(),
                get(),
                params.get<GroupId>(),
                params.getOrNull<String>(),
                params.get<EntryKind>(),
                getOrNull(),
            )
        }
        viewModel { params -> EntryDetailViewModel(get(), get(), params.get<GroupId>(), params.get<EntryId>()) }
        viewModel { params -> MemberDetailViewModel(get(), get(), params.get<GroupId>(), params.get<MemberId>()) }
        viewModel { params -> SettlementEditorViewModel(get(), get(), params.get<GroupId>(), params.get<SettlementId>()) }
        viewModel { params -> StatsViewModel(get(), params.get<GroupId>()) }
        viewModel { params -> DefaultSplitViewModel(get(), get(), params.get<GroupId>()) }
    }

fun initKoin(config: KoinAppDeclaration? = null) {
    startKoin {
        config?.invoke(this)
        modules(appModule, databaseModule, platformModule, repositoryModule, syncModule, fxModule)
    }
}
