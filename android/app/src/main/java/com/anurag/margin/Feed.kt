package com.anurag.margin

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder

data class Author(
    val name: String,
    val handle: String,
    val avatar: String? = null,
    val verified: Boolean = false,
    /** Only a snapshot carries these details. */
    val profile: Profile? = null,
)

data class PostLink(val text: String, val href: String)

data class PostMedia(
    val kind: MediaKind,
    /** Missing for a snapshot, which only describes its media. */
    val image: String? = null,
    val video: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0,
    val alt: String? = null,
)

data class Counts(val replies: Long? = null, val reposts: Long? = null, val likes: Long? = null, val views: Long? = null)

/** One post as the screens draw it, whether it came from the feed or from a snapshot. */
data class FeedPost(
    val id: String,
    val url: String?,
    val author: Author,
    val text: String,
    val links: List<PostLink> = emptyList(),
    val media: List<PostMedia> = emptyList(),
    val createdAt: String? = null,
    val replyTo: String? = null,
    val counts: Counts = Counts(),
    val quote: FeedPost? = null,
    val note: String? = null,
    val snapshot: Snapshot? = null,
    /** The JSON this came from, so a saved copy outlives the feed. */
    val raw: String? = null,
)

object FeedParser {
    fun parse(json: String): List<FeedPost> {
        val posts = JSONObject(json).getJSONArray("posts")
        return objects(posts).mapNotNull(::post).distinctBy { it.id }
    }

    /** One odd post is left out rather than hiding the whole feed. */
    fun post(value: JSONObject): FeedPost? = try {
        body(value)?.copy(
            note = value.text("note"),
            quote = value.optJSONObject("quote")?.let(::body),
            counts = value.optJSONObject("counts").let { counts ->
                Counts(counts.count("replies"), counts.count("reposts"), counts.count("likes"), counts.count("views"))
            },
        )
    } catch (_: Exception) {
        null
    }

    private fun body(value: JSONObject): FeedPost? {
        val author = value.optJSONObject("author") ?: return null
        val handle = author.text("handle") ?: return null
        return FeedPost(
            id = value.text("id") ?: return null,
            url = value.text("url"),
            author = Author(
                name = author.text("name") ?: handle,
                handle = handle,
                avatar = author.text("avatar"),
                verified = author.optBoolean("verified"),
            ),
            text = value.optString("text"),
            links = objects(value.optJSONArray("links")).mapNotNull {
                PostLink(it.text("text") ?: return@mapNotNull null, it.text("href") ?: return@mapNotNull null)
            },
            media = objects(value.optJSONArray("media")).mapNotNull(::media),
            createdAt = value.text("createdAt"),
            replyTo = value.text("replyTo"),
            raw = value.toString(),
        )
    }

    private fun media(value: JSONObject): PostMedia? {
        val kind = MediaKind.entries.find { it.key == value.optString("kind") } ?: return null
        return PostMedia(
            kind = kind,
            image = value.text("image") ?: return null,
            video = value.text("video"),
            width = value.optInt("width"),
            height = value.optInt("height"),
            durationMs = value.optLong("durationMs"),
            alt = value.text("alt"),
        )
    }

    private fun objects(array: JSONArray?): List<JSONObject> =
        if (array == null) emptyList() else (0 until array.length()).mapNotNull(array::optJSONObject)

    private fun JSONObject.text(key: String): String? = (opt(key) as? String)?.takeIf { it.isNotEmpty() }

    private fun JSONObject?.count(key: String): Long? = (this?.opt(key) as? Number)?.toLong()?.takeIf { it >= 0 }
}

fun Snapshot.toFeedPost(id: String): FeedPost = FeedPost(
    id = id,
    url = post.sourceUrl,
    author = Author(post.authorName, post.authorHandle, post.profile?.avatar, post.profile?.verified == true, post.profile),
    text = post.text,
    media = post.media.map { PostMedia(it.kind, alt = it.alt) },
    createdAt = post.createdAt,
    quote = post.quote?.let { Snapshot(it, example).toFeedPost("$id/quote") },
    snapshot = this,
)

/** Splits text into plain runs and links: first the ones the feed names, then any https address in the rest. */
fun textParts(text: String, links: List<PostLink>): List<TextPart> {
    val parts = mutableListOf<TextPart>()
    var cursor = 0
    for (link in links) {
        val at = text.indexOf(link.text, cursor)
        if (at < 0 || link.text.isEmpty()) continue
        parts += Linkify.split(text.substring(cursor, at))
        val host = try {
            URI(link.href).takeIf { it.scheme.equals("https", true) || it.scheme.equals("http", true) }?.host
        } catch (_: Exception) {
            null
        }
        parts += if (host == null || Urls.isBlockedHost(host)) TextPart.Blocked(link.text) else TextPart.Link(link.text, link.href)
        cursor = at + link.text.length
    }
    parts += Linkify.split(text.substring(cursor))
    return parts
}

/** Where the feed lives and the key that reads it. */
data class Connection(val origin: String, val key: String) {
    /** Pictures and videos come through the feed's own site, so the phone never contacts X. */
    fun media(url: String): String = "$origin/api/media?u=${URLEncoder.encode(url, "UTF-8")}"

    companion object {
        private val link = Regex("""^(https?)://([^/?#\s]+)/?#feed\.([A-Za-z0-9_-]{16,200})$""")

        /** Reads a setup link. Only Margin's own sites are accepted, apart from debug builds. */
        fun parse(text: String, anyHost: Boolean): Connection? {
            val (scheme, host, key) = link.matchEntire(text.trim())?.destructured ?: return null
            if (!anyHost && (scheme != "https" || host.lowercase() !in Share.hosts)) return null
            return Connection("$scheme://${host.lowercase()}", key)
        }
    }
}

/** X serves each photo in several sizes. */
fun sizedPhoto(url: String, size: String): String =
    if (url.startsWith("https://pbs.twimg.com/media/") && '?' !in url) "$url?name=$size" else url
