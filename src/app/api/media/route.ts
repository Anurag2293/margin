import { allowed, denied } from "@/lib/feed/auth";
import { mediaTarget } from "@/lib/feed/media";

export const dynamic = "force-dynamic";
export const maxDuration = 300;

const PASS = ["content-type", "content-length", "content-range", "accept-ranges", "last-modified", "etag"];

/** Streams one picture or video, so the phone never has to contact X itself. */
export async function GET(request: Request): Promise<Response> {
  if (!allowed(request, "read")) return denied();
  const target = mediaTarget(new URL(request.url).searchParams.get("u"));
  if (!target) return Response.json({ error: "Only X pictures and videos can be loaded." }, { status: 400 });

  const range = request.headers.get("range");
  let upstream: Response;
  try {
    upstream = await fetch(target, {
      headers: { "accept-encoding": "identity", ...(range ? { range } : {}) },
      redirect: "error",
      cache: "no-store",
      signal: request.signal,
    });
  } catch {
    return Response.json({ error: "That file could not be loaded." }, { status: 502 });
  }
  const type = upstream.headers.get("content-type") ?? "";
  if (!upstream.ok || !/^(image|video)\//.test(type)) {
    await upstream.body?.cancel();
    return Response.json({ error: "That file is not available." }, { status: upstream.status === 404 ? 404 : 502 });
  }
  const headers = new Headers({
    "cache-control": "private, max-age=31536000, immutable",
    "x-content-type-options": "nosniff",
  });
  for (const name of PASS) {
    const value = upstream.headers.get(name);
    if (value) headers.set(name, value);
  }
  return new Response(upstream.body, { status: upstream.status, headers });
}
