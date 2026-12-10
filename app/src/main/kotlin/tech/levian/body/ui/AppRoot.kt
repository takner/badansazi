package tech.levian.body.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import tech.levian.body.R
import tech.levian.body.contract.AppContainer
import tech.levian.body.model.TrainingGate

/** Worker B replaces this composable with the application navigation graph. */
@Composable
fun AppRoot(dependencies: AppContainer) {
    val active by dependencies.session.active.collectAsState(initial = null)
    val preview by dependencies.plan.next.collectAsState(initial = null)
    val gate by dependencies.health.gate.collectAsState(initial = null)
    val title = when {
        gate == null -> return
        gate == TrainingGate.NeedsScreening -> R.string.first_run
        gate != TrainingGate.Open -> R.string.gate_closed
        active != null -> R.string.resume
        preview?.slots?.isEmpty() == true -> R.string.filtered
        else -> R.string.upper_a
    }
    Text(stringResource(title))
}
