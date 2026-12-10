package tech.levian.body.di

import androidx.compose.runtime.Composable
import tech.levian.body.contract.AppContainer

@Composable
internal fun BuildDependencies(real: AppContainer, content: @Composable (AppContainer) -> Unit) = content(real)
