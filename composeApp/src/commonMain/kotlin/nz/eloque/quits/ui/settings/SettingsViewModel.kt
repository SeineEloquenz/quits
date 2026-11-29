package nz.eloque.quits.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nz.eloque.quits.data.sync.SyncSettings
import nz.eloque.quits.domain.receipt.ReceiptOcr

data class SettingsUiState(
    val relayUrl: String = "",
    val instanceSecret: String = "",
    /** Bytes the downloaded text recognition files take, 0 when there are none. */
    val ocrBytes: Long = 0,
)

class SettingsViewModel(
    private val settings: SyncSettings,
    private val ocr: ReceiptOcr?,
) : ViewModel() {
    private val _state =
        MutableStateFlow(
            SettingsUiState(
                relayUrl = settings.relayUrl,
                instanceSecret = settings.instanceSecret.orEmpty(),
            ),
        )
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        ocr?.let { ocr -> viewModelScope.launch { _state.update { it.copy(ocrBytes = ocr.totalBytes - ocr.missingBytes()) } } }
    }

    fun removeOcrFiles() {
        val ocr = ocr ?: return
        viewModelScope.launch {
            ocr.remove()
            _state.update { it.copy(ocrBytes = 0) }
        }
    }

    /** Persists immediately; blank input is ignored. */
    fun applyRelayUrl(value: String) {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return
        settings.relayUrl = trimmed
        _state.update { it.copy(relayUrl = trimmed) }
    }

    /** Persists immediately; a blank value clears the stored secret. */
    fun applyInstanceSecret(value: String) {
        val trimmed = value.trim()
        settings.instanceSecret = trimmed.ifEmpty { null }
        _state.update { it.copy(instanceSecret = trimmed) }
    }
}
