import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import path from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { mergeFeed, parsePicks } from "@/lib/feed/add";
import { mediaTarget } from "@/lib/feed/media";
import { emptyFeed, FEED_LIMITS, type Feed, type FeedPost } from "@/lib/feed/types";
import { DELETE, GET, POST } from "@/app/api/feed/route";
import { GET as MEDIA } from "@/app/api/media/route";

const now = "2026-12-25T00:00:00.000Z";
const pick = (id: string, extra: Record<string, unknown> = {}) => ({
  url: `https://x.com/ada_example/status/${id}`,
  author: { name: "Ada Example" },
  text: "hello",
  ...extra,
});

function one(extra: Record<string, unknown>) {
  const parsed = parsePicks([pick("1", extra)], now);
  if (!parsed.ok) throw new Error(parsed.error);
  return { post: parsed.posts[0], result: parsed.results[0] };
}

describe("parsePicks", () => {
  it("keeps everything a full post carries", () => {
    const { post } = one({
      url: "https://twitter.com/i/web/status/1?s=20",
      note: " why ",
      author: { name: "Ada", handle: "@ada_example", avatar: "https://pbs.twimg.com/profile_images/1/a_normal.jpg", verified: true },
      text: "see a.example/1 http://t.co/pic https://t.co/quote",
      createdAt: "2026-12-24T10:02:03+09:00",
      replyTo: "@bob",
      links: [{ text: "a.example/1", href: "https://a.example/1" }],
      media: [
        { kind: "photo", image: "https://pbs.twimg.com/media/a.jpg", width: 4, height: 3, alt: "A cat" },
        { kind: "video", image: "https://pbs.twimg.com/v.jpg", video: "https://video.twimg.com/v.mp4?tag=1", durationMs: 9000 },
      ],
      counts: { replies: 0, reposts: 2, likes: 3.7, views: -1, other: 9 },
      quote: pick("2", { text: "quoted" }),
    });
    expect(post).toEqual({
      id: "1",
      url: "https://x.com/ada_example/status/1",
      addedAt: now,
      note: "why",
      author: { name: "Ada", handle: "ada_example", avatar: "https://pbs.twimg.com/profile_images/1/a_400x400.jpg", verified: true },
      text: "see a.example/1",
      createdAt: "2026-12-24T01:02:03.000Z",
      replyTo: "bob",
      links: [{ text: "a.example/1", href: "https://a.example/1" }],
      media: [
        { kind: "photo", image: "https://pbs.twimg.com/media/a.jpg", width: 4, height: 3, alt: "A cat" },
        { kind: "video", image: "https://pbs.twimg.com/v.jpg", video: "https://video.twimg.com/v.mp4?tag=1", durationMs: 9000 },
      ],
      counts: { replies: 0, reposts: 2, likes: 3 },
      quote: { id: "2", url: "https://x.com/ada_example/status/2", author: { name: "Ada Example", handle: "ada_example" }, text: "quoted" },
    });
  });

  it("says what is wrong with each bad post and keeps the good ones", () => {
    const parsed = parsePicks({ posts: ["https://x.com/a/status/9", pick("1"), pick("1"), pick("2", { text: "" })] }, now);
    expect(parsed).toMatchObject({
      ok: true,
      posts: [{ id: "1" }],
      results: [{ status: "failed" }, { status: "added", id: "1" }, { status: "failed", error: expect.stringContaining("text") }],
    });
    const errors: [Record<string, unknown>, string][] = [
      [{ url: "https://example.com/a/status/1" }, "url"],
      [{ url: "https://x.com/i/web/status/1" }, "author.handle"],
      [{ author: {} }, "author.name"],
      [{ author: { name: "A", avatar: "https://evil.example/a.jpg" } }, "author.avatar"],
      [{ createdAt: "yesterday" }, "createdAt"],
      [{ media: [{ kind: "photo", image: "http://pbs.twimg.com/a.jpg" }] }, "media[0].image"],
      [{ media: [{ kind: "video", image: "https://pbs.twimg.com/a.jpg" }] }, "media[0].video"],
      [{ media: [{ kind: "hologram" }] }, "media[0].kind"],
      [{ links: [{ text: "x", href: "javascript:alert(1)" }] }, "links[0]"],
      [{ quote: { url: "https://x.com/b/status/2" } }, "quote.author.name"],
    ];
    for (const [extra, where] of errors) {
      const { post, result } = one(extra);
      expect(post, where).toBeUndefined();
      expect(result.error).toContain(where);
    }
  });

  it("accepts a post with media and no text", () => {
    expect(one({ text: "https://t.co/pic", media: [{ kind: "photo", image: "https://pbs.twimg.com/a.jpg" }] }).post.text).toBe("");
  });

  it("rejects anything that is not a list of posts", () => {
    for (const bad of [null, {}, [], "x"]) expect(parsePicks(bad, now).ok).toBe(false);
    expect(parsePicks(Array.from({ length: FEED_LIMITS.perRequest + 1 }, (_, i) => pick(String(i))), now).ok).toBe(false);
  });
});

describe("mergeFeed", () => {
  const post = (id: string, extra: Partial<FeedPost> = {}): FeedPost => ({
    id,
    url: `https://x.com/a/status/${id}`,
    author: { name: "A", handle: "a" },
    text: id,
    addedAt: "old",
    ...extra,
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
  });
  afterEach(() => {
    vi.unstubAllEnvs();
    vi.unstubAllGlobals();
    rmSync(dir, { recursive: true });
  });

  it("needs the write key to write, and either key to read", async () => {
    const body = { posts: [pick("1")] };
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
    const add = await POST(ask("POST", "writer", { posts: [pick("1"), pick("2", { author: {} })] }));
    expect(add.status).toBe(200);
    expect((await add.json()).results.map((r: { status: string }) => r.status)).toEqual(["added", "failed"]);
    const again = await POST(ask("POST", "writer", [pick("1")]));
    expect((await again.json()).results[0].status).toBe("updated");

    const read = await GET(ask("GET", "reader"));
    expect((await read.json()).posts).toHaveLength(1);
    const etag = read.headers.get("etag")!;
    expect((await GET(ask("GET", "reader", undefined, "", { "if-none-match": etag }))).status).toBe(304);
    expect((await GET(ask("GET", "reader", undefined, "", { "if-none-match": `W/${etag}` }))).status).toBe(304);

    expect((await DELETE(ask("DELETE", "writer", undefined, "?id=9"))).status).toBe(404);
    expect((await DELETE(ask("DELETE", "writer", undefined, "?id=1"))).status).toBe(200);
    expect((await (await GET(ask("GET", "reader"))).json()).posts).toEqual([]);
  });

  it("answers bad requests without touching the feed", async () => {
    expect((await POST(ask("POST", "writer", "{"))).status).toBe(400);
    expect((await POST(ask("POST", "writer", {}))).status).toBe(400);
    expect((await POST(ask("POST", "writer", "x".repeat(FEED_LIMITS.bodyBytes + 1)))).status).toBe(413);
    expect((await POST(ask("POST", "writer", ["https://x.com/a/status/1"]))).status).toBe(422);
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
