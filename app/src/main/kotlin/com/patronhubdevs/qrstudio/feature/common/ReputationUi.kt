package com.patronhubdevs.qrstudio.feature.common

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.patronhubdevs.qrstudio.domain.security.ReputationProvider
import com.patronhubdevs.qrstudio.domain.security.ReputationResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ReputationUiState {
    data object Idle : ReputationUiState
    data object Checking : ReputationUiState
    data class Done(val result: ReputationResult) : ReputationUiState
}

/** Holds the state of one manually initiated reputation lookup. Nothing is sent until [confirmAndCheck] runs. */
@Stable
class ReputationController(
    private val provider: ReputationProvider,
    private val scope: CoroutineScope,
) {
    var state by mutableStateOf<ReputationUiState>(ReputationUiState.Idle)
        private set
    var confirming by mutableStateOf(false)
        private set

    val available get() = provider.isAvailable
    val providerName get() = provider.name
    val privacyNotice get() = provider.privacyNotice

    fun requestCheck() { confirming = true }
    fun cancel() { confirming = false }
    fun reset() { state = ReputationUiState.Idle; confirming = false }

    fun confirmAndCheck(url: String) {
        confirming = false
        state = ReputationUiState.Checking
        scope.launch {
            // Credentials live in QR Shield settings; the provider decides whether it is configured and allowed.
            state = ReputationUiState.Done(withContext(Dispatchers.IO) { provider.check(url, "") })
        }
    }
}

@Composable
fun rememberReputationController(provider: ReputationProvider): ReputationController {
    val scope = rememberCoroutineScope()
    return remember(provider) { ReputationController(provider, scope) }
}

@Composable
fun ReputationConfirmDialog(providerName: String, notice: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Send this link to $providerName?") },
        text = { Text(notice) },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Send and check") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
