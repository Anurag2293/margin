import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import path from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { buildPost, mergeFeed, parsePicks } from "@/lib/feed/add";
import { lookupPost, parseLookup } from "@/lib/feed/lookup";
import { mediaTarget } from "@/lib/feed/media";
import { emptyFeed, FEED_LIMITS, type Feed, type FeedPost } from "@/lib/feed/types";
import { DELETE, GET, POST } from "@/app/api/feed/route";
import { GET as MEDIA } from "@/app/api/media/route";

const user = {
  name: "Ada Example",
  screen_name: "ada_example",
  profile_image_url_https: "https://pbs.twimg.com/profile_images/1/a_normal.jpg",
  is_blue_verified: true,
};

function tweet(extra: Record<string, unknown> = {}) {
  return {
    __typename: "Tweet",
    id_str: "111",
    text: "hello",
    created_at: "2026-12-24T01:02:03.000Z",
    user,
    favorite_count: 1200,
    conversation_count: 7,
    entities: {},
    ...extra,
  };
}

function parsed(extra: Record<string, unknown> = {}) {
  const result = parseLookup(tweet(extra));
  if (!result.ok) throw new Error(result.error);
  return result;
}

describe("parseLookup", () => {
  it("reads the author, time and counts", () => {
    expect(parsed()).toEqual({
      ok: true,
      truncated: false,
      post: {
        id: "111",
        url: "https://x.com/ada_example/status/111",
        author: {
          name: "Ada Example",
          handle: "ada_example",
          avatar: "https://pbs.twimg.com/profile_images/1/a_200x200.jpg",
          verified: true,
        },
        text: "hello",
        createdAt: "2026-12-24T01:02:03.000Z",
        counts: { replies: 7, likes: 1200 },
      },
    });
  });

  it("shows readable links, drops media links and decodes entities", () => {
    const { post } = parsed({
      text: "R&amp;D $& https://t.co/aaa then https://t.co/bbb https://t.co/pic",
      entities: {
        urls: [
          { url: "https://t.co/bbb", expanded_url: "https://b.example/2", display_url: "b.example/2" },
          { url: "https://t.co/aaa", expanded_url: "https://a.example/$&", display_url: "a.example/$&" },
        ],
        media: [{ url: "https://t.co/pic" }],
      },
    });
    expect(post.text).toBe("R&D $& a.example/$& then b.example/2");
    expect(post.links).toEqual([
      { text: "a.example/$&", href: "https://a.example/$&" },
      { text: "b.example/2", href: "https://b.example/2" },
    ]);
  });

  it("cuts reply handles by code point, so emoji do not shift the text", () => {
    const { post } = parsed({ text: "@bob 👋🏽 hi", display_text_range: [5, 10], in_reply_to_screen_name: "bob" });
    expect(post.text).toBe("👋🏽 hi");
    expect(post.replyTo).toBe("bob");
  });

  it("keeps one level of quote and removes its trailing link", () => {
    const { post } = parsed({
      text: "look https://t.co/q",
      entities: { urls: [{ url: "https://t.co/q", expanded_url: "https://x.com/bob/status/222", display_url: "x.com/bob" }] },
      quoted_tweet: { ...tweet({ id_str: "222", text: "quoted" }) },
    });
    expect(post.text).toBe("look");
    expect(post.links).toBeUndefined();
    expect(post.quote?.text).toBe("quoted");
  });

  it("reads photos, and picks a video no sharper than a phone needs", () => {
    const { post } = parsed({
      mediaDetails: [
        { type: "photo", media_url_https: "https://pbs.twimg.com/media/a.jpg", original_info: { width: 4, height: 3 }, ext_alt_text: "A cat" },
        {
          type: "video",
          media_url_https: "https://pbs.twimg.com/v.jpg",
          video_info: {
            duration_millis: 9000,
            variants: [
              { content_type: "application/x-mpegURL", url: "https://video.twimg.com/v.m3u8" },
              { content_type: "video/mp4", bitrate: 10_000_000, url: "https://video.twimg.com/1080.mp4" },
              { content_type: "video/mp4", bitrate: 2_176_000, url: "https://video.twimg.com/720.mp4" },
              { content_type: "video/mp4", bitrate: 256_000, url: "https://video.twimg.com/270.mp4" },
            ],
          },
        },
      ],
    });
    expect(post.media).toEqual([
      { kind: "photo", image: "https://pbs.twimg.com/media/a.jpg", width: 4, height: 3, alt: "A cat" },
      { kind: "video", image: "https://pbs.twimg.com/v.jpg", video: "https://video.twimg.com/720.mp4", durationMs: 9000 },
    ]);
  });

  it("flags a long post as truncated, and rejects tombstones and junk", () => {
    expect(parsed({ note_tweet: { id: "x" } }).truncated).toBe(true);
    for (const junk of [null, [], {}, { __typename: "TweetTombstone" }, { __typename: "Tweet" }]) {
      expect(parseLookup(junk).ok).toBe(false);
    }
  });

  it("reports a missing post and an unreachable X instead of throwing", async () => {
    expect((await lookupPost("1", async () => new Response(null, { status: 404 }))).ok).toBe(false);
    expect((await lookupPost("1", async () => Promise.reject(new Error("down")))).ok).toBe(false);
  });
});

describe("parsePicks", () => {
  it("accepts links and objects, and drops repeats", () => {
    const result = parsePicks({
      posts: ["https://x.com/a/status/1?s=20", { url: "https://twitter.com/b/status/2", note: " why ", reposts: 3 }, "https://x.com/a/status/1"],
    });
    expect(result).toEqual({
      ok: true,
      picks: [
        { id: "1", url: "https://x.com/a/status/1", counts: {} },
        { id: "2", url: "https://twitter.com/b/status/2", note: "why", counts: { reposts: 3 } },
      ],
    });
  });

  it("rejects anything that is not a list of post links", () => {
    for (const bad of [null, {}, [], { posts: [null] }, { posts: ["https://example.com/a/status/1"] }, { posts: [{}] }]) {
      expect(parsePicks(bad).ok).toBe(false);
    }
    const many = Array.from({ length: FEED_LIMITS.perRequest + 1 }, (_, i) => `https://x.com/a/status/${i + 1}`);
    expect(parsePicks(many).ok).toBe(false);
  });
});

describe("buildPost and mergeFeed", () => {
  const post = (id: string, extra: Partial<FeedPost> = {}): FeedPost => ({
    id,
    url: `https://x.com/a/status/${id}`,
    author: { name: "A", handle: "a" },
    text: id,
    addedAt: "old",
    ...extra,
  });

  it("uses the curator's full text for a long post, and for one X will not return", () => {
    const pick = { id: "111", url: "https://x.com/a/status/111", text: "the whole thing", counts: { views: 5 } };
    const long = buildPost(pick, parsed({ note_tweet: { id: "x" } }), "now");
    expect(long.post).toMatchObject({ text: "the whole thing", counts: { likes: 1200, views: 5 } });
    expect(long.result.truncated).toBeUndefined();
    const down = buildPost(pick, { ok: false, error: "down" }, "now");
    expect(down.post).toMatchObject({ text: "the whole thing", author: { handle: "a" } });
    expect(buildPost({ ...pick, text: undefined }, { ok: false, error: "down" }, "now").result).toMatchObject({
      status: "failed",
      error: "down",
    });
  });

  it("puts new posts first and refreshes old ones in place", () => {
    const feed: Feed = { ...emptyFeed(), posts: [post("1"), post("2", { note: "keep" })] };
    const merged = mergeFeed(feed, [post("3", { addedAt: "new" }), post("2", { text: "edited", addedAt: "new" })], "now");
    expect(merged.feed.posts.map((p) => p.id)).toEqual(["3", "1", "2"]);
    expect(merged.feed.posts[2]).toMatchObject({ text: "edited", note: "keep", addedAt: "old" });
    expect([...merged.updated]).toEqual(["2"]);
  });

  it("drops the oldest posts past the limit", () => {
    const feed: Feed = { ...emptyFeed(), posts: Array.from({ length: FEED_LIMITS.posts }, (_, i) => post(String(i))) };
    const merged = mergeFeed(feed, [post("new")], "now").feed.posts;
    expect(merged).toHaveLength(FEED_LIMITS.posts);
    expect(merged[0].id).toBe("new");
  });
});

describe("mediaTarget", () => {
  it("allows only X's picture and video hosts over https", () => {
    expect(mediaTarget("https://pbs.twimg.com/media/a.jpg?name=small")?.hostname).toBe("pbs.twimg.com");
    for (const bad of [
      null, "", "nonsense", "http://pbs.twimg.com/a", "https://pbs.twimg.com:8443/a", "https://u:p@pbs.twimg.com/a",
      "https://pbs.twimg.com.evil.example/a", "https://x.com/a", "http://169.254.169.254/", "file:///etc/passwd",
    ]) {
      expect(mediaTarget(bad)).toBeNull();
    }
  });
});

describe("the feed and media routes", () => {
  let dir: string;
  const ask = (method: string, key: string | null, body?: unknown, query = "", headers: Record<string, string> = {}) =>
    new Request(`https://margin.example/api/feed${query}`, {
      method,
      headers: { ...(key ? { authorization: `Bearer ${key}` } : {}), ...headers },
      ...(body === undefined ? {} : { body: typeof body === "string" ? body : JSON.stringify(body) }),
    });

  beforeEach(() => {
    dir = mkdtempSync(path.join(tmpdir(), "margin-feed-"));
    vi.stubEnv("FEED_FILE", path.join(dir, "feed.json"));
    vi.stubEnv("FEED_READ_KEY", "reader");
    vi.stubEnv("FEED_WRITE_KEY", "writer");
    vi.stubGlobal("fetch", vi.fn(async (input: string) => {
      const id = new URL(input).searchParams.get("id");
      return id === "404" ? new Response(null, { status: 404 }) : Response.json(tweet({ id_str: id }));
    }));
  });
  afterEach(() => {
    vi.unstubAllEnvs();
    vi.unstubAllGlobals();
    rmSync(dir, { recursive: true });
  });

  it("needs the write key to write, and either key to read", async () => {
    const body = { posts: ["https://x.com/a/status/1"] };
    expect((await POST(ask("POST", null, body))).status).toBe(401);
    expect((await POST(ask("POST", "reader", body))).status).toBe(401);
    expect((await DELETE(ask("DELETE", "reader", undefined, "?id=1"))).status).toBe(401);
    expect((await GET(ask("GET", null))).status).toBe(401);
    expect((await GET(ask("GET", "nope"))).status).toBe(401);
    expect((await GET(ask("GET", "reader"))).status).toBe(200);
    expect((await GET(ask("GET", "writer"))).status).toBe(200);
  });

  it("stays closed when no keys are set", async () => {
    vi.stubEnv("FEED_READ_KEY", "");
    vi.stubEnv("FEED_WRITE_KEY", "");
    expect((await GET(ask("GET", ""))).status).toBe(401);
    expect((await GET(ask("GET", "undefined"))).status).toBe(401);
  });

  it("adds, refreshes, lists and removes posts, and reports each failure", async () => {
    const add = await POST(ask("POST", "writer", { posts: ["https://x.com/a/status/1", "https://x.com/a/status/404"] }));
    expect(add.status).toBe(200);
    expect((await add.json()).results.map((r: { status: string }) => r.status)).toEqual(["added", "failed"]);
    const again = await POST(ask("POST", "writer", ["https://x.com/a/status/1"]));
    expect((await again.json()).results[0].status).toBe("updated");

    const read = await GET(ask("GET", "reader"));
    expect((await read.json()).posts).toHaveLength(1);
    const etag = read.headers.get("etag")!;
    expect((await GET(ask("GET", "reader", undefined, "", { "if-none-match": etag }))).status).toBe(304);

    expect((await DELETE(ask("DELETE", "writer", undefined, "?id=9"))).status).toBe(404);
    expect((await DELETE(ask("DELETE", "writer", undefined, "?id=1"))).status).toBe(200);
    expect((await (await GET(ask("GET", "reader"))).json()).posts).toEqual([]);
  });

  it("answers bad requests without touching the feed", async () => {
    expect((await POST(ask("POST", "writer", "{"))).status).toBe(400);
    expect((await POST(ask("POST", "writer", {}))).status).toBe(400);
    expect((await POST(ask("POST", "writer", "x".repeat(FEED_LIMITS.bodyBytes + 1)))).status).toBe(413);
    expect((await POST(ask("POST", "writer", ["https://x.com/a/status/404"]))).status).toBe(422);
  });

  it("streams media with its range, and refuses other hosts and types", async () => {
    const media = (u: string, headers: Record<string, string> = {}) =>
      MEDIA(new Request(`https://margin.example/api/media?u=${encodeURIComponent(u)}`, {
        headers: { authorization: "Bearer reader", ...headers },
      }));
    const upstream = vi.fn(async () =>
      new Response("abc", { status: 206, headers: { "content-type": "video/mp4", "content-range": "bytes 0-2/9" } }));
    vi.stubGlobal("fetch", upstream);
    const part = await media("https://video.twimg.com/v.mp4", { range: "bytes=0-2" });
    expect(part.status).toBe(206);
    expect(part.headers.get("content-range")).toBe("bytes 0-2/9");
    expect(upstream.mock.calls[0]).toMatchObject([{}, { headers: { range: "bytes=0-2" }, redirect: "error" }]);
    expect((await media("https://evil.example/v.mp4")).status).toBe(400);
    expect(upstream).toHaveBeenCalledTimes(1);
    vi.stubGlobal("fetch", async () => new Response("<html>", { headers: { "content-type": "text/html" } }));
    expect((await media("https://pbs.twimg.com/a.jpg")).status).toBe(502);
    expect((await MEDIA(new Request("https://margin.example/api/media?u=https://pbs.twimg.com/a.jpg"))).status).toBe(401);
  });
});
