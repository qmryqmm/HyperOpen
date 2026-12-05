import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";
import { fileURLToPath } from "node:url";

import worker from "../src/index.js";
import { getClientIpHash } from "../src/http.js";
import { enforceAtomicRateLimits } from "../src/rateLimit.js";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const schemaSql = fs.readFileSync(path.resolve(__dirname, "../schema.sql"), "utf8");

function createMemoryD1() {
  const sqlite = new DatabaseSync(":memory:");
  sqlite.exec("PRAGMA foreign_keys = ON;");
  sqlite.exec(schemaSql);

  class PreparedStatement {
    constructor(sql, bound = []) {
      this.sql = sql;
      this.bound = bound;
    }

    bind(...args) {
      return new PreparedStatement(this.sql, args);
    }

    _execute() {
      const stmt = sqlite.prepare(this.sql);
      const upper = this.sql.trim().toUpperCase();
      const hasReturning = /\bRETURNING\b/i.test(this.sql);
      if (upper.startsWith("SELECT") || hasReturning) {
        const rows = stmt.all(...this.bound);
        return {
          results: rows,
          success: true,
          meta: { changes: rows.length },
        };
      }
      const info = stmt.run(...this.bound);
      return {
        results: [],
        success: true,
        meta: {
          changes: Number(info?.changes || 0),
          last_row_id: Number(info?.lastInsertRowid || 0),
        },
      };
    }

    async first() {
      const stmt = sqlite.prepare(this.sql);
      const row = stmt.get(...this.bound);
      return row === undefined ? null : row;
    }

    async all() {
      return this._execute();
    }

    async run() {
      return this._execute();
    }
  }

  return {
    sqlite,
    prepare(sql) {
      return new PreparedStatement(sql);
    },
    async batch(stmts) {
      sqlite.exec("BEGIN");
      try {
        const results = [];
        for (const stmt of stmts) {
          results.push(stmt._execute());
        }
        sqlite.exec("COMMIT");
        return results;
      } catch (err) {
        sqlite.exec("ROLLBACK");
        throw err;
      }
    },
  };
}

function createExecContext() {
  const pending = [];
  return {
    waitUntil(promise) {
      pending.push(Promise.resolve(promise));
    },
    async flush() {
      await Promise.allSettled(pending.splice(0, pending.length));
    },
  };
}

function createMockEdgeCaches() {
  const store = new Map();
  return {
    store,
    default: {
      async match(req) {
        const key = typeof req === "string" ? req : req.url;
        const entry = store.get(key);
        if (!entry) return undefined;
        return new Response(entry.body.slice(0), {
          status: entry.status,
          headers: new Headers(entry.headers),
        });
      },
      async put(req, res) {
        const key = typeof req === "string" ? req : req.url;
        const body = new Uint8Array(await res.arrayBuffer());
        store.set(key, {
          status: res.status,
          headers: Array.from(res.headers.entries()),
          body,
        });
      },
      async delete(req) {
        const key = typeof req === "string" ? req : req.url;
        return store.delete(key);
      },
    },
  };
}

function makeEnv(db, overrides = {}) {
  return {
    DB: db,
    ADMIN_TOKEN: "test-admin-secret-token-xyz",
    IP_HASH_SALT: "test-ip-salt-2026",
    ...overrides,
  };
}

function makeRequest(urlPath, { method = "GET", headers = {}, body = undefined, ip = "203.0.113.10" } = {}) {
  const h = new Headers(headers);
  if (ip && !h.has("CF-Connecting-IP")) {
    h.set("CF-Connecting-IP", ip);
  }
  const init = { method, headers: h };
  if (body !== undefined) {
    init.body = typeof body === "string" ? body : JSON.stringify(body);
    if (!h.has("Content-Type")) {
      h.set("Content-Type", "application/json");
    }
  }
  return new Request(`https://market.example.com${urlPath}`, init);
}

function makeValidConfigPayload(seed = 140) {
  return {
    name: `测试配置_${seed}`,
    description: "阶段6测试外观",
    tags: ["测试", "极简"],
    minAppVersionCode: 10,
    appVersion: "1.0.0",
    jsonBody: JSON.stringify({
      format: "hyperopen-config",
      version: 1,
      values: {
        offset_y: { t: "i", v: seed },
        layout_style: { t: "i", v: 1 },
        material_style: { t: "i", v: 2 },
        bubble_blur_radius: { t: "i", v: 25 },
      },
    }),
  };
}

function makeValidShortcutPayload(title = "打开设置", entryType = "single") {
  const items = [
    {
      id: `id-${title}`,
      title,
      subtitle: "系统设置快捷入口",
      actionType: "APP",
      actionPayload: "com.android.settings",
      iconPackage: "com.android.settings",
      iconGlyph: "",
      tintColor: -1,
      enabled: true,
      glyphPadEnabled: false,
      glyphPadColor: 0,
      glyphPadAlpha: 1,
      customOffsetX: 33,
      customOffsetY: -22,
    },
  ];
  return {
    entryType,
    name: title,
    description: "快捷方式说明",
    tags: ["工具"],
    shortcutsJson: JSON.stringify(items),
  };
}

test("route-scoped CORS, /admin CSP headers, and admin auth enforcement", async () => {
  const db = createMemoryD1();
  const env = makeEnv(db, { ADMIN_ALLOWED_ORIGINS: "https://panel.example.org" });
  const ctx = createExecContext();

  // 1. Public endpoint exposes wildcard CORS without Authorization header
  const pubOpt = await worker.fetch(
    makeRequest("/api/configs", {
      method: "OPTIONS",
      headers: { Origin: "https://random.example.net" },
    }),
    env,
    ctx
  );
  assert.equal(pubOpt.status, 204);
  assert.equal(pubOpt.headers.get("Access-Control-Allow-Origin"), "*");
  assert.ok(!pubOpt.headers.get("Access-Control-Allow-Headers").includes("Authorization"));

  // 2. Disallowed cross-origin preflight to /api/admin/* returns 403
  const blockedOpt = await worker.fetch(
    makeRequest("/api/admin/items", {
      method: "OPTIONS",
      headers: { Origin: "https://evil.attacker" },
    }),
    env,
    ctx
  );
  assert.equal(blockedOpt.status, 403);
  assert.equal(blockedOpt.headers.get("Access-Control-Allow-Origin"), null);

  // 3. Allowed admin origin gets echoed back with Vary: Origin
  const sameOpt = await worker.fetch(
    makeRequest("/api/admin/items", {
      method: "OPTIONS",
      headers: { Origin: "https://market.example.com" },
    }),
    env,
    ctx
  );
  assert.equal(sameOpt.status, 204);
  assert.equal(sameOpt.headers.get("Access-Control-Allow-Origin"), "https://market.example.com");
  assert.equal(sameOpt.headers.get("Vary"), "Origin");

  const allowListedOpt = await worker.fetch(
    makeRequest("/api/admin/items", {
      method: "OPTIONS",
      headers: { Origin: "https://panel.example.org" },
    }),
    env,
    ctx
  );
  assert.equal(allowListedOpt.status, 204);
  assert.equal(allowListedOpt.headers.get("Access-Control-Allow-Origin"), "https://panel.example.org");

  // 4. Unauthorized admin GET on disallowed origin omits wildcard CORS & carries no-store
  const unauthAdmin = await worker.fetch(
    makeRequest("/api/admin/items", {
      method: "GET",
      headers: { Origin: "https://evil.attacker" },
    }),
    env,
    ctx
  );
  assert.equal(unauthAdmin.status, 401);
  assert.equal(unauthAdmin.headers.get("Access-Control-Allow-Origin"), null);
  assert.equal(unauthAdmin.headers.get("Cache-Control"), "no-store");
  assert.equal(unauthAdmin.headers.get("X-Content-Type-Options"), "nosniff");

  // 5. Missing ADMIN_TOKEN returns 500 cleanly without leaking wildcard CORS
  const missingSecretEnv = makeEnv(db, { ADMIN_TOKEN: "" });
  const unconfigured = await worker.fetch(
    makeRequest("/api/admin/items", {
      method: "GET",
      headers: { Authorization: "Bearer anything" },
    }),
    missingSecretEnv,
    ctx
  );
  assert.equal(unconfigured.status, 500);
  assert.equal(unconfigured.headers.get("Access-Control-Allow-Origin"), null);

  // 6. /admin HTML sets strict CSP and X-Frame-Options
  const adminHtml = await worker.fetch(makeRequest("/admin"), env, ctx);
  assert.equal(adminHtml.status, 200);
  assert.equal(adminHtml.headers.get("X-Frame-Options"), "DENY");
  assert.equal(adminHtml.headers.get("Cache-Control"), "no-store");
  assert.ok((adminHtml.headers.get("Content-Security-Policy") || "").includes("frame-ancestors 'none'"));
});

test("IP_HASH_SALT changes IP digests across environments", async () => {
  const req = makeRequest("/api/health", { ip: "198.51.100.77" });
  const unsalted = await getClientIpHash(req, {});
  const saltedA = await getClientIpHash(req, { IP_HASH_SALT: "salt-alpha" });
  const saltedB = await getClientIpHash(req, { IP_HASH_SALT: "salt-beta" });

  assert.notEqual(unsalted, saltedA);
  assert.notEqual(saltedA, saltedB);
  assert.equal(saltedA, await getClientIpHash(req, { IP_HASH_SALT: "salt-alpha" }));
});

test("atomic rate limits enforce hourly/daily caps, refund sibling buckets, and reset on expiry", async () => {
  const db = createMemoryD1();
  const ctx = createExecContext();
  const t0 = Date.UTC(2026, 5, 1, 1, 0, 0);

  // 5 uploads allowed in first hour
  for (let i = 0; i < 5; i++) {
    await enforceAtomicRateLimits(db, ctx, [{ category: "upload", key: "ip-1" }], t0 + i * 1000);
  }
  await assert.rejects(
    () => enforceAtomicRateLimits(db, ctx, [{ category: "upload", key: "ip-1" }], t0 + 6000),
    (err) => err.status === 429 && err.retryAfterSeconds >= 1
  );

  // Advance +1h twice to reach daily limit (5 + 5 + 5 = 15)
  const h1 = t0 + 3600_000;
  for (let i = 0; i < 5; i++) {
    await enforceAtomicRateLimits(db, ctx, [{ category: "upload", key: "ip-1" }], h1 + i * 1000);
  }
  const h2 = t0 + 7200_000;
  for (let i = 0; i < 5; i++) {
    await enforceAtomicRateLimits(db, ctx, [{ category: "upload", key: "ip-1" }], h2 + i * 1000);
  }

  // Advance +1h to h3: hourly bucket starts fresh, daily bucket hits 15 cap -> throws 429,
  // AND hourly bucket must be refunded back to 0 so sibling counter doesn't leak!
  const h3 = t0 + 10800_000;
  await assert.rejects(
    () => enforceAtomicRateLimits(db, ctx, [{ category: "upload", key: "ip-1" }], h3),
    (err) => err.status === 429 && /每日最多/.test(err.message)
  );
  const hrBucketRow = db.sqlite
    .prepare("SELECT count FROM rate_limits WHERE bucket_key LIKE 'upload:hr:ip-1:%' ORDER BY reset_at DESC LIMIT 1")
    .get();
  assert.equal(Number(hrBucketRow.count), 0);

  // Advance +1 day: expired buckets reset cleanly
  const nextDay = t0 + 86400_000 + 5000;
  await enforceAtomicRateLimits(db, ctx, [{ category: "upload", key: "ip-1" }], nextDay);
  await ctx.flush();
});

test("end-to-end Worker flows: authors, configs, shortcuts, linked packs, edge cache, reports, and admin", async () => {
  const db = createMemoryD1();
  const env = makeEnv(db);
  const ctx = createExecContext();
  const mockCaches = createMockEdgeCaches();
  const prevCaches = globalThis.caches;
  globalThis.caches = mockCaches;

  try {
    const authorSecretA = "author-secret-device-aaa-123456";
    const authorSecretB = "author-secret-device-bbb-654321";

    // 1. Register author A & rename conflict with B
    const putAuthor = await worker.fetch(
      makeRequest("/api/author/me", {
        method: "PUT",
        headers: { "X-Author-Secret": authorSecretA },
        body: { displayName: "Alice" },
      }),
      env,
      ctx
    );
    assert.equal(putAuthor.status, 200);
    const authorRes = await putAuthor.json();
    assert.equal(authorRes.author.displayName, "Alice");

    const dupAuthor = await worker.fetch(
      makeRequest("/api/author/me", {
        method: "PUT",
        headers: { "X-Author-Secret": authorSecretB },
        body: { displayName: "alice" },
      }),
      env,
      ctx
    );
    assert.equal(dupAuthor.status, 409);

    // 2. Upload single shortcut -> auto approved & offsets stripped to 0
    const uploadShortcut = await worker.fetch(
      makeRequest("/api/shortcuts", {
        method: "POST",
        headers: { "X-Author-Secret": authorSecretA },
        body: makeValidShortcutPayload("相机直达", "single"),
      }),
      env,
      ctx
    );
    assert.equal(uploadShortcut.status, 201);
    const shortcutData = await uploadShortcut.json();
    assert.equal(shortcutData.status, "approved");
    assert.equal(shortcutData.item.entryType, "single");
    assert.equal(shortcutData.item.previewItem.customOffsetX, 0);
    const shortcutId = shortcutData.id;

    // 3. Upload config linked to the shortcut pack -> auto approved
    const uploadConfig = await worker.fetch(
      makeRequest("/api/configs", {
        method: "POST",
        headers: { "X-Author-Secret": authorSecretA },
        body: {
          ...makeValidConfigPayload(155),
          linkedShortcutPackId: shortcutId,
        },
      }),
      env,
      ctx
    );
    assert.equal(uploadConfig.status, 201);
    const configData = await uploadConfig.json();
    assert.equal(configData.status, "approved");
    assert.equal(configData.item.linkedShortcutPackId, shortcutId);
    const configId = configData.id;

    // 4. List configs without q (covering count path) & check Edge Cache MISS -> HIT
    const list1 = await worker.fetch(makeRequest("/api/configs?pageSize=20&page=1"), env, ctx);
    assert.equal(list1.status, 200);
    assert.equal(list1.headers.get("X-Cache"), "MISS");
    const list1Json = await list1.json();
    assert.equal(list1Json.pagination.total, 1);
    await ctx.flush();

    // Reordered query params hit same canonical cache key
    const list2 = await worker.fetch(makeRequest("/api/configs?page=1&pageSize=20"), env, ctx);
    assert.equal(list2.status, 200);
    assert.equal(list2.headers.get("X-Cache"), "HIT");

    // 5. Search shortcuts with q matches items_search_text (action/package/title)
    const searchShortcut = await worker.fetch(
      makeRequest("/api/shortcuts?entryType=single&q=android.settings"),
      env,
      ctx
    );
    assert.equal(searchShortcut.status, 200);
    const searchJson = await searchShortcut.json();
    assert.equal(searchJson.items.length, 1);
    assert.equal(searchJson.items[0].id, shortcutId);

    // 6. Detail Edge Cache + ETag 304 + ?download=1 bypass
    const detail1 = await worker.fetch(makeRequest(`/api/configs/${configId}`), env, ctx);
    assert.equal(detail1.status, 200);
    assert.equal(detail1.headers.get("X-Cache"), "MISS");
    const etag = detail1.headers.get("ETag");
    assert.ok(etag);
    await ctx.flush();

    const detailHit = await worker.fetch(makeRequest(`/api/configs/${configId}`), env, ctx);
    assert.equal(detailHit.status, 200);
    assert.equal(detailHit.headers.get("X-Cache"), "HIT");

    const detail304 = await worker.fetch(
      makeRequest(`/api/configs/${configId}`, { headers: { "If-None-Match": etag } }),
      env,
      ctx
    );
    assert.equal(detail304.status, 304);
    assert.equal(detail304.headers.get("X-Cache"), "HIT");

    const dlReq = await worker.fetch(
      makeRequest(`/api/configs/${configId}?download=1`, { headers: { "If-None-Match": etag } }),
      env,
      ctx
    );
    assert.equal(dlReq.status, 304);
    assert.equal(dlReq.headers.get("X-Cache"), "BYPASS");
    await ctx.flush();
    const dlRow = db.sqlite.prepare("SELECT downloads FROM configs WHERE id = ?").get(configId);
    assert.equal(Number(dlRow.downloads), 1);

    // 7. Admin status change evicts cached detail entry
    const adminHide = await worker.fetch(
      makeRequest(`/api/admin/items/config/${configId}/status`, {
        method: "POST",
        headers: { Authorization: `Bearer ${env.ADMIN_TOKEN}` },
        body: { status: "hidden" },
      }),
      env,
      ctx
    );
    assert.equal(adminHide.status, 200);
    await ctx.flush();

    const afterHide = await worker.fetch(makeRequest(`/api/configs/${configId}`), env, ctx);
    assert.equal(afterHide.status, 404);

    // Restore approved for report auto-hide test
    const adminRestore = await worker.fetch(
      makeRequest(`/api/admin/items/config/${configId}/status`, {
        method: "POST",
        headers: { Authorization: `Bearer ${env.ADMIN_TOKEN}` },
        body: { status: "approved" },
      }),
      env,
      ctx
    );
    assert.equal(adminRestore.status, 200);

    // 8. Report duplicate check + auto-hide at 5 distinct IPs
    const r1 = await worker.fetch(
      makeRequest(`/api/configs/${configId}/report`, { method: "POST", ip: "10.0.0.1", body: { reason: "test" } }),
      env,
      ctx
    );
    assert.equal(r1.status, 200);
    const r1Dup = await worker.fetch(
      makeRequest(`/api/configs/${configId}/report`, { method: "POST", ip: "10.0.0.1", body: { reason: "dup" } }),
      env,
      ctx
    );
    assert.equal(r1Dup.status, 409);

    for (let i = 2; i <= 5; i++) {
      const rr = await worker.fetch(
        makeRequest(`/api/configs/${configId}/report`, { method: "POST", ip: `10.0.0.${i}` }),
        env,
        ctx
      );
      assert.equal(rr.status, 200);
      const rrJson = await rr.json();
      assert.equal(rrJson.hidden, i === 5);
    }

    // 9. Delete linked shortcut unlinks parent config & evicts shortcut cache
    const delShortcut = await worker.fetch(
      makeRequest(`/api/shortcuts/${shortcutId}`, {
        method: "DELETE",
        headers: { "X-Author-Secret": authorSecretA },
      }),
      env,
      ctx
    );
    assert.equal(delShortcut.status, 200);
    await ctx.flush();

    const cfgRow = db.sqlite.prepare("SELECT linked_shortcut_pack_id FROM configs WHERE id = ?").get(configId);
    assert.equal(cfgRow.linked_shortcut_pack_id, null);
  } finally {
    globalThis.caches = prevCaches;
  }
});
