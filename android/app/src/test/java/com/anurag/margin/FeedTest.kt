package com.anurag.margin

import com.anurag.margin.ui.formatAge
import com.anurag.margin.ui.formatDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class FeedTest {
    private val full = """
        {"version":1,"updatedAt":"x","posts":[
          {"id":"1","url":"https://x.com/ada/status/1","addedAt":"x","note":"why",
           "author":{"name":"Ada","handle":"ada","avatar":"https://pbs.twimg.com/a.jpg","verified":true},
           "text":"see a.example/1","createdAt":"2026-12-24T01:02:03.000Z",
           "links":[{"text":"a.example/1","href":"https://a.example/1"}],
           "media":[{"kind":"photo","image":"https://pbs.twimg.com/media/p.jpg","width":4,"height":3},{"kind":"hologram","image":"x"},{"kind":"video"}],
           "counts":{"replies":0,"likes":1200},
           "quote":{"id":"2","url":"https://x.com/bob/status/2","author":{"name":"Bob","handle":"bob"},"text":"quoted"}},
          {"id":"3","text":"no author"}, 7,
          {"id":"1","author":{"handle":"dup"},"text":"repeat"},
          {"id":"4","author":{"handle":"cat"},"text":""}
        ]}
    """

    @Test
    fun readsAFeedAndSkipsPostsItCannotShow() {
        val posts = FeedParser.parse(full)
        assertEquals(listOf("1", "4"), posts.map { it.id })
        val post = posts[0]
        assertEquals(Author("Ada", "ada", "https://pbs.twimg.com/a.jpg", verified = true), post.author)
        assertEquals(listOf(PostMedia(MediaKind.PHOTO, "https://pbs.twimg.com/media/p.jpg", width = 4, height = 3)), post.media)
        assertEquals(Counts(replies = 0, likes = 1200), post.counts)
        assertEquals("quoted", post.quote?.text)
        assertEquals("cat", posts[1].author.name)
    }

    @Test
    fun aSavedPostAndItsQuoteReadBackTheSame() {
        val post = FeedParser.parse(full)[0]
        assertEquals(post, FeedParser.post(org.json.JSONObject(post.raw!!)))
        assertEquals(post.quote, FeedParser.post(org.json.JSONObject(post.quote!!.raw!!)))
    }

    @Test
    fun aSnapshotsQuoteCanStandAlone() {
        val snapshot = Snapshot(Post("Ada", "ada", "hi", quote = Post("Bob", "bob", "yo", sourceUrl = "https://x.com/bob/status/2")))
        val quote = snapshot.toFeedPost("k").quote!!
        assertEquals("k/quote", quote.id)
        assertEquals(Snapshot(snapshot.post.quote!!), quote.snapshot)
    }

    @Test
    fun namedLinksOpenInOrderAndXLinksDoNot() {
        val links = listOf(
            PostLink("a.example", "https://a.example/1"),
            PostLink("a.example", "http://a.example/2"),
            PostLink("x.com/bob", "https://x.com/bob"),
            PostLink("bad", "javascript:alert(1)"),
            PostLink("missing", "https://b.example"),
        )
        assertEquals(
            listOf(
                TextPart.Link("a.example", "https://a.example/1"),
                TextPart.Plain(" "),
                TextPart.Link("a.example", "http://a.example/2"),
                TextPart.Plain(" "),
                TextPart.Blocked("x.com/bob"),
                TextPart.Plain(" "),
                TextPart.Blocked("bad"),
                TextPart.Plain(" "),
                TextPart.Link("https://c.example", "https://c.example"),
            ),
            textParts("a.example a.example x.com/bob bad https://c.example", links),
        )
    }

    @Test
    fun setupLinksOnlyConnectToMargin() {
        val key = "abcdefghijklmnop_-12"
        assertEquals(Connection(Share.ORIGIN, key), Connection.parse(" ${Share.ORIGIN}/#feed.$key\n", anyHost = false))
        for (bad in listOf("https://evil.example/#feed.$key", "http://margin-eight-fawn.vercel.app/#feed.$key", "${Share.ORIGIN}/#feed.short", "${Share.ORIGIN}/#s1.$key",
            "https://margin-eight-fawn.vercel.app@evil.example/#feed.$key")) {
            assertNull(bad, Connection.parse(bad, anyHost = false))
        }
        assertEquals("http://10.0.2.2:9", Connection.parse("http://10.0.2.2:9/#feed.$key", anyHost = true)?.origin)
    }

    @Test
    fun mediaGoesThroughTheFeedsOwnSite() {
        assertEquals(
            "https://m.example/api/media?u=https%3A%2F%2Fpbs.twimg.com%2Fmedia%2Fp.jpg%3Fname%3Dmedium",
            Connection("https://m.example", "k").media(sizedPhoto("https://pbs.twimg.com/media/p.jpg", "medium")),
        )
        assertEquals("https://pbs.twimg.com/ext_tw_video_thumb/1.jpg", sizedPhoto("https://pbs.twimg.com/ext_tw_video_thumb/1.jpg", "medium"))
    }

    @Test
    fun agesAndDurations() {
        val now = Instant.parse("2026-12-25T00:00:00Z")
        fun age(value: String) = formatAge(value, now, ZoneId.of("Asia/Tokyo"))
        assertEquals("now", age("2026-12-25T00:00:30Z"))
        assertEquals("59m", age("2026-12-24T23:00:30Z"))
        assertEquals("23h", age("2026-12-24T00:30:00Z"))
        assertEquals("Dec 24", age("2026-12-23T23:59:00Z"))
        assertEquals("Dec 31, 2025", age("2025-12-31T00:00:00Z"))
        assertNull(formatAge(null))
        assertEquals("0:09", formatDuration(9_000))
        assertEquals("12:05", formatDuration(725_000))
        assertEquals("1:02:03", formatDuration(3_723_000))
    }
}
