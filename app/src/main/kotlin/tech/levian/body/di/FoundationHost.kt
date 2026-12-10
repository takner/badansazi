package tech.levian.body.di

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import tech.levian.body.BuildConfig
import tech.levian.body.R
import tech.levian.body.contract.AppContainer
import tech.levian.body.testing.FakeScenario
import tech.levian.body.testing.fakeApp

internal class FoundationState : ViewModel() {
    var scenario by mutableStateOf(FakeScenario.UPPER_A)
        private set
    var dependencies by mutableStateOf(fakeApp(scenario))
        private set

    fun select(newScenario: FakeScenario) {
        scenario = newScenario
        dependencies = fakeApp(newScenario)
    }
}

/** Replacing the implementation here does not change AppRoot's signature. */
@Composable
fun FoundationHost(content: @Composable (AppContainer) -> Unit) {
    val state = viewModel<FoundationState>()
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = if (androidx.compose.foundation.isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
            ProvideTextStyle(TextStyle(fontFamily = FontFamily(Font(R.font.vazirmatn_regular)))) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                        if (BuildConfig.DEBUG) ScenarioMenu(state.scenario, state::select)
                        key(state.dependencies) { content(state.dependencies) }
                    }
                }
            }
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
private fun ScenarioMenu(selected: FakeScenario, select: (FakeScenario) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ expanded = true }, modifier = Modifier.heightIn(min = 56.dp)) {
            Text(stringResource(R.string.choose_fixture))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            FakeScenario.entries.forEach { scenario ->
                DropdownMenuItem(text = { Text(stringResource(scenario.label)) }, onClick = {
                    select(scenario)
                    expanded = false
                })
            }
        }
    }
    Text(stringResource(R.string.fixture_selected, stringResource(selected.label)))
}
