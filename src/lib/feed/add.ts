import { canonicalStatusUrl } from "@/lib/urls";
import { mediaTarget } from "@/lib/feed/media";
import {
  FEED_LIMITS,
  type Feed,
  type FeedAuthor,
  type FeedCounts,
  type FeedLink,
  type FeedMedia,
  type FeedPost,
  type FeedPostBody,
} from "@/lib/feed/types";

export type AddResult = {
  url: string;
  status: "added" | "updated" | "failed";
  id?: string;
  error?: string;
};

type Json = Record<string, unknown>;

class PickError extends Error {}

/** Reads what the curator sent. A bad post fails on its own, with a reason the curator can act on. */
export function parsePicks(
  body: unknown,
  now: string,
): { ok: true; posts: FeedPost[]; results: AddResult[] } | { ok: false; error: string } {
  const list = Array.isArray(body) ? body : isObject(body) ? body.posts : undefined;
  if (!Array.isArray(list) || list.length === 0) return { ok: false, error: 'Send {"posts": [...]} with at least one post.' };
  if (list.length > FEED_LIMITS.perRequest) {
    return { ok: false, error: `Send at most ${FEED_LIMITS.perRequest} posts at a time.` };
  }
  const posts: FeedPost[] = [];
  const results: AddResult[] = [];
  for (const [index, item] of list.entries()) {
    try {
      const post = parsePost(item, now);
      if (posts.some((other) => other.id === post.id)) continue;
      posts.push(post);
      results.push({ url: post.url, status: "added", id: post.id });
    } catch (error) {
      if (!(error instanceof PickError)) throw error;
      const url = isObject(item) && typeof item.url === "string" ? item.url : `item ${index + 1}`;
      results.push({ url, status: "failed", error: error.message });
    }
  }
  return { ok: true, posts, results };
}

function parsePost(value: unknown, addedAt: string): FeedPost {
  if (!isObject(value)) throw new PickError("Send the whole post as an object, not only its link.");
  const note = text(value.note, FEED_LIMITS.note);
  const counts = parseCounts(value.counts);
  const quote = value.quote == null ? undefined : parseBody(value.quote, "quote.");
  return {
    ...parseBody(value, ""),
    addedAt,
    ...(note ? { note } : {}),
    ...(Object.keys(counts).length > 0 ? { counts } : {}),
    ...(quote ? { quote } : {}),
  };
}

function parseBody(value: unknown, at: string): FeedPostBody {
  if (!isObject(value)) throw new PickError(`${at || "post"} must be an object.`);
  const address = typeof value.url === "string" ? canonicalStatusUrl(value.url) : null;
  if (!address) throw new PickError(`${at}url must be the post's x.com address.`);
  const id = address.slice(address.lastIndexOf("/") + 1);
  const author = parseAuthor(value.author, address, at);
  const media = parseMedia(value.media, at);
  const links = parseLinks(value.links, at);
  const body = withoutTrailingShortLinks(text(value.text, FEED_LIMITS.text) ?? "");
  if (!body && media.length === 0) throw new PickError(`${at}text is empty. Send the full text of the post.`);
  const replyTo = typeof value.replyTo === "string" ? value.replyTo.trim().replace(/^@/, "") : "";
  const time = value.createdAt == null ? undefined : Date.parse(String(value.createdAt));
  if (time !== undefined && Number.isNaN(time)) throw new PickError(`${at}createdAt must be a time like 2026-12-24T01:02:03Z.`);
  return {
    id,
    url: `https://x.com/${author.handle}/status/${id}`,
    author,
    text: body,
    ...(time !== undefined ? { createdAt: new Date(time).toISOString() } : {}),
    ...(links.length > 0 ? { links } : {}),
    ...(media.length > 0 ? { media } : {}),
    ...(/^\w{1,15}$/.test(replyTo) ? { replyTo } : {}),
  };
}

function parseAuthor(value: unknown, address: string, at: string): FeedAuthor {
  const given = isObject(value) ? value : {};
  const name = text(given.name, 50);
  if (!name) throw new PickError(`${at}author.name is missing.`);
  const inAddress = address.match(/com\/(\w+)\/status\//)?.[1];
  const handle = typeof given.handle === "string" ? given.handle.trim().replace(/^@/, "") : inAddress;
  if (!handle || !/^\w{1,15}$/.test(handle)) throw new PickError(`${at}author.handle is missing.`);
  const avatar = given.avatar == null ? undefined : mediaAddress(given.avatar, `${at}author.avatar`);
  return {
    name,
    handle,
    ...(avatar ? { avatar: avatar.replace(/_(?:normal|bigger|mini)(\.\w+)$/, "_400x400$1") } : {}),
    ...(given.verified === true ? { verified: true } : {}),
  };
}

function parseMedia(value: unknown, at: string): FeedMedia[] {
  if (value == null) return [];
  if (!Array.isArray(value)) throw new PickError(`${at}media must be a list.`);
  return value.slice(0, 4).map((item, index) => {
    const where = `${at}media[${index}]`;
    if (!isObject(item)) throw new PickError(`${where} must be an object.`);
    const { kind } = item;
    if (kind !== "photo" && kind !== "video" && kind !== "gif") throw new PickError(`${where}.kind must be photo, video, or gif.`);
    const alt = text(item.alt, 1_000);
    return {
      kind,
      image: mediaAddress(item.image, `${where}.image`),
      ...(kind === "photo" ? {} : { video: mediaAddress(item.video, `${where}.video`) }),
      ...positive("width", item.width),
      ...positive("height", item.height),
      ...positive("durationMs", item.durationMs),
      ...(alt ? { alt } : {}),
    };
  });
}

function mediaAddress(value: unknown, where: string): string {
  const url = typeof value === "string" ? mediaTarget(value) : null;
  if (!url) throw new PickError(`${where} must be an https address on pbs.twimg.com or video.twimg.com.`);
  return url.href;
}

function parseLinks(value: unknown, at: string): FeedLink[] {
  if (value == null) return [];
  if (!Array.isArray(value)) throw new PickError(`${at}links must be a list.`);
  return value.map((item, index) => {
    const shown = isObject(item) ? text(item.text, 2_000) : undefined;
    const href = isObject(item) ? text(item.href, 2_000) : undefined;
    if (!shown || !href || !/^https?:\/\//i.test(href)) {
      throw new PickError(`${at}links[${index}] needs text, as it reads in the post, and an https href.`);
    }
    return { text: shown, href };
  });
}

/** X ends a post's text with short links to its own media and quoted post, which are already on screen. */
function withoutTrailingShortLinks(value: string): string {
  return value.replace(/(?:\s*https?:\/\/t\.co\/\w+)+\s*$/, "");
}

function parseCounts(value: unknown): FeedCounts {
  if (!isObject(value)) return {};
  const counts: FeedCounts = {};
  for (const key of ["replies", "reposts", "likes", "views"] as const) {
    const count = value[key];
    if (typeof count === "number" && Number.isFinite(count) && count >= 0) counts[key] = Math.floor(count);
  }
  return counts;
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

function positive<K extends string>(key: K, value: unknown): { [P in K]?: number } {
  return typeof value === "number" && Number.isFinite(value) && value > 0 ? ({ [key]: Math.floor(value) } as { [P in K]?: number }) : {};
}

function isObject(value: unknown): value is Json {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}
