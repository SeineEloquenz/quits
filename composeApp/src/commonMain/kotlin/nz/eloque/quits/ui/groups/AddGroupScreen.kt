package nz.eloque.quits.ui.groups

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import nz.eloque.compose_kit.scaffold.AppScaffold
import nz.eloque.quits.resources.Res
import nz.eloque.quits.resources.add_group_title
import nz.eloque.quits.resources.cd_back
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** The drawer's way to add another group: the start-or-join choice plus importing from a file. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddGroupScreen(
    onBack: () -> Unit,
    onStartGroup: () -> Unit,
    onJoinGroup: () -> Unit,
    onDone: () -> Unit,
) {
    val viewModel = koinViewModel<GroupsViewModel>()

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is GroupsEvent.GroupReady -> onDone()
            }
        }
    }

    AppScaffold(
        title = { Text(stringResource(Res.string.add_group_title), style = MaterialTheme.typography.titleLarge) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.cd_back))
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(8.dp))
            GroupStartChoices(onStartGroup = onStartGroup, onJoinGroup = onJoinGroup)
            Spacer(Modifier.height(16.dp))
            ImportGroupLink(viewModel = viewModel)
        }
    }
}
