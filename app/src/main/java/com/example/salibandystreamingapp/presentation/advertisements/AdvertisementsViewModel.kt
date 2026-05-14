package com.example.salibandystreamingapp.presentation.advertisements

import android.content.Context
import android.content.Intent
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.salibandystreamingapp.domain.model.Advertisement
import com.example.salibandystreamingapp.domain.port.outbound.AssetStoragePort
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

data class AdvertisementsUiState(
    val ads: List<Advertisement> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

@HiltViewModel
class AdvertisementsViewModel @Inject constructor(
    private val assetStoragePort: AssetStoragePort
) : ViewModel() {

    private val _uiState = MutableStateFlow(AdvertisementsUiState())
    val uiState: StateFlow<AdvertisementsUiState> = _uiState.asStateFlow()

    init {
        loadAds()
    }

    private fun loadAds() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            assetStoragePort.getAdvertisements()
                .onSuccess { ads ->
                    _uiState.update { it.copy(ads = ads, isLoading = false) }
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = e.message ?: "Lataus epäonnistui")
                    }
                }
        }
    }

    fun importFiles(uris: List<Uri>, context: Context) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            withContext(Dispatchers.IO) {
                for (uri in uris) {
                    val mimeType = context.contentResolver.getType(uri) ?: ""
                    when {
                        mimeType.startsWith("image/") -> {
                            try {
                                context.contentResolver.takePersistableUriPermission(
                                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                            } catch (_: Exception) {}
                            val name = resolveDisplayName(uri, context)
                            val ad = Advertisement(
                                id              = UUID.randomUUID().toString(),
                                name            = name,
                                sourceUri       = uri.toString(),
                                mediaType       = "IMAGE",
                                pageIndex       = 0,
                                durationSeconds = 30,
                                order           = _uiState.value.ads.size
                            )
                            assetStoragePort.saveAdvertisement(ad)
                        }

                        mimeType == "application/pdf" -> {
                            try {
                                context.contentResolver.takePersistableUriPermission(
                                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                            } catch (_: Exception) {}
                            val baseName = resolveDisplayName(uri, context)
                            val pageCount = getPdfPageCount(uri, context)
                            val baseOrder = _uiState.value.ads.size
                            for (pageIndex in 0 until pageCount) {
                                val ad = Advertisement(
                                    id              = UUID.randomUUID().toString(),
                                    name            = if (pageCount > 1) "$baseName – sivu ${pageIndex + 1}" else baseName,
                                    sourceUri       = uri.toString(),
                                    mediaType       = "PDF_PAGE",
                                    pageIndex       = pageIndex,
                                    durationSeconds = 30,
                                    order           = baseOrder + pageIndex
                                )
                                assetStoragePort.saveAdvertisement(ad)
                            }
                        }

                        mimeType.contains("presentationml") ||
                        mimeType.contains("powerpoint") ||
                        mimeType.contains("pptx") -> {
                            _uiState.update {
                                it.copy(errorMessage = "PowerPoint ei tueta — muunna PDF-muotoon")
                            }
                        }

                        else -> {
                            _uiState.update {
                                it.copy(errorMessage = "Tiedostotyyppiä ei tueta: $mimeType")
                            }
                        }
                    }
                }
            }
            loadAds()
        }
    }

    fun deleteAd(adId: String) {
        viewModelScope.launch {
            assetStoragePort.deleteAdvertisement(adId)
                .onFailure { e ->
                    _uiState.update { it.copy(errorMessage = e.message ?: "Poisto epäonnistui") }
                }
            loadAds()
        }
    }

    fun clearAll() {
        viewModelScope.launch {
            _uiState.value.ads.forEach { ad ->
                assetStoragePort.deleteAdvertisement(ad.id)
            }
            loadAds()
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    // ── Private helpers ───────────────────────────────────────────────────

    private fun resolveDisplayName(uri: Uri, context: Context): String {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && nameIdx >= 0) cursor.getString(nameIdx) else null
            } ?: uri.lastPathSegment ?: "Mainos"
        } catch (_: Exception) {
            uri.lastPathSegment ?: "Mainos"
        }
    }

    private fun getPdfPageCount(uri: Uri, context: Context): Int {
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                PdfRenderer(pfd).use { it.pageCount }
            } ?: 1
        } catch (_: Exception) {
            1
        }
    }
}
