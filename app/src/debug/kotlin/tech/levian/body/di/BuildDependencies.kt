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
    FakeScenario.NO_GOAL -> R.string.fixture_no_goal
    FakeScenario.GOAL_K -> R.string.fixture_goal_k
    FakeScenario.GOAL_L_IN_RANGE -> R.string.fixture_goal_l_in_range
    FakeScenario.GOAL_L_OUT_OF_RANGE -> R.string.fixture_goal_l_out_of_range
    FakeScenario.TOO_LITTLE_DATA -> R.string.fixture_too_little_data
    FakeScenario.STALE -> R.string.fixture_stale
    FakeScenario.OPPOSITE_DIRECTION -> R.string.fixture_opposite_direction
    FakeScenario.PASSED_TARGET -> R.string.fixture_passed_target
    FakeScenario.NUMBERS_HIDDEN -> R.string.fixture_numbers_hidden
    FakeScenario.NO_PHOTOS -> R.string.fixture_no_photos
    FakeScenario.FIRST_PHOTO -> R.string.fixture_first_photo
    FakeScenario.DUE_COMPARISON -> R.string.fixture_due_comparison
    FakeScenario.PROGRESS_SAVE_FAILURE -> R.string.fixture_progress_save_failure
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
