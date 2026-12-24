import { buildPost, mergeFeed, parsePicks, type AddResult } from "@/lib/feed/add";
import { allowed, denied } from "@/lib/feed/auth";
import { lookupPost } from "@/lib/feed/lookup";
import { readFeed, updateFeed } from "@/lib/feed/store";
import { FEED_LIMITS, type FeedPost } from "@/lib/feed/types";

export const dynamic = "force-dynamic";
export const maxDuration = 60;

export async function GET(request: Request): Promise<Response> {
  if (!allowed(request, "read")) return denied();
  const { feed, etag } = await readFeed();
  const headers = { "cache-control": "private, no-cache", ...(etag ? { etag } : {}) };
  if (etag && request.headers.get("if-none-match") === etag) return new Response(null, { status: 304, headers });
  return Response.json(feed, { headers });
}

export async function POST(request: Request): Promise<Response> {
  if (!allowed(request, "write")) return denied();
  const raw = await request.text();
  if (Buffer.byteLength(raw) > FEED_LIMITS.bodyBytes) {
    return Response.json({ error: "That request is too large." }, { status: 413 });
  }
  let body: unknown;
  try {
    body = JSON.parse(raw);
  } catch {
    return Response.json({ error: "This is not valid JSON." }, { status: 400 });
  }
  const parsed = parsePicks(body);
  if (!parsed.ok) return Response.json({ error: parsed.error }, { status: 400 });

  const now = new Date().toISOString();
  const built = await Promise.all(parsed.picks.map(async (pick) => buildPost(pick, await lookupPost(pick.id), now)));
  const posts = built.map((item) => item.post).filter((post): post is FeedPost => post !== undefined);
  let updated = new Set<string>();
  if (posts.length > 0) {
    await updateFeed((feed) => {
      const merged = mergeFeed(feed, posts, now);
      updated = merged.updated;
      return merged.feed;
    });
  }
  const results: AddResult[] = built.map(({ result }) =>
    result.status === "added" && result.id && updated.has(result.id) ? { ...result, status: "updated" } : result,
  );
  return Response.json({ results }, { status: posts.length > 0 ? 200 : 422 });
}

export async function DELETE(request: Request): Promise<Response> {
  if (!allowed(request, "write")) return denied();
  const id = new URL(request.url).searchParams.get("id");
  if (!id) return Response.json({ error: "Add ?id= with the post ID." }, { status: 400 });
  let removed = false;
  await updateFeed((feed) => {
    const posts = feed.posts.filter((post) => post.id !== id);
    removed = posts.length !== feed.posts.length;
    return removed ? { ...feed, updatedAt: new Date().toISOString(), posts } : feed;
  });
  return Response.json({ removed }, { status: removed ? 200 : 404 });
}
