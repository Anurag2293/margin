import { createHash, timingSafeEqual } from "node:crypto";

/** The write key adds posts. The read key, which lives on the phone, only reads them. */
export function allowed(request: Request, need: "read" | "write"): boolean {
  const given = request.headers.get("authorization")?.match(/^Bearer (.+)$/)?.[1];
  if (!given) return false;
  const keys = [process.env.FEED_WRITE_KEY, need === "read" ? process.env.FEED_READ_KEY : undefined];
  return keys.some((key) => Boolean(key) && same(given, key!));
}

export function denied(): Response {
  return Response.json({ error: "Missing or wrong key." }, { status: 401 });
}

function same(a: string, b: string): boolean {
  const digest = (value: string) => createHash("sha256").update(value).digest();
  return timingSafeEqual(digest(a), digest(b));
}
