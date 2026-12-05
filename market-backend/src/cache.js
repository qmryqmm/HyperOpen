import { etagMatches, publicCorsHeaders } from "./http.js";

function getDefaultCache() {
  return typeof caches !== "undefined" && caches && caches.default ? caches.default : null;
}

export function buildCanonicalCacheUrl(rawUrl) {
  const u = new URL(rawUrl);
  const entries = Array.from(u.searchParams.entries());
  entries.sort((a, b) => a[0].localeCompare(b[0]) || a[1].localeCompare(b[1]));
  const sorted = new URLSearchParams();
  for (const [k, v] of entries) {
    sorted.append(k, v);
  }
  const qs = sorted.toString();
  u.search = qs ? `?${qs}` : "";
  return u.toString();
}

export async function matchPublicEdgeCache(url, request, { etagAware = false } = {}) {
  const cache = getDefaultCache();
  if (!cache) return null;

  const cacheKey = new Request(buildCanonicalCacheUrl(url.toString()), { method: "GET" });
  const hit = await cache.match(cacheKey);
  if (!hit) return null;

  const etag = hit.headers.get("ETag");
  const cacheControl = hit.headers.get("Cache-Control") || "public, max-age=60";

  if (etagAware && etagMatches(request.headers.get("If-None-Match"), etag)) {
    return new Response(null, {
      status: 304,
      headers: {
        ...publicCorsHeaders(),
        ...(etag ? { ETag: etag } : {}),
        "Cache-Control": cacheControl,
        "X-Cache": "HIT",
      },
    });
  }

  const headers = new Headers(hit.headers);
  headers.set("X-Cache", "HIT");
  return new Response(hit.body, {
    status: hit.status,
    headers,
  });
}

export function storePublicEdgeCache(url, response, ctx) {
  const cache = getDefaultCache();
  if (!cache || !ctx || typeof ctx.waitUntil !== "function") return;
  if (!response || response.status !== 200) return;
  const cc = response.headers.get("Cache-Control") || "";
  if (!cc.includes("public")) return;

  const cacheKey = new Request(buildCanonicalCacheUrl(url.toString()), { method: "GET" });
  ctx.waitUntil(cache.put(cacheKey, response.clone()).catch(() => {}));
}

export function evictItemDetailEdgeCache(requestUrl, kind, id, ctx) {
  const cache = getDefaultCache();
  if (!cache || !ctx || typeof ctx.waitUntil !== "function") return;
  const origin = new URL(requestUrl).origin;
  const segment = kind === "config" ? "configs" : "shortcuts";
  const detailUrl = `${origin}/api/${segment}/${encodeURIComponent(id)}`;
  ctx.waitUntil(cache.delete(new Request(detailUrl, { method: "GET" })).catch(() => {}));
}
