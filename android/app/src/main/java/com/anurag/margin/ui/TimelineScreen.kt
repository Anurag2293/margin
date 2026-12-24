package com.anurag.margin.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import com.anurag.margin.FeedModel
import com.anurag.margin.FeedPost
import com.anurag.margin.HistoryEntry
import com.anurag.margin.toFeedPost
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val tabs = listOf("For you", "Saved", "Opened")
private val BAR = 48.dp
private val TABS = 46.dp

class HomeActions(val onPaste: () -> Unit, val onOpenFile: () -> Unit, val onForget: (HistoryEntry) -> Unit)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineScreen(model: FeedModel, actions: PostActions, home: HomeActions) {
    val colors = Margin.colors
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState { tabs.size }
    val lists = listOf(model.timeline, model.savedList, model.openedList)
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val headerHeight = statusBar + BAR + TABS
    val hideable = with(LocalDensity.current) { (BAR + TABS).toPx() }

    // The bars slide away while you scroll down and come back as soon as you scroll up.
    var barOffset by remember { mutableFloatStateOf(0f) }
    val scroll = remember(hideable) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                barOffset = (barOffset + consumed.y).coerceIn(-hideable, 0f)
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { barOffset = 0f } }
    LaunchedEffect(model.timeline) {
        snapshotFlow { model.timeline.firstVisibleItemIndex }.drop(1).collect { if (it < model.fresh) model.fresh = it }
    }

    fun toTop(list: LazyListState) {
        scope.launch {
            barOffset = 0f
            if (list.firstVisibleItemIndex > 12) list.scrollToItem(12)
            list.animateScrollToItem(0)
        }
    }

    Box(Modifier.fillMaxSize().background(colors.background).nestedScroll(scroll)) {
        val padding = PaddingValues(top = headerHeight, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp)
        HorizontalPager(pager, beyondViewportPageCount = 2) { page ->
            when (page) {
                0 -> {
                    val pull = rememberPullToRefreshState()
                    PullToRefreshBox(
                        isRefreshing = model.refreshing,
                        onRefresh = { model.refresh(pulled = true) },
                        state = pull,
                        indicator = {
                            PullToRefreshDefaults.Indicator(
                                state = pull,
                                isRefreshing = model.refreshing,
                                modifier = Modifier.align(Alignment.TopCenter).padding(top = headerHeight),
                                containerColor = if (colors.dark) colors.muted else colors.card,
                                color = colors.primary,
                            )
                        },
                    ) {
                        PostList(model.timeline, padding) {
                            if (model.posts.isEmpty()) {
                                item {
                                    if (model.loading) Loading()
                                    else if (model.connection == null) Empty("Connect your feed", "Open your Margin setup link on this phone. Picks from X will then show up here.")
                                    else Empty("Nothing here yet", "New picks show up here as soon as they're added.")
                                }
                            } else {
                                posts(model.posts, model, actions)
                                item(contentType = "end") { End() }
                            }
                        }
                    }
                }
                1 -> PostList(model.savedList, padding) {
                    if (model.saved.isEmpty()) item { Empty("Save posts for later", "Tap the bookmark on any post to keep it here, even after it leaves your feed.") }
                    else posts(model.saved, model, actions)
                }
                else -> PostList(model.openedList, padding) {
                    if (model.opened.isEmpty()) item { Empty("Links you open", "Reader links people send you are kept here.") }
                    items(model.opened, key = { it.key }, contentType = { "post" }) { entry ->
                        val post = remember(entry.key) { entry.snapshot.toFeedPost(entry.key) }
                        Box(Modifier.animateItem()) { PostRow(post, model.isSaved(post), actions) { home.onForget(entry) } }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = model.fresh > 0 && pager.currentPage == 0,
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = headerHeight + 10.dp).offset { IntOffset(0, barOffset.roundToInt()) },
        ) {
            FreshPill(model, actions) { toTop(model.timeline) }
        }

        Column(Modifier.fillMaxWidth().offset { IntOffset(0, barOffset.roundToInt()) }.background(colors.background).padding(top = statusBar)) {
            TopBar(home) { toTop(lists[pager.currentPage]) }
            Row(Modifier.fillMaxWidth().height(TABS)) {
                tabs.forEachIndexed { index, label ->
                    Box(
                        Modifier.weight(1f).height(TABS).clickable(role = Role.Tab) {
                            if (pager.currentPage == index) toTop(lists[index]) else scope.launch { pager.animateScrollToPage(index) }
                        }.semantics { selected = pager.currentPage == index },
                        contentAlignment = Alignment.Center,
                    ) {
                        val current = pager.targetPage == index
                        Text(
                            label,
                            color = if (current) colors.foreground else colors.mutedFg,
                            fontSize = 15.sp,
                            fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth()) {
                HorizontalDivider(color = colors.border, thickness = 0.5.dp)
                Box(
                    Modifier.fillMaxWidth(1f / tabs.size).graphicsLayer {
                        translationX = size.width * (pager.currentPage + pager.currentPageOffsetFraction)
                        translationY = -size.height
                    },
                    contentAlignment = Alignment.Center,
                ) { Box(Modifier.size(width = 56.dp, height = 4.dp).background(colors.primary, CircleShape)) }
            }
        }
        // Keeps the clock readable while the bars are away.
        Box(Modifier.fillMaxWidth().height(statusBar).background(colors.background))
    }
}

@Composable
private fun TopBar(home: HomeActions, onMark: () -> Unit) {
    val colors = Margin.colors
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().height(BAR).padding(horizontal = 8.dp)) {
        Box(Modifier.align(Alignment.Center).size(BAR).clip(CircleShape).clickable(onClickLabel = "Go to top", onClick = onMark), contentAlignment = Alignment.Center) { Mark() }
        Box(Modifier.align(Alignment.CenterEnd)) {
            TapIcon(Icons.Outlined.MoreVert, "Menu", 20.dp, colors.foreground, Modifier.size(44.dp)) { open = true }
            DropdownMenu(open, onDismissRequest = { open = false }, containerColor = if (colors.dark) colors.muted else colors.card) {
                DropdownMenuItem(text = { Text("Paste link", fontSize = 15.sp) }, onClick = {
                    open = false
                    home.onPaste()
                })
                DropdownMenuItem(text = { Text("Open file", fontSize = 15.sp) }, onClick = {
                    open = false
                    home.onOpenFile()
                })
            }
        }
    }
}

@Composable
private fun PostList(state: LazyListState, padding: PaddingValues, content: LazyListScope.() -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = padding, content = content)
}

private fun LazyListScope.posts(posts: List<FeedPost>, model: FeedModel, actions: PostActions) {
    items(posts, key = { it.id }, contentType = { "post" }) { post -> PostRow(post, model.isSaved(post), actions) }
}

@Composable
private fun FreshPill(model: FeedModel, actions: PostActions, onClick: () -> Unit) {
    val colors = Margin.colors
    // Holds the last number while the pill animates out.
    var count by remember { mutableStateOf(model.fresh) }
    if (model.fresh > 0) count = model.fresh
    Row(
        Modifier.shadow(6.dp, CircleShape).clip(CircleShape).background(colors.primary).clickable(role = Role.Button, onClick = onClick)
            .padding(start = 12.dp, end = 16.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Outlined.ArrowUpward, contentDescription = null, tint = colors.primaryFg, modifier = Modifier.size(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
            model.posts.take(count).distinctBy { it.author.handle }.take(3).forEach { Avatar(it.author, 22.dp, actions.connection) }
        }
        Text(if (count == 1) "1 new post" else "$count new posts", color = colors.primaryFg, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun End() {
    val colors = Margin.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("You're all caught up", color = colors.foreground, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text("That's everything picked for you.", color = colors.mutedFg, fontSize = 14.sp)
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(28.dp), color = Margin.colors.primary, strokeWidth = 3.dp)
    }
}

@Composable
private fun Empty(title: String, body: String, inset: Dp = 32.dp) {
    val colors = Margin.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 48.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = colors.foreground, fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Start)
        Text(body, color = colors.mutedFg, fontSize = 15.sp, lineHeight = 20.sp)
    }
}
