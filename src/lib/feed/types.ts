export type FeedAuthor = {
  name: string;
  handle: string;
  avatar?: string;
  verified?: boolean;
};

/** A run of `text` that opens `href`. Links are listed in the order they appear in the text. */
export type FeedLink = { text: string; href: string };

export type FeedMedia = {
  kind: "photo" | "video" | "gif";
  /** The photo, or the still shown before a video plays. */
  image: string;
  /** The mp4, for a video or GIF. */
  video?: string;
  width?: number;
  height?: number;
  durationMs?: number;
  alt?: string;
};

export type FeedCounts = { replies?: number; reposts?: number; likes?: number; views?: number };

export type FeedPostBody = {
  id: string;
  url: string;
  author: FeedAuthor;
  text: string;
  createdAt?: string;
  links?: FeedLink[];
  media?: FeedMedia[];
  replyTo?: string;
};

export type FeedPost = FeedPostBody & {
  addedAt: string;
  /** Why this post was picked, in the curator's words. */
  note?: string;
  counts?: FeedCounts;
  quote?: FeedPostBody;
};

export type Feed = { version: 1; updatedAt: string; posts: FeedPost[] };

export const FEED_LIMITS = {
  /** Oldest picks fall off the end past this many. */
  posts: 300,
  perRequest: 25,
  note: 280,
  text: 25_000,
  bodyBytes: 256 * 1024,
} as const;

export function emptyFeed(): Feed {
  return { version: 1, updatedAt: new Date(0).toISOString(), posts: [] };
}
