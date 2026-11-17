package com.patronhubdevs.qrstudio.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.patronhubdevs.qrstudio.domain.library.Folder
import com.patronhubdevs.qrstudio.domain.library.ItemKind
import com.patronhubdevs.qrstudio.domain.library.LibraryFilter
import com.patronhubdevs.qrstudio.domain.library.LibraryItem
import com.patronhubdevs.qrstudio.domain.library.LibraryRepository
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LibraryUiState(
    val filter: LibraryFilter = LibraryFilter(),
    val items: List<LibraryItem> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val loading: Boolean = true,
    val loadError: String? = null,
    val selected: LibraryItem? = null,
    val message: String? = null,
) {
    val isFiltered get() = filter != LibraryFilter()
}

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(private val library: LibraryRepository) : ViewModel() {
    private sealed interface Load {
        data object Loading : Load
        data class Loaded(val items: List<LibraryItem>) : Load
        data class Failed(val message: String) : Load
    }

    private val filter = MutableStateFlow(LibraryFilter())
    private val selectedId = MutableStateFlow<String?>(null)
    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<LibraryUiState> = combine(
        filter,
        filter.flatMapLatest { f ->
            library.observeItems(f).map<List<LibraryItem>, Load> { Load.Loaded(it) }
                .onStart { emit(Load.Loading) }
                .catch { emit(Load.Failed("Your library could not be loaded.")) }
        },
        library.observeFolders().catch { emit(emptyList()) },
        selectedId.flatMapLatest { id -> if (id == null) flowOf(null) else library.observeItem(id).catch { emit(null) } },
        message,
    ) { f, load, folders, selected, msg ->
        LibraryUiState(
            filter = f,
            items = (load as? Load.Loaded)?.items.orEmpty(),
            folders = folders,
            loading = load is Load.Loading,
            loadError = (load as? Load.Failed)?.message,
            selected = selected,
            message = msg,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, LibraryUiState())

    fun setQuery(q: String) = filter.update { it.copy(query = q.take(200)) }
    fun setKind(kind: ItemKind?) = filter.update { it.copy(kind = kind) }
    fun setFavoritesOnly(on: Boolean) = filter.update { it.copy(favoritesOnly = on) }
    fun setCategory(c: PayloadType?) = filter.update { it.copy(category = c) }
    fun setFolder(id: String?) = filter.update { it.copy(folderId = id) }
    fun clearFilters() = filter.update { LibraryFilter() }

    fun select(id: String?) { selectedId.value = id }
    fun consumeMessage() { message.value = null }

    fun toggleFavorite(item: LibraryItem) = act { library.setFavorite(item.id, !item.favorite) }
    fun rename(id: String, title: String) = act { library.rename(id, title) }
    fun duplicate(id: String) = act { library.duplicate(id); message.value = "Duplicated" }
    fun moveToFolder(id: String, folderId: String?) = act { library.moveToFolder(id, folderId) }
    fun createFolder(name: String) = act { library.createFolder(name) }
    fun renameFolder(id: String, name: String) = act { library.renameFolder(id, name) }

    fun delete(id: String) = act {
        library.delete(id)
        if (selectedId.value == id) selectedId.value = null
    }

    fun deleteFolder(id: String) = act {
        library.deleteFolder(id)
        if (filter.value.folderId == id) setFolder(null)
    }

    private fun act(block: suspend () -> Unit) {
        viewModelScope.launch {
            try { block() } catch (e: CancellationException) { throw e }
            catch (e: IllegalArgumentException) { message.value = e.message ?: "That change is not allowed." }
            catch (e: Exception) { message.value = "That did not work. Please try again." }
        }
    }
}
