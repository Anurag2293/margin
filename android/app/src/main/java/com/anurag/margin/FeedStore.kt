package com.anurag.margin

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** The feed's files on the phone, and the calls that refresh them. */
class FeedStore(private val context: Context) {
    private val feedFile = File(context.filesDir, "feed.json")
    private val savedFile = File(context.filesDir, "saved.json")
    private val prefs = context.getSharedPreferences("connection", Context.MODE_PRIVATE)

    @Volatile
    var connection: Connection? = run {
        val origin = prefs.getString("origin", null)
        val key = prefs.getString("key", null)
        if (origin != null && key != null) Connection(origin, key) else null
    }
        private set

    /** Adds the key to requests for the feed's own site, and to nothing else. */
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .addInterceptor { chain ->
            val request = chain.request()
            val current = connection
            chain.proceed(
                if (current != null && request.header("Authorization") == null && request.url.toString().startsWith("${current.origin}/api/")) {
                    request.newBuilder().header("Authorization", "Bearer ${current.key}").build()
                } else {
                    request
                },
            )
        }
        .build()

    fun cached(): List<FeedPost> = try {
        FeedParser.parse(feedFile.readText())
    } catch (_: Exception) {
        emptyList()
    }

    /** Keeps the connection only once the feed answers to it, so a bad link cannot replace a good one. */
    fun connect(next: Connection): List<FeedPost> {
        val posts = fetch(next, etag = null)!!
        connection = next
        prefs.edit().putString("origin", next.origin).putString("key", next.key).apply()
        return posts
    }

    /** The latest posts, or null when nothing has changed. */
    fun refresh(): List<FeedPost>? {
        val current = connection ?: return null
        return fetch(current, etag = prefs.getString("etag", null).takeIf { feedFile.exists() })
    }

    private fun fetch(from: Connection, etag: String?): List<FeedPost>? {
        val request = Request.Builder().url("${from.origin}/api/feed").header("Authorization", "Bearer ${from.key}")
        if (etag != null) request.header("If-None-Match", etag)
        client.newCall(request.build()).execute().use { response ->
            if (response.code == 304) return null
            if (response.code == 401) throw IOException("That feed key does not work. Open your setup link again.")
            if (!response.isSuccessful) throw IOException("The feed answered ${response.code}. Try again in a bit.")
            val json = response.body!!.string()
            val posts = try {
                FeedParser.parse(json)
            } catch (_: Exception) {
                throw IOException("The feed sent something Margin could not read.")
            }
            replace(feedFile, json)
            prefs.edit().putString("etag", response.header("ETag")).apply()
            return posts
        }
    }

    fun saved(): List<FeedPost> = try {
        val array = JSONArray(savedFile.readText())
        (0 until array.length()).mapNotNull { index ->
            val item = array.getJSONObject(index)
            val snapshot = item.optString("snapshot")
            if (snapshot.isEmpty()) FeedParser.post(item.getJSONObject("post"))
            else (SnapshotParser.parse(snapshot) as? ParseResult.Ok)?.snapshot?.toFeedPost(item.getString("id"))
        }
    } catch (_: Exception) {
        emptyList()
    }

    fun writeSaved(posts: List<FeedPost>) {
        val array = JSONArray()
        for (post in posts) {
            when {
                post.snapshot != null -> array.put(JSONObject().put("id", post.id).put("snapshot", SnapshotJson.canonical(post.snapshot)))
                post.raw != null -> array.put(JSONObject().put("post", JSONObject(post.raw)))
            }
        }
        replace(savedFile, array.toString())
    }

    private fun replace(file: File, text: String) {
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(text)
        temp.renameTo(file)
    }
}
