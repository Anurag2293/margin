import type { FeedCounts, FeedLink, FeedMedia, FeedPostBody } from "@/lib/feed/types";

/**
 * Turns a post ID into its full content using the public endpoint behind X's own
 * embedded posts. It needs no API key. It is undocumented, so every field is
 * treated as possibly missing.
 */
const ENDPOINT = "https://cdn.syndication.twimg.com/tweet-result";
const TIMEOUT_MS = 8_000;

export type Looked =
  | {
      ok: true;
      post: FeedPostBody & { counts?: FeedCounts; quote?: FeedPostBody };
      /** The endpoint only carries the first 280 characters of a longer post. */
      truncated: boolean;
    }
  | { ok: false; error: string };

type Json = Record<string, unknown>;

export function embedToken(id: string): string {
  return ((Number(id) / 1e15) * Math.PI).toString(36).replace(/(0+|\.)/g, "");
}

export async function lookupPost(id: string, fetcher: typeof fetch = fetch): Promise<Looked> {
  let data: unknown;
  try {
    const response = await fetcher(`${ENDPOINT}?id=${id}&lang=en&token=${embedToken(id)}`, {
      signal: AbortSignal.timeout(TIMEOUT_MS),
      cache: "no-store",
    });
    if (response.status === 404) return { ok: false, error: "X has no public post with this ID." };
    if (!response.ok) return { ok: false, error: `X answered ${response.status} for this post.` };
    data = await response.json();
  } catch {
    return { ok: false, error: "X could not be reached for this post." };
  }
  return parseLookup(data);
}

export function parseLookup(data: unknown): Looked {
  if (!isObject(data) || data.__typename !== "Tweet") {
    return { ok: false, error: "This post is deleted, private, or age-restricted." };
  }
  const body = parseBody(data);
  if (!body) return { ok: false, error: "X returned this post in a shape Margin does not know." };
  const quote = isObject(data.quoted_tweet) ? parseBody(data.quoted_tweet) : null;
  const counts: FeedCounts = {
    ...count("replies", data.conversation_count),
    ...count("likes", data.favorite_count),
  };
  return {
    ok: true,
    truncated: isObject(data.note_tweet),
    post: {
      ...body,
      ...(Object.keys(counts).length > 0 ? { counts } : {}),
      ...(quote ? { quote } : {}),
    },
  };
}

function parseBody(tweet: Json): FeedPostBody | null {
  const user = isObject(tweet.user) ? tweet.user : null;
  const id = string(tweet.id_str);
  const handle = string(user?.screen_name);
  if (!user || !id || !handle || typeof tweet.text !== "string") return null;

  const { text, links } = readText(tweet);
  const media = readMedia(tweet);
  const avatar = string(user.profile_image_url_https);
  const replyTo = string(tweet.in_reply_to_screen_name);
  const createdAt = string(tweet.created_at);
  return {
    id,
    url: `https://x.com/${handle}/status/${id}`,
    author: {
      name: string(user.name) ?? handle,
      handle,
      ...(avatar ? { avatar: avatar.replace(/_normal(\.\w+)$/, "_200x200$1") } : {}),
      ...(user.is_blue_verified === true || user.verified === true || string(user.verified_type)
        ? { verified: true }
        : {}),
    },
    text,
    ...(createdAt && !Number.isNaN(Date.parse(createdAt)) ? { createdAt: new Date(createdAt).toISOString() } : {}),
    ...(links.length > 0 ? { links } : {}),
    ...(media.length > 0 ? { media } : {}),
    ...(replyTo ? { replyTo } : {}),
  };
}

/** Swaps each t.co address for the readable one, and drops those that only point at media or the quoted post. */
function readText(tweet: Json): { text: string; links: FeedLink[] } {
  // Entity positions count code points, so the text is cut the same way.
  const points = Array.from(tweet.text as string);
  const range = Array.isArray(tweet.display_text_range) ? tweet.display_text_range : [];
  const start = typeof range[0] === "number" ? range[0] : 0;
  const end = typeof range[1] === "number" ? range[1] : points.length;
  let text = points.slice(start, end).join("");

  const entities = isObject(tweet.entities) ? tweet.entities : {};
  const quotedId = isObject(tweet.quoted_tweet) ? string(tweet.quoted_tweet.id_str) : undefined;
  const links: (FeedLink & { at: number })[] = [];
  for (const item of objects(entities.urls)) {
    const short = string(item.url);
    const href = string(item.expanded_url);
    if (!short || !href || !text.includes(short)) continue;
    if (quotedId && href.includes(`/status/${quotedId}`)) {
      text = text.replace(short, "");
      continue;
    }
    const shown = string(item.display_url) ?? href.replace(/^https?:\/\/(www\.)?/, "");
    text = text.replace(short, () => shown);
    if (/^https?:\/\//i.test(href)) links.push({ text: shown, href, at: 0 });
  }
  for (const item of objects(entities.media)) {
    const short = string(item.url);
    if (short) text = text.replace(short, "");
  }
  text = decodeEntities(text).trim();
  for (const link of links) link.at = text.indexOf(link.text);
  links.sort((a, b) => a.at - b.at);
  return { text, links: links.filter((link) => link.at >= 0).map(({ text: shown, href }) => ({ text: shown, href })) };
}

function readMedia(tweet: Json): FeedMedia[] {
  const found: FeedMedia[] = [];
  for (const item of objects(tweet.mediaDetails)) {
    const image = string(item.media_url_https);
    if (!image) continue;
    const size = isObject(item.original_info) ? item.original_info : {};
    const alt = string(item.ext_alt_text);
    const base = {
      image,
      ...(typeof size.width === "number" ? { width: size.width } : {}),
      ...(typeof size.height === "number" ? { height: size.height } : {}),
      ...(alt ? { alt } : {}),
    };
    if (item.type === "photo") {
      found.push({ kind: "photo", ...base });
      continue;
    }
    const info = isObject(item.video_info) ? item.video_info : {};
    const video = pickVariant(objects(info.variants));
    if (!video) continue;
    found.push({
      kind: item.type === "animated_gif" ? "gif" : "video",
      ...base,
      video,
      ...(typeof info.duration_millis === "number" ? { durationMs: info.duration_millis } : {}),
    });
  }
  return found.slice(0, 4);
}

/** The best mp4 up to roughly 720p, which is as sharp as a phone needs. */
function pickVariant(variants: Json[]): string | undefined {
  const mp4 = variants
    .filter((v) => v.content_type === "video/mp4" && typeof v.url === "string")
    .map((v) => ({ url: v.url as string, bitrate: typeof v.bitrate === "number" ? v.bitrate : 0 }))
    .sort((a, b) => a.bitrate - b.bitrate);
  return (mp4.filter((v) => v.bitrate <= 2_500_000).pop() ?? mp4[0])?.url;
}

export function decodeEntities(text: string): string {
  return text.replace(/&(amp|lt|gt|quot|#39);/g, (_, name: string) =>
    ({ amp: "&", lt: "<", gt: ">", quot: '"', "#39": "'" })[name]!,
  );
}

function count(key: keyof FeedCounts, value: unknown): FeedCounts {
  return typeof value === "number" && Number.isFinite(value) && value >= 0 ? { [key]: Math.floor(value) } : {};
}

function string(value: unknown): string | undefined {
  return typeof value === "string" && value.length > 0 ? value : undefined;
}

function objects(value: unknown): Json[] {
  return Array.isArray(value) ? value.filter(isObject) : [];
}

function isObject(value: unknown): value is Json {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}
