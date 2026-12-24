#!/usr/bin/env node
/**
 * Curate the Margin feed.
 *
 *   node scripts/feed.mjs add https://x.com/someone/status/123 [more links]
 *   node scripts/feed.mjs add < picks.json     [{"url": "...", "note": "...", "text": "..."}]
 *   node scripts/feed.mjs list
 *   node scripts/feed.mjs remove 123
 *
 * The site and key come from MARGIN_ORIGIN and MARGIN_WRITE_KEY, or from
 * ~/.config/margin/feed.json: {"origin": "https://...", "writeKey": "..."}.
 */
import fs from "node:fs";
import os from "node:os";
import path from "node:path";

const [command, ...args] = process.argv.slice(2);

function fail(message) {
  console.error(message);
  process.exit(1);
}

function config() {
  let saved = {};
  try {
    saved = JSON.parse(fs.readFileSync(path.join(os.homedir(), ".config/margin/feed.json"), "utf8"));
  } catch (error) {
    if (error.code !== "ENOENT") fail(`~/.config/margin/feed.json could not be read: ${error.message}`);
  }
  const origin = process.env.MARGIN_ORIGIN ?? saved.origin;
  const key = process.env.MARGIN_WRITE_KEY ?? saved.writeKey;
  if (!origin || !key) fail("Set MARGIN_ORIGIN and MARGIN_WRITE_KEY, or create ~/.config/margin/feed.json.");
  return { origin: origin.replace(/\/$/, ""), key };
}

async function call(method, query = "", body) {
  const { origin, key } = config();
  let response;
  try {
    response = await fetch(`${origin}/api/feed${query}`, {
      method,
      headers: { authorization: `Bearer ${key}`, ...(body ? { "content-type": "application/json" } : {}) },
      body,
    });
  } catch {
    fail(`${origin} could not be reached.`);
  }
  const data = await response.json().catch(() => ({ error: `The site answered ${response.status}.` }));
  if (data.error) fail(data.error);
  return data;
}

if (command === "add") {
  const body = args.length > 0 ? JSON.stringify({ posts: args }) : fs.readFileSync(0, "utf8");
  const { results } = await call("POST", "", body);
  for (const { status, url, error, truncated } of results) {
    const extra = error ?? (truncated ? 'only the start was stored; send it again with "text" set to the full post' : "");
    console.log(`${status}  ${url}${extra ? `  (${extra})` : ""}`);
  }
  if (results.some((item) => item.status === "failed")) process.exitCode = 2;
} else if (command === "list") {
  const { posts } = await call("GET");
  for (const post of posts) console.log(`${post.id}  @${post.author.handle}  ${post.text.replace(/\s+/g, " ").slice(0, 80)}`);
} else if (command === "remove" && args.length === 1) {
  await call("DELETE", `?id=${encodeURIComponent(args[0])}`);
  console.log(`removed  ${args[0]}`);
} else {
  fail("Usage: feed.mjs add [links] | list | remove ID");
}
