package com.tgaiclient.ui.chats

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tgaiclient.TgAiApplication
import com.tgaiclient.data.db.ChatWithCount
import com.tgaiclient.sync.ChatSyncForegroundService
import com.tgaiclient.sync.SyncProgress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ChatListViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as TgAiApplication
    private val chatDao = app.database.chatDao()
    private val tdLib = app.tdLibManager
    private val syncManager = app.syncManager

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val isLoadingChats: StateFlow<Boolean> = tdLib.isLoadingChats
    val syncProgress: StateFlow<SyncProgress> = syncManager.progress

    val chats: StateFlow<List<ChatWithCount>> = combine(
        chatDao.observeChatsWithCounts(),
        tdLib.chatOrder,
        _searchQuery
    ) { dbChats, orderIds, query ->
        val orderMap = orderIds.withIndex().associate { it.value to it.index }
        val sorted = dbChats.sortedWith(
            compareBy<ChatWithCount> { orderMap[it.id] ?: Int.MAX_VALUE }
                .thenByDescending { it.indexedCount }
                .thenBy { it.title.lowercase() }
        )
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            sorted
        } else {
            sorted.filter {
                it.title.lowercase().contains(q) ||
                    (it.username?.lowercase()?.contains(q) == true)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        refresh()
    }

    fun updateSearch(query: String) {
        _searchQuery.value = query
    }

    fun refresh() {
        viewModelScope.launch {
            tdLib.refreshChats()
        }
    }

    fun stopActiveSync() {
        ChatSyncForegroundService.stop(app)
        syncManager.stopSync()
    }
}
