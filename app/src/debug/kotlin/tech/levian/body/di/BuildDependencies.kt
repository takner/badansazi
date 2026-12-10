package tech.levian.body.di

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import tech.levian.body.R
import tech.levian.body.contract.AppContainer
import tech.levian.body.testing.FakeScenario
import tech.levian.body.testing.fakeApp

@Composable
internal fun BuildDependencies(real: AppContainer, content: @Composable (AppContainer) -> Unit) {
    var selected by rememberSaveable { mutableStateOf<FakeScenario?>(null) }
    val app = remember(selected, real) { selected?.let { fakeApp(it) } ?: real }
    Box(Modifier.fillMaxSize()) {
        key(app) { content(app) }
        Box(Modifier.align(androidx.compose.ui.Alignment.CenterEnd)) {
            ScenarioMenu { selected = it }
        }
    }
}

private val FakeScenario.label: Int get() = when (this) {
    FakeScenario.UPPER_A -> R.string.upper_a
    FakeScenario.FIRST_RUN -> R.string.first_run
    FakeScenario.NO_HISTORY -> R.string.no_history
    FakeScenario.INTERRUPTED_SESSION -> R.string.interrupted
    FakeScenario.MISSED_DAY -> R.string.missed_day
    FakeScenario.ALL_FILTERED -> R.string.filtered
    FakeScenario.HEALTH_GATE_CLOSED -> R.string.gate_closed
    FakeScenario.SAVE_FAILURE -> R.string.save_failure
}

@Composable
private fun ScenarioMenu(select: (FakeScenario?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val description = stringResource(R.string.choose_fixture)
    Box {
        IconButton({ expanded = true }, modifier = Modifier.semantics {
            contentDescription = description
        }) {
            Text("⋮")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.real_data)) }, onClick = {
                select(null)
                expanded = false
            })
            FakeScenario.entries.forEach { scenario ->
                DropdownMenuItem(text = { Text(stringResource(scenario.label)) }, onClick = {
                    select(scenario)
                    expanded = false
                })
            }
        }
    }
}
