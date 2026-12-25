// Worker 端到端集成测试：CORS/CSP、限流回退、作者/配置/快捷方式全流程与管理审核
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

// 基于 node:sqlite 内存库模拟 Cloudflare D1 接口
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

// 模拟 Workers ExecutionContext（支持收集并等待 waitUntil 异步任务）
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

// 模拟 Cloudflare 边缘 Cache API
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

  // 1. 公开接口返回通配符 CORS，且不包含 Authorization 允许头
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

  // 2. 未授权跨站来源访问 /api/admin/* 预检返回 403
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

  // 3. 允许的管理后台来源原样回显并附带 Vary: Origin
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

  // 4. 非法来源未鉴权请求管理接口：不返回通配符 CORS 且携带 no-store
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

  // 5. 未配置 ADMIN_TOKEN 时返回 500 且不泄露通配符 CORS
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

  // 6. /admin 页面设置严格 CSP 与 X-Frame-Options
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

  // 首小时允许 5 次上传
  for (let i = 0; i < 5; i++) {
    await enforceAtomicRateLimits(db, ctx, [{ category: "upload", key: "ip-1" }], t0 + i * 1000);
  }
  await assert.rejects(
    () => enforceAtomicRateLimits(db, ctx, [{ category: "upload", key: "ip-1" }], t0 + 6000),
    (err) => err.status === 429 && err.retryAfterSeconds >= 1
  );

  // 推进两次 +1 小时以达到每日上限（5 + 5 + 5 = 15）
  const h1 = t0 + 3600_000;
  for (let i = 0; i < 5; i++) {
    await enforceAtomicRateLimits(db, ctx, [{ category: "upload", key: "ip-1" }], h1 + i * 1000);
  }
  const h2 = t0 + 7200_000;
  for (let i = 0; i < 5; i++) {
    await enforceAtomicRateLimits(db, ctx, [{ category: "upload", key: "ip-1" }], h2 + i * 1000);
  }

  // 推进至 h3：新小时桶未超限但日桶已达 15 上限并抛出 429，
  // 同时必须将新小时桶回退为 0，避免兄弟桶计数泄漏
  const h3 = t0 + 10800_000;
  await assert.rejects(
    () => enforceAtomicRateLimits(db, ctx, [{ category: "upload", key: "ip-1" }], h3),
    (err) => err.status === 429 && /每日最多/.test(err.message)
  );
  const hrBucketRow = db.sqlite
    .prepare("SELECT count FROM rate_limits WHERE bucket_key LIKE 'upload:hr:ip-1:%' ORDER BY reset_at DESC LIMIT 1")
    .get();
  assert.equal(Number(hrBucketRow.count), 0);

  // 推进至次日：过期桶自动重置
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

    // 1. 注册作者 A，并验证作者 B 大小写冲突拦截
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

    // 2. 上传单个快捷方式 -> 自动过审且坐标偏移归零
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

    // 3. 上传关联快捷方式包的配置 -> 自动过审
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

    // 4. 无关键词查询列表（覆盖计数分支）并验证边缘缓存 MISS -> HIT
    const list1 = await worker.fetch(makeRequest("/api/configs?pageSize=20&page=1"), env, ctx);
    assert.equal(list1.status, 200);
    assert.equal(list1.headers.get("X-Cache"), "MISS");
    const list1Json = await list1.json();
    assert.equal(list1Json.pagination.total, 1);
    await ctx.flush();

    // 参数顺序重排后仍命中同一规范化缓存键
    const list2 = await worker.fetch(makeRequest("/api/configs?page=1&pageSize=20"), env, ctx);
    assert.equal(list2.status, 200);
    assert.equal(list2.headers.get("X-Cache"), "HIT");

    // 5. 搜索快捷方式 q 命中 items_search_text（动作/包名/标题）
    const searchShortcut = await worker.fetch(
      makeRequest("/api/shortcuts?entryType=single&q=android.settings"),
      env,
      ctx
    );
    assert.equal(searchShortcut.status, 200);
    const searchJson = await searchShortcut.json();
    assert.equal(searchJson.items.length, 1);
    assert.equal(searchJson.items[0].id, shortcutId);

    // 6. 详情边缘缓存 + ETag 304 + ?download=1 旁路计数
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

    // 7. 管理员变更状态时失效详情边缘缓存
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

    // 恢复上架状态，供后续举报自动隐藏测试使用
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

    // 8. 举报防重校验，以及累计 5 个不同 IP 后自动隐藏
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

    // 9. 删除关联快捷方式包后解除父配置关联并失效快捷方式缓存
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

// 基于内存 Map 模拟 Cloudflare R2 Bucket
function createMemoryR2() {
  const objects = new Map();
  return {
    objects,
    async put(key, value, options = {}) {
      const bytes = value instanceof Uint8Array ? value.slice() : new Uint8Array(value);
      objects.set(key, {
        bytes,
        size: bytes.byteLength,
        httpMetadata: options.httpMetadata || {},
        customMetadata: options.customMetadata || {},
      });
    },
    async get(key) {
      const entry = objects.get(key);
      if (!entry) return null;
      return {
        size: entry.size,
        httpMetadata: entry.httpMetadata,
        customMetadata: entry.customMetadata,
        body: new Blob([entry.bytes]).stream(),
      };
    },
    async delete(key) {
      objects.delete(key);
    },
  };
}

function makeTestPng(width = 128, height = 128, seed = 1) {
  const buf = new Uint8Array(32);
  buf.set([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a], 0);
  buf.set([0x00, 0x00, 0x00, 0x0d, 0x49, 0x48, 0x44, 0x52], 8);
  const dv = new DataView(buf.buffer);
  dv.setUint32(16, width, false);
  dv.setUint32(20, height, false);
  buf[28] = seed & 0xff;
  buf[29] = (seed >> 8) & 0xff;
  return buf;
}

function makeFodMultipartRequest(meta, fileBytes, { filename = "icon.png", mime = "image/png", secret, ip = "203.0.113.55" } = {}) {
  const form = new FormData();
  form.set("metadata", JSON.stringify(meta));
  form.set("file", new Blob([fileBytes], { type: mime }), filename);
  return new Request("https://market.example.com/api/fod-icons", {
    method: "POST",
    headers: {
      "X-Author-Secret": secret,
      "CF-Connecting-IP": ip,
    },
    body: form,
  });
}

test("fod_icons full lifecycle: forced pending for official, dedup, admin preview/approve, media ETag, reports, delete + R2 cleanup", async () => {
  const db = createMemoryD1();
  const r2 = createMemoryR2();
  const env = makeEnv(db, { FOD_MEDIA: r2 });
  const ctx = createExecContext();
  const mockCaches = createMockEdgeCaches();
  const prevCaches = globalThis.caches;
  globalThis.caches = mockCaches;

  try {
    const officialSecret = "official-author-secret-0123456789abcdef";
    const reg = await worker.fetch(
      makeRequest("/api/author/me", {
        method: "PUT",
        headers: { "X-Author-Secret": officialSecret },
        body: { displayName: "官方账号" },
      }),
      env,
      ctx
    );
    assert.equal(reg.status, 200);
    const regJson = await reg.json();
    const authorId = regJson.author.id;

    // 赋予官方徽章，验证上传指纹图标仍强制进入 pending
    const markOfficial = await worker.fetch(
      makeRequest(`/api/admin/authors/${authorId}`, {
        method: "PATCH",
        headers: { Authorization: `Bearer ${env.ADMIN_TOKEN}` },
        body: { isOfficial: true, badgeLabel: "官方" },
      }),
      env,
      ctx
    );
    assert.equal(markOfficial.status, 200);

    const pngBytes = makeTestPng(160, 160, 42);
    const uploadRes = await worker.fetch(
      makeFodMultipartRequest(
        {
          name: "官方星环",
          description: "纯黑息屏推荐",
          tags: ["星环", "极简"],
          recScale: 1.2,
          recAlpha: 0.75,
          recCropShape: 1,
        },
        pngBytes,
        { secret: officialSecret }
      ),
      env,
      ctx
    );
    assert.equal(uploadRes.status, 201);
    const uploadJson = await uploadRes.json();
    assert.equal(uploadJson.status, "pending");
    assert.equal("scene" in uploadJson.item, false);
    assert.equal(uploadJson.item.width, 160);
    assert.equal(uploadJson.item.authorIsOfficial, true);
    const fodId = uploadJson.id;
    assert.equal(r2.objects.size, 1);

    // 重复图片上传返回 409 Conflict
    const dupRes = await worker.fetch(
      makeFodMultipartRequest(
        { name: "重复星环" },
        pngBytes,
        { secret: officialSecret }
      ),
      env,
      ctx
    );
    assert.equal(dupRes.status, 409);
    const dupJson = await dupRes.json();
    assert.equal(dupJson.existingId, fodId);

    // pending 期间公开列表/详情/媒体不可见
    const listPending = await worker.fetch(makeRequest("/api/fod-icons"), env, ctx);
    assert.equal((await listPending.json()).items.length, 0);
    const detailPending = await worker.fetch(makeRequest(`/api/fod-icons/${fodId}`), env, ctx);
    assert.equal(detailPending.status, 404);
    const mediaPending = await worker.fetch(makeRequest(`/api/fod-icons/${fodId}/media`), env, ctx);
    assert.equal(mediaPending.status, 404);

    // 管理员可查看待审详情与 R2 二进制媒体，并通过上架
    const adminList = await worker.fetch(
      makeRequest("/api/admin/items?kind=fod_icon&status=pending", {
        headers: { Authorization: `Bearer ${env.ADMIN_TOKEN}` },
      }),
      env,
      ctx
    );
    assert.equal(adminList.status, 200);
    assert.equal((await adminList.json()).items.length, 1);

    const adminDetail = await worker.fetch(
      makeRequest(`/api/admin/items/fod_icon/${fodId}`, {
        headers: { Authorization: `Bearer ${env.ADMIN_TOKEN}` },
      }),
      env,
      ctx
    );
    assert.equal(adminDetail.status, 200);
    const adminDetailJson = await adminDetail.json();
    assert.equal(adminDetailJson.adminMediaUrl, `/api/admin/items/fod_icon/${fodId}/media`);

    const adminMedia = await worker.fetch(
      makeRequest(adminDetailJson.adminMediaUrl, {
        headers: { Authorization: `Bearer ${env.ADMIN_TOKEN}` },
      }),
      env,
      ctx
    );
    assert.equal(adminMedia.status, 200);
    assert.equal(adminMedia.headers.get("Content-Type"), "image/png");
    assert.equal(new Uint8Array(await adminMedia.arrayBuffer()).byteLength, pngBytes.byteLength);

    const approve = await worker.fetch(
      makeRequest(`/api/admin/items/fod_icon/${fodId}/status`, {
        method: "POST",
        headers: { Authorization: `Bearer ${env.ADMIN_TOKEN}` },
        body: { status: "approved" },
      }),
      env,
      ctx
    );
    assert.equal(approve.status, 200);

    // 上架后公开列表筛选、媒体下载与 ETag 304 均正常（旧客户端传入的 scene 查询参数会被忽略）
    const listOk = await worker.fetch(makeRequest("/api/fod-icons?animated=0&q=星环"), env, ctx);
    assert.equal(listOk.status, 200);
    assert.equal((await listOk.json()).items.length, 1);
    const listLegacyScene = await worker.fetch(makeRequest("/api/fod-icons?scene=aod&animated=0&q=星环"), env, ctx);
    assert.equal(listLegacyScene.status, 200);
    assert.equal((await listLegacyScene.json()).items.length, 1);

    const mediaOk = await worker.fetch(makeRequest(`/api/fod-icons/${fodId}/media`), env, ctx);
    assert.equal(mediaOk.status, 200);
    const etag = mediaOk.headers.get("ETag");
    assert.ok(etag);
    const media304 = await worker.fetch(
      makeRequest(`/api/fod-icons/${fodId}/media`, { headers: { "If-None-Match": etag } }),
      env,
      ctx
    );
    assert.equal(media304.status, 304);

    // ?download=1 异步递增下载次数
    const dl = await worker.fetch(makeRequest(`/api/fod-icons/${fodId}/media?download=1`), env, ctx);
    assert.equal(dl.status, 200);
    await ctx.flush();
    const dRow = db.sqlite.prepare("SELECT downloads FROM fod_icons WHERE id = ?").get(fodId);
    assert.equal(dRow.downloads, 1);

    // 累计 5 次举报自动隐藏
    for (let i = 1; i <= 5; i++) {
      const rr = await worker.fetch(
        makeRequest(`/api/fod-icons/${fodId}/report`, { method: "POST", ip: `198.51.100.${i}` }),
        env,
        ctx
      );
      assert.equal(rr.status, 200);
      assert.equal((await rr.json()).hidden, i === 5);
    }

    // 作者自删同步清理 D1 与 R2
    const del = await worker.fetch(
      makeRequest(`/api/fod-icons/${fodId}`, {
        method: "DELETE",
        headers: { "X-Author-Secret": officialSecret },
      }),
      env,
      ctx
    );
    assert.equal(del.status, 200);
    await ctx.flush();
    assert.equal(r2.objects.size, 0);
    assert.equal(db.sqlite.prepare("SELECT COUNT(*) AS c FROM fod_icons").get().c, 0);
  } finally {
    globalThis.caches = prevCaches;
  }
});
