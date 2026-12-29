# Margin

A timeline of posts from X that someone picked for you, without the rest of X. The Android app shows the picks the way X would: photos, videos, quotes, and counts, in a list that ends.

The website has two jobs. It is the small backend that holds the feed, and it is still a quiet reader page for one post handed over as a snapshot.

Neither the app nor the reader page requests `x.com`, `twitter.com`, `t.co`, or `twimg.com`. If those names are blocked on purpose, they stay blocked. Only the backend contacts X, and only for the pictures and videos of posts that were picked.

## Run it

```bash
npm install
npm run dev
```

Open [http://127.0.0.1:43123](http://127.0.0.1:43123).

```bash
npm test
npm run test:e2e
```

The browser tests use Chromium. The first `npm run test:e2e` needs `npx playwright install chromium`.

## Android app

`android/` is a native Kotlin + Jetpack Compose app. It makes requests only to the feed's own site.

- **For you** is the feed. It is kept on the phone, so it opens at once and works offline. New posts wait behind a pill while you read. **Saved** keeps posts even after they leave the feed. **Opened** lists the reader links you opened.
- Tapping a reader link in any app opens the post in Margin. Sharing a message that contains a reader link, or a `.json` file, to Margin works too.
- When a snapshot includes a profile, tap its author to see it.

On the phone, Margin updates through [Ferry](https://github.com/Anurag2293/mac-tools/tree/main/ferry), which checks this repo's releases about every 15 minutes: every push to `main` that touches `android/` publishes a GitHub Release tagged `android-v<versionName>` with the signed APK (`.github/workflows/android-release.yml`). A pull request builds the same APK as a workflow artifact without publishing. `versionCode` is the HEAD commit's time in seconds since 2026-01-01 UTC, the same for CI and local builds, so a later merge always outranks an earlier build.

For a quick local install instead:

```bash
ferry adb connect        # once, if adb is not connected
android/install.sh       # unit tests, signed release build, install, link handling
```

To run only the Android unit tests (no phone needed), run `cd android && ./gradlew testDebugUnitTest --offline`. On Apple silicon, point `JAVA_HOME` at an arm64 JDK first (`export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home`): with an x86_64 JDK on `PATH`, the build script's `git` call fails and Gradle stops. The tests port the web suite's linkify, URL, snapshot, and share-link cases to Kotlin, so a change to parsing on one side should be mirrored on the other.

The release key is `~/.config/margin/release.keystore` (passwords in `keystore.properties` next to it). CI gets the same key from the repository secrets `MARGIN_KEYSTORE_B64` and `MARGIN_KEYSTORE_PASSWORD`, and refuses to publish an APK signed with any other key. Do not delete it: a new key means uninstalling the app first, and `public/.well-known/assetlinks.json` lists its fingerprint. Until that file is deployed, `install.sh` turns on link handling for the two Margin hosts over adb.

## The feed

The feed is one private JSON file in Vercel Blob, newest pick first, up to 300 posts. A curator that can read X, such as an AI assistant on a daily schedule, sends whole posts:

```bash
node scripts/feed.mjs add < picks.json
node scripts/feed.mjs list
node scripts/feed.mjs remove 1234567890123456789
```

`picks.json` is a list of up to 25 posts. Only `url`, `author.name`, and `text` are required.

```json
[
  {
    "url": "https://x.com/ada_example/status/1234567890123456789",
    "note": "Shown above the post: why it was picked, up to 280 characters",
    "author": {
      "name": "Ada M. Example",
      "handle": "ada_example",
      "avatar": "https://pbs.twimg.com/profile_images/1/a_normal.jpg",
      "verified": true
    },
    "text": "The full text, line breaks kept. Notes: blog.example/notes",
    "createdAt": "2026-12-24T01:02:03Z",
    "replyTo": "poet_example",
    "links": [{ "text": "blog.example/notes", "href": "https://blog.example/notes" }],
    "media": [
      { "kind": "photo", "image": "https://pbs.twimg.com/media/abc.jpg", "width": 1200, "height": 800, "alt": "A desk" },
      { "kind": "video", "image": "https://pbs.twimg.com/thumb.jpg", "video": "https://video.twimg.com/v.mp4", "width": 720, "height": 1280, "durationMs": 9000 }
    ],
    "counts": { "replies": 3, "reposts": 12, "likes": 240, "views": 3400 },
    "quote": { "url": "https://x.com/poet_example/status/1", "author": { "name": "Quoted Poet" }, "text": "One level of quote." }
  }
]
```

- `text` is what the post reads as. For a long post, send all of it, not the first 280 characters. Replace each `t.co` address with the readable one and list it in `links`. `t.co` addresses at the very end are dropped, since they point at the post's own media or quote.
- `media` holds up to 4 items. For a video or `gif`, `image` is its still and `video` is an mp4, about 720p.
- Each post is accepted or refused on its own, with the reason. Adding a post again refreshes it in place.

| Setting | Where | Purpose |
| --- | --- | --- |
| `FEED_WRITE_KEY` | Vercel | Adds and removes posts. Also `writeKey` in `~/.config/margin/feed.json`, next to `origin`, for the script. |
| `FEED_READ_KEY` | Vercel | Reads the feed. Letters, numbers, `-`, and `_`, 16 to 200 characters. Opening `{origin}/#feed.{key}` on the phone connects the app. |
| Blob store | Vercel | Connect a private Blob store to the project. |
| `FEED_FILE` | local only | A file path to use instead of Vercel Blob. |

`GET`, `POST`, and `DELETE /api/feed` do the same over HTTP with `Authorization: Bearer {key}`. `/api/media?u=` streams one picture or video, from X's two media hosts only.

## How to read a post

1. Paste snapshot JSON or a reader link, upload or drop the `.json` file, or open a reader link. Pasting into the empty box opens the post right away.
2. Or press **Try the example**. That post is invented. It is marked on the page, and it is not from X.

Pasting `https://x.com/someone/status/123` explains why nothing can be shown. The page does not invent the missing text.

**Source on X** is optional. It asks first, and it tells you that X is blocked. Choosing **Stay here** leaves you on Margin.

Pictures, video, GIF, and audio are described, not fetched. If the snapshot includes a written description, that description is shown.

## Snapshot format

Version 1. The JSON Schema is `schema/single-post-snapshot.v1.json`. The running app is the validator: unknown fields are ignored, except URL fields on media, which are rejected.

```json
{
  "format": "single-post-snapshot",
  "version": 1,
  "post": {
    "authorName": "Ada M. Example",
    "authorHandle": "ada_example",
    "text": "Full text, with line breaks kept.",
    "createdAt": "2026-01-15T18:04:00.000Z",
    "sourceUrl": "https://x.com/ada_example/status/1234567890123456789",
    "lang": "en",
    "quote": {
      "authorName": "Quoted Poet",
      "authorHandle": "poet_example",
      "text": "One level of quote. No quote inside a quote."
    },
    "media": [
      { "kind": "photo", "alt": "Window light on a desk" }
    ],
    "profile": {
      "avatar": "data:image/jpeg;base64,/9j/4AAQ...",
      "bio": "Distributed systems and coffee.",
      "location": "Tokyo",
      "website": "https://example.com",
      "joinedAt": "2014-03",
      "followers": 12400,
      "following": 318,
      "posts": 9001,
      "verified": true
    }
  }
}
```

| Field | Required | Rule |
| --- | --- | --- |
| `format` | yes | Exactly `single-post-snapshot`. |
| `version` | yes | Number `1`, not the string `"1"`. |
| `example` | no | `true` shows an “invented example” banner. Omit it for a real post. |
| `post.authorName` | yes | 1–50 characters after trimming. |
| `post.authorHandle` | yes | 1–15 letters, numbers, or underscores. A leading `@` is accepted and removed. |
| `post.text` | yes | Up to 12,000 UTF-16 code units. Line breaks stay. Empty text is allowed only when `media` is present. |
| `post.createdAt` | no | ISO-8601 with a time, such as `2026-04-02T16:30:00.000Z`. Omit it when the time is unknown. |
| `post.sourceUrl` | no | `https://x.com/{handle}/status/{id}` or the `twitter.com` / `mobile.twitter.com` / `/i/web/status/{id}` forms. Query, hash, and `/photo/1` are dropped. Any other address is rejected. |
| `post.lang` | no | A short language tag such as `en` or `pt-BR`. |
| `post.quote` | no | Same fields as a post, except it cannot contain another `quote`. |
| `post.profile` | no | What the author's profile showed when the snapshot was made. Every field is optional; see below. `post.quote.profile` works the same way. |
| `post.media` | no | At most 4 items. `kind` is `photo`, `video`, `gif`, or `audio`. `alt` is optional text up to 1,000 characters. `url`, `src`, `href`, `source`, `previewUrl`, and `poster` are rejected. |

### Profile

Tapping the author opens their profile. Margin never looks a profile up on X, so it shows only what the snapshot carries.

| Field | Rule |
| --- | --- |
| `avatar` | A `data:image/jpeg`, `png`, or `webp` URI in base64, at most 20,000 characters. A remote URL is rejected. A 96×96 JPEG or WebP at about quality 70 is 2–4 KB. |
| `bio` | Up to 500 characters. Line breaks stay. |
| `location` | Up to 100 characters. |
| `website` | An `https://` link, up to 300 characters, without credentials or a port. An X address is shown as text. |
| `joinedAt` | `YYYY-MM`, `YYYY-MM-DD`, or an ISO-8601 time. Shown as "Joined March 2014". |
| `followers`, `following`, `posts` | Whole numbers, zero or more. |
| `verified` | `true` shows a badge. |

The whole JSON file must be at most **48 KB** of UTF-8. Leading and trailing whitespace is removed. NUL and other control characters are stripped. A BOM is ignored.

Text is shown as text. It is not HTML.

## Reader links

A reader link carries the snapshot in the URL fragment. The fragment is not sent to the server.

```text
{origin}/#s1.{token}
```

`token` is unpadded base64url of **raw deflate** (RFC 1951, no zlib header and no gzip header) of the UTF-8 JSON.

- Node: `zlib.deflateRawSync(buffer).toString("base64url")`
- Python: `zlib.compressobj(wbits=-15)`, then `base64.urlsafe_b64encode(raw).rstrip(b"=")`
- Browser: `CompressionStream("deflate-raw")`, then base64url

Tokens are not byte-identical across compressors. Readers inflate the token; they do not compare it as a hash of the JSON. The token may be at most **24,000** characters. Past that, send the `.json` file instead. Unpacking stops at 48 KB so a tiny token cannot expand without limit.

From this repo:

```bash
node scripts/reader-link.mjs http://127.0.0.1:43123 < post.json
```

The script checks that the input is JSON within the size limit. The page checks the fields.

Key order does not matter. `https://x.com/...` inside the post text is shown as text and is not a link. Other default-port `https://` links can be opened. `javascript:`, credentials, and non-default ports are not links.

## What the reader page will not do

- No account, cookies, API key, or paid service.
- No request to X, from the page or from a server, to fill in a missing post. The feed's posts are sent in by its curator.
- No timeline, recommendations, trending, infinite scroll, notifications, or embeds.
- No remote image, video, or audio, including from a CDN. A profile picture is shown only when the snapshot embeds it as data.
- No HTML from the snapshot, and no fetch of a URL the snapshot mentions.

Share links contain the post text. Anyone with the link can read it. The fragment is visible in the browser even though it is not sent with the HTTP request.
