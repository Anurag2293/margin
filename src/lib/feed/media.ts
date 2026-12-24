const HOSTS = new Set(["pbs.twimg.com", "video.twimg.com"]);

/** Returns the address to fetch, or null for anything but X's own picture and video hosts. */
export function mediaTarget(input: string | null): URL | null {
  if (!input) return null;
  let url: URL;
  try {
    url = new URL(input);
  } catch {
    return null;
  }
  if (url.protocol !== "https:" || url.port || url.username || url.password) return null;
  return HOSTS.has(url.hostname) ? url : null;
}
