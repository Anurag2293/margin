package com.anurag.margin

import android.app.Application
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A post opened on top of the timeline. [shown] runs from 0, off screen, to 1, fully in place. */
class Layer(val post: FeedPost) {
    val shown = Animatable(0f)
}

data class Viewer(val post: FeedPost, val index: Int)

class FeedModel(app: Application) : AndroidViewModel(app) {
    private val store = (app as MarginApp).store
    private val history = History(app)
    private val saving = Mutex()

    val timeline = LazyListState()
    val savedList = LazyListState()
    val openedList = LazyListState()
    val layers = mutableStateListOf<Layer>()

    var posts by mutableStateOf(store.cached())
        private set
    var saved by mutableStateOf(store.saved())
        private set
    var opened by mutableStateOf(history.load())
        private set
    var connection by mutableStateOf(store.connection)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set

    /** Posts that arrived above where you are reading. */
    var fresh by mutableIntStateOf(0)
    var viewer by mutableStateOf<Viewer?>(null)
    var message by mutableStateOf<String?>(null)
    var problem by mutableStateOf<Opened?>(null)

    private var lastRefresh = -STALE_MS

    /** Coming back to the app checks for new posts, at most once a minute. */
    fun resume() {
        if (SystemClock.elapsedRealtime() - lastRefresh >= STALE_MS) refresh(pulled = false)
    }

    fun refresh(pulled: Boolean) {
        if (loading || store.connection == null) return
        val starting = lastRefresh < 0
        lastRefresh = SystemClock.elapsedRealtime()
        loading = true
        refreshing = pulled
        viewModelScope.launch {
            try {
                val next = withContext(Dispatchers.IO) { store.refresh() }
                if (next != null) show(next, toTop = pulled || (starting && atTop()))
            } catch (error: Exception) {
                if (pulled || posts.isEmpty()) message = explain(error)
            } finally {
                loading = false
                refreshing = false
            }
        }
    }

    private fun atTop() = timeline.firstVisibleItemIndex == 0 && timeline.firstVisibleItemScrollOffset == 0

    private fun show(next: List<FeedPost>, toTop: Boolean) {
        val known = posts.mapTo(HashSet()) { it.id }
        val added = if (known.isEmpty()) 0 else next.takeWhile { it.id !in known }.size
        posts = next
        if (toTop || known.isEmpty()) {
            fresh = 0
            timeline.requestScrollToItem(0)
        } else if (added > 0) {
            fresh += added
        }
    }

    fun connect(next: Connection) {
        layers.clear()
        loading = true
        viewModelScope.launch {
            try {
                val latest = withContext(Dispatchers.IO) { store.connect(next) }
                connection = next
                show(latest, toTop = true)
                message = "Feed connected"
            } catch (error: Exception) {
                message = explain(error)
            } finally {
                loading = false
            }
        }
    }

    private fun explain(error: Exception): String = when (error) {
        is java.net.UnknownHostException, is java.net.ConnectException, is java.net.SocketTimeoutException -> "Can't reach your feed. Check your connection."
        else -> error.message ?: "Something went wrong."
    }

    fun isSaved(post: FeedPost) = saved.any { it.id == post.id }

    fun toggleSaved(post: FeedPost) {
        saved = if (isSaved(post)) saved.filter { it.id != post.id } else listOf(post) + saved
        viewModelScope.launch(Dispatchers.IO) { saving.withLock { store.writeSaved(saved) } }
    }

    fun open(post: FeedPost) {
        if (layers.lastOrNull()?.post?.id != post.id) layers += Layer(post)
    }

    fun openSnapshot(snapshot: Snapshot) {
        opened = history.record(snapshot)
        layers.clear()
        viewer = null
        open(snapshot.toFeedPost(History.keyOf(snapshot)))
    }

    fun forget(entry: HistoryEntry) {
        opened = history.remove(entry.key)
    }

    fun restore(entry: HistoryEntry) {
        opened = history.restore(entry)
    }

    companion object {
        private const val STALE_MS = 60_000L
    }
}
