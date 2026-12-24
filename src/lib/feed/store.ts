import { createHash } from "node:crypto";
import { readFile, rename, writeFile } from "node:fs/promises";
import { BlobPreconditionFailedError, get, put } from "@vercel/blob";
import { emptyFeed, type Feed } from "@/lib/feed/types";

const PATH = "feed.json";
const ATTEMPTS = 4;

type Stored = { feed: Feed; etag: string | null };

/** FEED_FILE keeps the feed in a local file for development. Otherwise it is a private Vercel Blob. */
export async function readFeed(): Promise<Stored> {
  const file = process.env.FEED_FILE;
  if (file) {
    const raw = await readFile(file, "utf8").catch((error: NodeJS.ErrnoException) => {
      if (error.code === "ENOENT") return null;
      throw error;
    });
    return raw === null ? { feed: emptyFeed(), etag: null } : { feed: JSON.parse(raw) as Feed, etag: tag(raw) };
  }
  const found = await get(PATH, { access: "private", useCache: false });
  if (!found || found.statusCode !== 200) return { feed: emptyFeed(), etag: null };
  return { feed: (await new Response(found.stream).json()) as Feed, etag: strong(found.blob.etag) };
}

/** Applies `change` to the latest feed, and again on a fresh copy if another write got in first. */
export async function updateFeed(change: (feed: Feed) => Feed): Promise<Feed> {
  for (let attempt = 1; ; attempt++) {
    const { feed, etag } = await readFeed();
    const next = change(feed);
    if (await write(next, etag, attempt === ATTEMPTS)) return next;
  }
}

async function write(feed: Feed, etag: string | null, last: boolean): Promise<boolean> {
  const body = JSON.stringify(feed);
  const file = process.env.FEED_FILE;
  if (file) {
    await writeFile(`${file}.tmp`, body);
    await rename(`${file}.tmp`, file);
    return true;
  }
  try {
    await put(PATH, body, {
      access: "private",
      contentType: "application/json",
      addRandomSuffix: false,
      ...(etag ? { ifMatch: etag } : { allowOverwrite: false }),
    });
    return true;
  } catch (error) {
    if (!last && (error instanceof BlobPreconditionFailedError || etag === null)) return false;
    throw error;
  }
}

/** A compressed reply carries a weak tag, which the store refuses as a write condition. */
export function strong(etag: string): string {
  return etag.replace(/^W\//, "");
}

function tag(raw: string): string {
  return `"${createHash("sha256").update(raw).digest("hex").slice(0, 32)}"`;
}
