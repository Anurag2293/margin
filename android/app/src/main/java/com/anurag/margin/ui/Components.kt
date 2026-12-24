package com.anurag.margin.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.anurag.margin.Author
import com.anurag.margin.Connection
import com.anurag.margin.PostLink
import com.anurag.margin.TextPart
import com.anurag.margin.parseInstant
import com.anurag.margin.parseJoined
import com.anurag.margin.textParts
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale


/** Margin's mark: a page with a rule down its margin. */
@Composable
fun Mark(size: Dp = 28.dp) {
    val colors = Margin.colors
    Canvas(Modifier.size(size).describe("Margin")) {
        val unit = this.size.width / 32f
        drawRoundRect(colors.foreground, cornerRadius = CornerRadius(8 * unit))
        drawRoundRect(colors.primary, Offset(10 * unit, 6 * unit), Size(2 * unit, 20 * unit), CornerRadius(unit))
        listOf(10f to 10f, 15f to 10f, 20f to 6f).forEach { (y, w) ->
            drawRoundRect(colors.background, Offset(15 * unit, y * unit), Size(w * unit, 2 * unit), CornerRadius(unit))
        }
    }
}

private val hues = listOf(32f, 55f, 85f, 140f, 175f, 200f, 300f, 345f)

/** Draws the picture over the author's initials, which stay visible until it loads or if it never does. */
@Composable
fun Avatar(author: Author, size: Dp, connection: Connection?, modifier: Modifier = Modifier) {
    val picture = author.avatar
    val hue = hues[(author.handle.lowercase().fold(0) { h, c -> h * 31 + c.code } and Int.MAX_VALUE) % hues.size]
    val dark = Margin.colors.dark
    val bg = Color.hsl(hue, if (dark) 0.28f else 0.55f, if (dark) 0.28f else 0.84f)
    val fg = Color.hsl(hue, if (dark) 0.55f else 0.45f, if (dark) 0.86f else 0.3f)
    Box(modifier.size(size).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        val bitmap = remember(picture) { picture?.takeIf { it.startsWith("data:") }?.let(::decodeAvatar) }
        if (bitmap != null) {
            Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            return@Box
        }
        Text(initials(author.name), color = fg, fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.34f).sp)
        if (picture != null && connection != null && picture.startsWith("https://")) {
            AsyncImage(connection.media(picture), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

private fun decodeAvatar(dataUri: String): ImageBitmap? = try {
    val bytes = Base64.getDecoder().decode(dataUri.substringAfter("base64,"))
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val sample = avatarSampleSize(bounds.outWidth, bounds.outHeight)
    if (sample == 0) null
    else BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        ?.asImageBitmap()
} catch (_: Exception) {
    null
} catch (_: OutOfMemoryError) {
    null
}

/** Power-of-two sample size that brings an avatar down to at most [target] px a side; 0 rejects it. */
fun avatarSampleSize(width: Int, height: Int, target: Int = 512): Int {
    if (width <= 0 || height <= 0 || width > 16_384 || height > 16_384) return 0
    var sample = 1
    while (width / sample > target || height / sample > target) sample *= 2
    return sample
}

private fun initials(name: String): String {
    val words = name.replace(Regex("[^\\p{L}\\p{N}\\s]"), " ").split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return "?"
    val first = words.first().codePoints().findFirst().orElse('?'.code)
    val last = if (words.size > 1) words.last().codePoints().findFirst().orElse(0) else 0
    return buildString {
        appendCodePoint(first)
        if (last != 0) appendCodePoint(last)
    }.uppercase()
}

@Composable
fun VerifiedBadge(size: Dp = 16.dp) {
    Icon(
        Icons.Filled.Verified,
        contentDescription = "Verified",
        tint = Margin.colors.primary,
        modifier = Modifier.size(size),
    )
}

private val tags = Regex("""(?<![\p{L}\p{N}_@#/.&])[@#][\p{L}\p{N}_]+""")

@Composable
fun rememberPostText(text: String, links: List<PostLink>): AnnotatedString {
    val colors = Margin.colors
    return remember(text, links, colors) {
        val styles = TextLinkStyles(style = SpanStyle(color = colors.primary), pressedStyle = SpanStyle(background = colors.accent))
        buildAnnotatedString {
            for (part in textParts(text, links)) {
                when (part) {
                    is TextPart.Link -> withLink(LinkAnnotation.Url(part.href, styles)) { append(part.value) }
                    is TextPart.Blocked -> withStyle(SpanStyle(color = colors.mutedFg)) { append(part.value) }
                    is TextPart.Plain -> {
                        val start = length
                        append(part.value)
                        for (tag in tags.findAll(part.value)) {
                            addStyle(SpanStyle(color = colors.primary), start + tag.range.first, start + tag.range.last + 1)
                        }
                    }
                }
            }
        }
    }
}

fun Modifier.describe(text: String) = semantics { contentDescription = text }

private val clock = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
private val sameYear = DateTimeFormatter.ofPattern("MMM d", Locale.US)
private val otherYear = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
private val joinedFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)

/** "h:mm a · MMM d, yyyy", as under an opened post. */
fun formatPostTime(value: String?): String? {
    val local = value?.let(::parseInstant)?.atZoneSameInstant(ZoneId.systemDefault()) ?: return null
    return "${clock.format(local)} · ${otherYear.format(local)}"
}

/** "now", "5m", "3h", then the date, as beside a name in the timeline. */
fun formatAge(value: String?, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String? {
    val time = value?.let(::parseInstant)?.atZoneSameInstant(zone) ?: return null
    val minutes = Duration.between(time.toInstant(), now).toMinutes()
    return when {
        minutes < 1 -> "now"
        minutes < 60 -> "${minutes}m"
        minutes < 24 * 60 -> "${minutes / 60}h"
        time.year == now.atZone(zone).year -> sameYear.format(time)
        else -> otherYear.format(time)
    }
}

fun formatDuration(millis: Long): String {
    val seconds = (millis + 500) / 1_000
    val rest = "%02d:%02d".format(Locale.US, seconds / 60 % 60, seconds % 60).removePrefix("0")
    return if (seconds >= 3_600) "${seconds / 3_600}:%02d:%02d".format(Locale.US, seconds / 60 % 60, seconds % 60) else rest
}

fun formatJoined(value: String): String {
    val date = parseJoined(value.take(7)) ?: return value
    return joinedFormat.format(date)
}

fun formatCount(value: Long): String {
    fun scaled(divisor: Double, suffix: String): String {
        val number = value / divisor
        val text = if (number >= 100) "%.0f".format(Locale.US, number) else "%.1f".format(Locale.US, number)
        return text.removeSuffix(".0") + suffix
    }
    return when {
        value < 1_000 -> value.toString()
        value < 999_950 -> scaled(1_000.0, "K")
        value < 999_950_000 -> scaled(1_000_000.0, "M")
        else -> scaled(1_000_000_000.0, "B")
    }
}
