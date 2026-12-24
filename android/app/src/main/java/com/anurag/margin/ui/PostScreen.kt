package com.anurag.margin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anurag.margin.Author
import com.anurag.margin.FeedPost
import com.anurag.margin.Linkify
import com.anurag.margin.TextPart

/** One opened post. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostScreen(post: FeedPost, saved: Boolean, actions: PostActions, onBack: () -> Unit, onUrl: (String) -> Unit) {
    val colors = Margin.colors
    var person by remember { mutableStateOf<Author?>(null) }
    Column(Modifier.fillMaxSize().background(colors.background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(53.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TapIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back", 22.dp, colors.foreground, Modifier.size(48.dp), onBack)
            Text("Post", color = colors.foreground, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 32.dp)) {
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (post.snapshot?.example == true) Text("An invented example, not a real post.", color = colors.mutedFg, fontSize = 13.sp)
                post.note?.let { NoteLine(it) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val hasProfile = post.author.profile != null
                    Row(
                        Modifier.weight(1f).clickable(enabled = hasProfile, onClickLabel = "View profile", role = Role.Button) { person = post.author },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Avatar(post.author, 40.dp, actions.connection)
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    post.author.name, color = colors.foreground, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                                )
                                if (post.author.verified) VerifiedBadge()
                            }
                            Text("@${post.author.handle}", color = colors.mutedFg, fontSize = 15.sp)
                        }
                    }
                    PostMenu(post, actions, size = 20.dp)
                }
                ReplyLine(post)
                if (post.text.isNotEmpty()) {
                    SelectionContainer {
                        Text(rememberPostText(post.text, post.links), color = colors.foreground, fontSize = 17.sp, lineHeight = 24.sp)
                    }
                }
                MediaBlock(post, actions)
                post.quote?.let { QuoteCard(it, actions) }
                TimeLine(post)
            }
            HorizontalDivider(Modifier.padding(top = 12.dp), thickness = 0.5.dp, color = colors.border)
            ActionRow(post, saved, actions, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), icon = 21.dp, showViews = false)
            HorizontalDivider(thickness = 0.5.dp, color = colors.border)
        }
    }
    person?.let { shown ->
        ModalBottomSheet(
            onDismissRequest = { person = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = if (colors.dark) colors.muted else colors.card,
        ) { ProfileContent(shown, actions, onUrl) }
    }
}

@Composable
private fun TimeLine(post: FeedPost) {
    val colors = Margin.colors
    val time = formatPostTime(post.createdAt)
    val views = post.counts.views
    if (time == null && views == null) return
    Text(
        buildAnnotatedString {
            append(time.orEmpty())
            if (views != null) {
                if (time != null) append(" · ")
                withStyle(SpanStyle(color = colors.foreground, fontWeight = FontWeight.Bold)) { append(formatCount(views)) }
                append(" Views")
            }
        },
        color = colors.mutedFg,
        fontSize = 15.sp,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileContent(author: Author, actions: PostActions, onUrl: (String) -> Unit) {
    val colors = Margin.colors
    val profile = author.profile ?: return
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Avatar(author, 68.dp, actions.connection)
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(author.name, color = colors.foreground, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, modifier = Modifier.weight(1f, fill = false))
                if (author.verified) VerifiedBadge(20.dp)
            }
            Text("@${author.handle}", color = colors.mutedFg, fontSize = 15.sp)
        }
        profile.bio?.let { Text(rememberPostText(it, emptyList()), color = colors.foreground, fontSize = 15.sp, lineHeight = 20.sp) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            profile.location?.let { Fact(Icons.Outlined.Place, it) }
            profile.website?.let { site ->
                val link = Linkify.classify(site) as? TextPart.Link
                if (link == null) Fact(Icons.Outlined.Link, site)
                else Fact(Icons.Outlined.Link, site.removePrefix("https://").removePrefix("www.").trimEnd('/')) { onUrl(link.href) }
            }
            profile.joinedAt?.let { Fact(Icons.Outlined.CalendarMonth, "Joined ${formatJoined(it)}") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            listOf(profile.following to "Following", profile.followers to "Followers", profile.posts to "Posts").forEach { (value, label) ->
                if (value != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(formatCount(value), color = colors.foreground, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(label, color = colors.mutedFg, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun Fact(icon: ImageVector, text: String, onClick: (() -> Unit)? = null) {
    val colors = Margin.colors
    Row(
        if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.mutedFg, modifier = Modifier.size(16.dp))
        Text(text, color = if (onClick != null) colors.primary else colors.mutedFg, fontSize = 15.sp)
    }
}
