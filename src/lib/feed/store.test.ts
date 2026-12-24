import { BlobPreconditionFailedError, get, put } from "@vercel/blob";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { readFeed, updateFeed } from "@/lib/feed/store";
import { emptyFeed, type Feed } from "@/lib/feed/types";

vi.mock("@vercel/blob", async (original) => ({ ...(await original<object>()), get: vi.fn(), put: vi.fn() }));

/** Like the real store: reads give a weak tag, and writes accept only the strong one. */
let stored: { body: string; version: number } | null;
let beforePut: (() => void) | null;

beforeEach(() => {
  stored = null;
  beforePut = null;
  vi.stubEnv("FEED_FILE", "");
  vi.mocked(get).mockImplementation((async () =>
    stored && { statusCode: 200, stream: new Response(stored.body).body, blob: { etag: `W/"${stored.version}"` } }) as never);
  vi.mocked(put).mockImplementation((async (_: string, body: string, options: { ifMatch?: string }) => {
    beforePut?.();
    beforePut = null;
    if (stored ? options.ifMatch !== `"${stored.version}"` : options.ifMatch) throw new BlobPreconditionFailedError();
    stored = { body, version: (stored?.version ?? 0) + 1 };
  }) as never);
});

const stamp = (value: string) => (feed: Feed): Feed => ({ ...feed, updatedAt: `${feed.updatedAt},${value}` });

describe("the feed in Vercel Blob", () => {
  it("starts empty, then changes a feed that already exists", async () => {
    expect(await readFeed()).toEqual({ feed: emptyFeed(), etag: null });
    await updateFeed(stamp("a"));
    await updateFeed(stamp("b"));
    expect((await readFeed()).feed.updatedAt).toMatch(/,a,b$/);
  });

  it("keeps another write that lands in between", async () => {
    await updateFeed(stamp("a"));
    beforePut = () => {
      stored = { body: JSON.stringify(stamp("other")(JSON.parse(stored!.body))), version: stored!.version + 1 };
    };
    await updateFeed(stamp("b"));
    expect((await readFeed()).feed.updatedAt).toMatch(/,a,other,b$/);
  });

  it("keeps a first write that lands in between", async () => {
    beforePut = () => {
      stored = { body: JSON.stringify(stamp("other")(emptyFeed())), version: 1 };
    };
    await updateFeed(stamp("b"));
    expect((await readFeed()).feed.updatedAt).toMatch(/,other,b$/);
  });
});
