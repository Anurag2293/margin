package com.anurag.margin.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.anurag.margin.Connection
import com.anurag.margin.FeedPost
import com.anurag.margin.MediaKind
import com.anurag.margin.PostMedia
import com.anurag.margin.sizedPhoto
import kotlinx.coroutines.launch

/** What a post can do, wherever it is shown. */
class PostActions(
    val connection: Connection?,
    val onOpen: (FeedPost) -> Unit,
    val onMedia: (FeedPost, Int) -> Unit,
    val onSave: (FeedPost) -> Unit,
    val onShare: (FeedPost) -> Unit,
    val onCopyLink: (FeedPost) -> Unit,
    val onSource: (String) -> Unit,
    val onSaveJson: (FeedPost) -> Unit,
)

@Composable
fun PostRow(post: FeedPost, saved: Boolean, actions: PostActions, onRemove: (() -> Unit)? = null) {
    val colors = Margin.colors
    Column(Modifier.fillMaxWidth().clickable { actions.onOpen(post) }) {
        post.note?.let { NoteLine(it, Modifier.padding(start = 34.dp, end = 16.dp, top = 10.dp)) }
        Row(
            Modifier.padding(start = 16.dp, end = 16.dp, top = if (post.note == null) 12.dp else 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Avatar(post.author, 40.dp, actions.connection)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NameLine(post, 15, Modifier.weight(1f))
                    PostMenu(post, actions, onRemove)
                }
                ReplyLine(post)
                if (post.text.isNotEmpty()) FoldedText(post, 10)
                MediaBlock(post, actions, Modifier.padding(top = 10.dp))
                post.quote?.let { QuoteCard(it, actions, Modifier.padding(top = 10.dp)) }
                ActionRow(post, saved, actions, Modifier.padding(top = 4.dp))
            }
        }
        HorizontalDivider(color = colors.border, thickness = 0.5.dp)
    }
}

@Composable
fun NoteLine(note: String, modifier: Modifier = Modifier) {
    val colors = Margin.colors
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Filled.AutoAwesome, contentDescription = "Why this was picked", tint = colors.mutedFg, modifier = Modifier.padding(top = 1.dp).size(14.dp))
        Text(note, color = colors.mutedFg, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun NameLine(post: FeedPost, size: Int, modifier: Modifier = Modifier) {
    val colors = Margin.colors
    val age = remember(post.createdAt) { formatAge(post.createdAt) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            post.author.name,
            color = colors.foreground,
            fontWeight = FontWeight.Bold,
            fontSize = size.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (post.author.verified) {
            Spacer(Modifier.width(3.dp))
            VerifiedBadge(16.dp)
        }
        Text(
            " @${post.author.handle}" + if (age != null) " · $age" else "",
            color = colors.mutedFg,
            fontSize = size.sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
fun ReplyLine(post: FeedPost) {
    val handle = post.replyTo ?: return
    Text("Replying to @$handle", color = Margin.colors.mutedFg, fontSize = 14.sp)
}

/** Long posts fold after a few lines. Tapping anywhere opens the whole post. */
@Composable
private fun FoldedText(post: FeedPost, lines: Int) {
    val colors = Margin.colors
    var folded by remember(post.text) { mutableStateOf(false) }
    Text(
        rememberPostText(post.text, post.links),
        color = colors.foreground,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { folded = it.hasVisualOverflow },
    )
    if (folded) Text("Show more", color = colors.primary, fontSize = 15.sp, lineHeight = 20.sp)
}

@Composable
fun QuoteCard(quote: FeedPost, actions: PostActions, modifier: Modifier = Modifier) {
    val colors = Margin.colors
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.fillMaxWidth().clip(shape).border(0.75.dp, colors.border, shape).clickable { actions.onOpen(quote) }.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Avatar(quote.author, 20.dp, actions.connection)
            NameLine(quote, 14)
        }
        ReplyLine(quote)
        if (quote.text.isNotEmpty()) FoldedText(quote, 5)
        MediaBlock(quote, actions, Modifier.padding(top = 4.dp))
    }
}

@Composable
fun MediaBlock(post: FeedPost, actions: PostActions, modifier: Modifier = Modifier) {
    if (post.media.isEmpty()) return
    val connection = actions.connection
    if (connection == null || post.media.any { it.image == null }) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) { post.media.forEach { DescribedMedia(it) } }
        return
    }
    val shape = RoundedCornerShape(16.dp)
    val frame = modifier.fillMaxWidth().clip(shape).border(0.75.dp, Margin.colors.border, shape)
    val tile: @Composable (Int, Modifier) -> Unit = { index, tileModifier ->
        MediaTile(post.media[index], connection, tileModifier) { actions.onMedia(post, index) }
    }
    if (post.media.size == 1) {
        val media = post.media[0]
        val shown = if (media.width > 0 && media.height > 0) media.width.toFloat() / media.height else 16f / 9
        tile(0, frame.aspectRatio(shown.coerceIn(0.75f, 2.2f)))
        return
    }
    Row(frame.aspectRatio(16f / 9), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        val half = Modifier.weight(1f).fillMaxHeight()
        if (post.media.size == 4) MediaColumn(half) { tile(0, it); tile(2, it) } else tile(0, half)
        if (post.media.size == 2) tile(1, half) else MediaColumn(half) { tile(1, it); tile(if (post.media.size == 4) 3 else 2, it) }
    }
}

@Composable
private fun MediaColumn(modifier: Modifier, tiles: @Composable (Modifier) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) { tiles(Modifier.weight(1f).fillMaxWidth()) }
}

@Composable
private fun MediaTile(media: PostMedia, connection: Connection, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.background(Margin.colors.muted).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        AsyncImage(
            connection.media(sizedPhoto(media.image!!, "medium")),
            contentDescription = media.alt ?: media.kind.label,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (media.kind == MediaKind.PHOTO) return@Box
        Box(Modifier.size(54.dp).clip(CircleShape).background(Margin.colors.primary).border(3.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(32.dp))
        }
        val label = if (media.kind == MediaKind.GIF) "GIF" else media.durationMs.takeIf { it > 0 }?.let(::formatDuration)
        if (label != null) {
            Text(
                label,
                color = Color.White,
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.75f)).padding(horizontal = 5.dp, vertical = 2.dp),
            )
        }
    }
}

/** A snapshot carries only a description of its media. */
@Composable
private fun DescribedMedia(media: PostMedia) {
    val colors = Margin.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.muted).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val icon = when (media.kind) {
            MediaKind.PHOTO -> Icons.Outlined.HideImage
            MediaKind.AUDIO -> Icons.Outlined.AudioFile
            else -> Icons.Outlined.VideocamOff
        }
        Icon(icon, contentDescription = null, tint = colors.mutedFg, modifier = Modifier.size(18.dp))
        Text(
            media.alt ?: "${media.kind.label} not included in this link",
            color = colors.mutedFg,
            fontSize = 14.sp,
            lineHeight = 19.sp,
        )
    }
}

@Composable
fun ActionRow(post: FeedPost, saved: Boolean, actions: PostActions, modifier: Modifier = Modifier, icon: Dp = 18.dp, showViews: Boolean = true) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val counts = post.counts
        Count(Icons.Outlined.ChatBubbleOutline, counts.replies, "replies", icon)
        Count(Icons.Outlined.Repeat, counts.reposts, "reposts", icon)
        Count(Icons.Outlined.FavoriteBorder, counts.likes, "likes", icon)
        if (showViews) Count(Icons.Outlined.BarChart, counts.views, "views", icon)
        Spacer(Modifier.weight(0.01f))
        SaveButton(saved, icon) { actions.onSave(post) }
        TapIcon(Icons.Outlined.IosShare, "Share", icon, Margin.colors.mutedFg, Modifier.offset(x = 9.dp)) { actions.onShare(post) }
    }
}

@Composable
private fun RowScope.Count(icon: ImageVector, value: Long?, label: String, size: Dp) {
    if (value == null) return
    val colors = Margin.colors
    Row(
        Modifier.weight(1f).describe("${formatCount(value)} $label"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.mutedFg, modifier = Modifier.size(size))
        if (value > 0) Text(formatCount(value), color = colors.mutedFg, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
private fun SaveButton(saved: Boolean, size: Dp, onClick: () -> Unit) {
    val colors = Margin.colors
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val scale = remember { Animatable(1f) }
    val tint by animateColorAsState(if (saved) colors.primary else colors.mutedFg, label = "save")
    TapIcon(
        if (saved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
        if (saved) "Remove from saved" else "Save",
        size,
        tint,
        Modifier.graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        },
    ) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        onClick()
        scope.launch {
            scale.snapTo(0.6f)
            scale.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium))
        }
    }
}

@Composable
fun TapIcon(icon: ImageVector, label: String, size: Dp, tint: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(36.dp).clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = ripple(bounded = false, radius = 20.dp),
            role = Role.Button,
            onClickLabel = label,
            onClick = onClick,
        ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(size))
    }
}

@Composable
fun PostMenu(post: FeedPost, actions: PostActions, onRemove: (() -> Unit)? = null, size: Dp = 18.dp) {
    val colors = Margin.colors
    var open by remember { mutableStateOf(false) }
    Box(Modifier.offset(x = 9.dp)) {
        TapIcon(Icons.Outlined.MoreVert, "More", size, colors.mutedFg, Modifier.size(width = 36.dp, height = 24.dp)) { open = true }
        DropdownMenu(open, onDismissRequest = { open = false }, containerColor = if (colors.dark) colors.muted else colors.card) {
            @Composable
            fun Item(label: String, onClick: () -> Unit) = DropdownMenuItem(
                text = { Text(label, fontSize = 15.sp) },
                onClick = {
                    open = false
                    onClick()
                },
            )
            Item("Copy link") { actions.onCopyLink(post) }
            post.url?.let { url -> Item("Open on X") { actions.onSource(url) } }
            if (post.snapshot != null) Item("Save as JSON") { actions.onSaveJson(post) }
            if (onRemove != null) Item("Remove", onRemove)
        }
    }
}
