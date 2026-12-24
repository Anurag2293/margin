import { canonicalStatusUrl } from "@/lib/urls";
import type { Looked } from "@/lib/feed/lookup";
import { FEED_LIMITS, type Feed, type FeedCounts, type FeedPost } from "@/lib/feed/types";

export type Pick = {
  id: string;
  url: string;
  note?: string;
  /** The full text, for a post longer than the lookup can return. */
  text?: string;
  authorName?: string;
  counts: FeedCounts;
};

export type AddResult = {
  id?: string;
  url: string;
  status: "added" | "updated" | "failed";
  error?: string;
  /** Only the start of the post is stored. Send it again with `text` to store all of it. */
  truncated?: true;
};

export function parsePicks(body: unknown): { ok: true; picks: Pick[] } | { ok: false; error: string } {
  const list = Array.isArray(body) ? body : (body as { posts?: unknown } | null)?.posts;
  if (!Array.isArray(list) || list.length === 0) {
    return { ok: false, error: 'Send {"posts": [...]}, where each item is a post URL or an object with "url".' };
  }
  if (list.length > FEED_LIMITS.perRequest) {
    return { ok: false, error: `Send at most ${FEED_LIMITS.perRequest} posts at a time.` };
  }
  const picks: Pick[] = [];
  for (const [index, raw] of list.entries()) {
    const item = (typeof raw === "string" ? { url: raw } : raw) as Record<string, unknown> | null;
    const url = typeof item?.url === "string" ? canonicalStatusUrl(item.url) : null;
    if (!item || !url) return { ok: false, error: `Item ${index + 1} needs an x.com post URL.` };
    const id = url.slice(url.lastIndexOf("/") + 1);
    if (picks.some((pick) => pick.id === id)) continue;
    const note = text(item.note, FEED_LIMITS.note);
    const full = text(item.text, FEED_LIMITS.text);
    const authorName = text(item.authorName, 50);
    picks.push({
      id,
      url,
      ...(note ? { note } : {}),
      ...(full ? { text: full } : {}),
      ...(authorName ? { authorName } : {}),
      counts: { ...num("reposts", item.reposts), ...num("views", item.views) },
    });
  }
  return { ok: true, picks };
}

/** Joins what the curator sent with what the lookup found. */
export function buildPost(pick: Pick, looked: Looked, addedAt: string): { post?: FeedPost; result: AddResult } {
  const { id, url, note } = pick;
  if (!looked.ok) {
    const handle = url.match(/com\/([^/]+)\/status\//)?.[1];
    if (!pick.text || !handle) return { result: { id, url, status: "failed", error: looked.error } };
    return {
      post: {
        id,
        url,
        author: { name: pick.authorName ?? handle, handle },
        text: pick.text,
        addedAt,
        ...(note ? { note } : {}),
        ...(Object.keys(pick.counts).length > 0 ? { counts: pick.counts } : {}),
      },
      result: { id, url, status: "added" },
    };
  }
  const counts = { ...looked.post.counts, ...pick.counts };
  return {
    post: {
      ...looked.post,
      ...(pick.text ? { text: pick.text } : {}),
      addedAt,
      ...(note ? { note } : {}),
      ...(Object.keys(counts).length > 0 ? { counts } : {}),
    },
    result: {
      id,
      url: looked.post.url,
      status: "added",
      ...(looked.truncated && !pick.text ? { truncated: true as const } : {}),
    },
  };
}

/** Newest pick first. Sending a post again refreshes it where it already stands. */
export function mergeFeed(feed: Feed, incoming: FeedPost[], now: string): { feed: Feed; updated: Set<string> } {
  const updated = new Set<string>();
  const posts = feed.posts.map((old) => {
    const next = incoming.find((post) => post.id === old.id);
    if (!next) return old;
    updated.add(old.id);
    const note = next.note ?? old.note;
    return { ...next, addedAt: old.addedAt, ...(note ? { note } : {}) };
  });
  const added = incoming.filter((post) => !updated.has(post.id));
  return {
    feed: { version: 1, updatedAt: now, posts: [...added, ...posts].slice(0, FEED_LIMITS.posts) },
    updated,
  };
}

function text(value: unknown, max: number): string | undefined {
  if (typeof value !== "string") return undefined;
  const cleaned = value.replace(/\r\n?/g, "\n").replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]/g, "").trim();
  return cleaned ? cleaned.slice(0, max) : undefined;
}

function num(key: keyof FeedCounts, value: unknown): FeedCounts {
  return typeof value === "number" && Number.isFinite(value) && value >= 0 ? { [key]: Math.floor(value) } : {};
}
