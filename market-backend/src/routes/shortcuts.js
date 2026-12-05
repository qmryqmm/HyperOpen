// 快捷方式市场公开路由：列表筛选、详情下载（含 ETag）与上传审核
import { matchPublicEdgeCache, storePublicEdgeCache } from "../cache.js";
import { formatShortcutRow } from "../formatters.js";
import {
  errorResponse,
  escapeLike,
  etagMatches,
  generateManageToken,
  getClientIpHash,
  isUniqueConstraintError,
  jsonResponse,
  normalizeSearchQuery,
  parsePagination,
  publicCorsHeaders,
  readAuthorSecret,
  readLimitedJsonBody,
  sha256Hex,
} from "../http.js";
import { enforceAtomicRateLimits, refundRateLimitBuckets } from "../rateLimit.js";
import {
  MAX_PAYLOAD_BYTES,
  ValidationError,
  compactRiskSummaryForMetadata,
  normalizeShortcuts,
  validateShortcutEntryType,
  validateUploadMetadata,
} from "../validator.js";
import { findAuthorBySecretHash, prepareAuthorUpsert } from "./authors.js";

// GET /api/shortcuts：支持形态、动作类型、高危/自定义图筛选与边缘缓存
export async function handleListShortcuts(url, request, env, ctx) {
  const cached = await matchPublicEdgeCache(url, request);
  if (cached) return cached;

  const { page, pageSize, offset } = parsePagination(url);
  const where = ["s.status = 'approved'"];
  const params = [];

  const q = normalizeSearchQuery(url.searchParams.get("q"));
  if (q) {
    const pattern = `%${escapeLike(q)}%`;
    where.push(
      "(s.name LIKE ? ESCAPE '\\' OR s.description LIKE ? ESCAPE '\\' OR COALESCE(a.display_name, s.author) LIKE ? ESCAPE '\\' OR s.tags_json LIKE ? ESCAPE '\\' OR s.items_search_text LIKE ? ESCAPE '\\')"
    );
    params.push(pattern, pattern, pattern, pattern, pattern);
  }

  const actionType = (url.searchParams.get("actionType") || "").trim().toUpperCase();
  if (actionType) {
    if (!/^[A-Z0-9_]{1,32}$/.test(actionType)) {
      return errorResponse(400, "actionType 参数无效");
    }
    where.push("s.action_types_json LIKE ? ESCAPE '\\'");
    params.push(`%"${escapeLike(actionType)}"%`);
  }

  const hasRoot = url.searchParams.get("hasRoot");
  if (hasRoot === "1" || hasRoot === "true") {
    where.push("s.has_root_risk = 1");
  } else if (hasRoot === "0" || hasRoot === "false") {
    where.push("s.has_root_risk = 0");
  }

  const hasImages = url.searchParams.get("hasImages");
  if (hasImages === "1" || hasImages === "true") {
    where.push("s.custom_image_count > 0");
  } else if (hasImages === "0" || hasImages === "false") {
    where.push("s.custom_image_count = 0");
  }

  const entryType = (url.searchParams.get("entryType") || "").trim().toLowerCase();
  if (entryType && entryType !== "all" && entryType !== "single" && entryType !== "pack") {
    return errorResponse(400, "entryType 参数仅支持 all / single / pack");
  }
  if (entryType === "single" || entryType === "pack") {
    where.push("s.entry_type = ?");
    params.push(entryType);
  }

  const sort =
    url.searchParams.get("sort") === "downloads"
      ? "s.downloads DESC, s.created_at DESC"
      : "s.created_at DESC";
  const whereSql = where.join(" AND ");
  const countFromSql = q
    ? "FROM shortcut_packs s LEFT JOIN authors a ON s.author_id = a.id"
    : "FROM shortcut_packs s";

  const [countRes, listRes] = await env.DB.batch([
    env.DB
      .prepare(`SELECT COUNT(*) AS total ${countFromSql} WHERE ${whereSql}`)
      .bind(...params),
    env.DB
      .prepare(
        `SELECT s.id, s.name, s.description,
                COALESCE(a.display_name, s.author) AS author,
                s.author_id,
                COALESCE(a.is_official, 0) AS author_is_official,
                COALESCE(a.badge_label, '') AS author_badge_label,
                s.entry_type, s.preview_item_json,
                s.tags_json, s.shortcut_count, s.folder_count, s.action_types_json,
                s.custom_image_count, s.has_root_risk, s.risk_summary_json, s.review_reasons_json,
                s.min_app_version_code, s.app_version, s.downloads, s.reports_count, s.status, s.sha256,
                s.size_bytes, s.created_at, s.updated_at
         FROM shortcut_packs s
         LEFT JOIN authors a ON s.author_id = a.id
         WHERE ${whereSql}
         ORDER BY ${sort}
         LIMIT ? OFFSET ?`
      )
      .bind(...params, pageSize, offset),
  ]);

  const total = Number(countRes.results?.[0]?.total || 0);
  const totalPages = Math.max(1, Math.ceil(total / pageSize));
  const items = (listRes.results || []).map(formatShortcutRow);

  const response = jsonResponse(
    {
      ok: true,
      items,
      pagination: {
        page,
        pageSize,
        total,
        totalPages,
        hasMore: page < totalPages,
      },
    },
    200,
    {
      "Cache-Control": "public, max-age=30, stale-while-revalidate=60",
      "X-Cache": "MISS",
    }
  );
  storePublicEdgeCache(url, response, ctx);
  return response;
}

// GET /api/shortcuts/:id：支持 ETag 协商与 ?download=1 下载计数旁路
export async function handleGetShortcutDetail(id, url, request, env, ctx) {
  const isDownload = url.searchParams.get("download") === "1";
  if (!isDownload) {
    const cached = await matchPublicEdgeCache(url, request, { etagAware: true });
    if (cached) return cached;
  }

  const row = await env.DB
    .prepare(
      `SELECT s.id, s.name, s.description,
              COALESCE(a.display_name, s.author) AS author,
              s.author_id,
              COALESCE(a.is_official, 0) AS author_is_official,
              COALESCE(a.badge_label, '') AS author_badge_label,
              s.entry_type, s.preview_item_json,
              s.tags_json, s.shortcut_count, s.folder_count,
              s.action_types_json, s.custom_image_count, s.has_root_risk, s.risk_summary_json,
              s.review_reasons_json, s.min_app_version_code, s.app_version, s.downloads,
              s.reports_count, s.status, s.sha256, s.size_bytes, s.created_at, s.updated_at,
              b.shortcuts_json
       FROM shortcut_packs s
       JOIN shortcut_pack_bodies b ON b.id = s.id
       LEFT JOIN authors a ON s.author_id = a.id
       WHERE s.id = ? AND s.status = 'approved'`
    )
    .bind(id)
    .first();

  if (!row) {
    return errorResponse(404, "快捷包不存在或未公开");
  }

  const item = formatShortcutRow(row);
  const etagDigest = await sha256Hex(
    JSON.stringify([
      row.sha256,
      item.entryType,
      item.updatedAt,
      item.authorId,
      item.author,
      item.authorIsOfficial,
      item.authorBadgeLabel,
    ])
  );
  const etag = `"${row.sha256.slice(0, 16)}-${etagDigest.slice(0, 16)}"`;
  const cacheControl = isDownload ? "no-store" : "public, max-age=60";

  if (isDownload) {
    ctx.waitUntil(
      env.DB.prepare("UPDATE shortcut_packs SET downloads = downloads + 1 WHERE id = ? AND status = 'approved'")
        .bind(id)
        .run()
        .catch(() => {})
    );
  }

  if (etagMatches(request.headers.get("If-None-Match"), etag)) {
    return new Response(null, {
      status: 304,
      headers: {
        ...publicCorsHeaders(),
        ETag: etag,
        "Cache-Control": cacheControl,
        "X-Cache": isDownload ? "BYPASS" : "MISS",
      },
    });
  }

  const response = jsonResponse(
    {
      ok: true,
      item,
      shortcutsJson: row.shortcuts_json,
      sha256: row.sha256,
    },
    200,
    {
      ETag: etag,
      "Cache-Control": cacheControl,
      "X-Cache": isDownload ? "BYPASS" : "MISS",
    }
  );
  if (!isDownload) {
    storePublicEdgeCache(url, response, ctx);
  }
  return response;
}

// POST /api/shortcuts：校验规范化快捷项，含高危动作或自定义图自动进入待审
export async function handleCreateShortcutPack(request, env, ctx) {
  const { secretHash } = await readAuthorSecret(request, { required: true });
  const body = await readLimitedJsonBody(request);
  if (typeof body !== "object" || body === null || Array.isArray(body)) {
    throw new ValidationError("请求体必须是 JSON 对象");
  }
  const entryType = validateShortcutEntryType(body.entryType);
  const existingAuthor = await findAuthorBySecretHash(env.DB, secretHash);
  const meta = validateUploadMetadata(body, {
    allowEmptyAuthor: Boolean(existingAuthor),
    allowEmptyName: entryType === "single",
  });
  const displayName = meta.author || existingAuthor.display_name;
  const normalizedName = displayName.toLowerCase();

  let rawShortcuts;
  if (body.shortcutsJson !== undefined) {
    if (typeof body.shortcutsJson !== "string") {
      throw new ValidationError("shortcutsJson 必须是 JSON 数组字符串");
    }
    try {
      rawShortcuts = JSON.parse(body.shortcutsJson);
    } catch {
      throw new ValidationError("shortcutsJson 不是合法的 JSON");
    }
  } else if (body.shortcuts !== undefined) {
    rawShortcuts = body.shortcuts;
  } else {
    throw new ValidationError("缺少 shortcutsJson 字段");
  }

  const normalized = normalizeShortcuts(rawShortcuts, { forceZeroOffsets: true });
  let resolvedName = meta.name;
  let previewItemJson = "";
  let hashSource = normalized.shortcutsJson;

  if (entryType === "single") {
    if (normalized.shortcutCount !== 1) {
      throw new ValidationError("单个快捷方式上传只能包含 1 个快捷项");
    }
    resolvedName = meta.name || (normalized.items[0].title || "").trim().slice(0, 60);
    if (!resolvedName) {
      throw new ValidationError("快捷方式名称不能为空");
    }
    previewItemJson = JSON.stringify(normalized.items[0]);
    hashSource = `single:${normalized.shortcutsJson}`;
  } else if (normalized.shortcutCount === 0) {
    throw new ValidationError("快捷方式包至少需要包含 1 个快捷方式");
  }

  const sizeBytes = new TextEncoder().encode(normalized.shortcutsJson).byteLength;
  if (sizeBytes > MAX_PAYLOAD_BYTES) {
    throw new ValidationError("快捷包正文超过 512 KB 上限", 413);
  }

  const sha256 = await sha256Hex(hashSource);
  const dup = await env.DB
    .prepare("SELECT id, status FROM shortcut_packs WHERE sha256 = ? AND status IN ('pending', 'approved') LIMIT 1")
    .bind(sha256)
    .first();
  if (dup) {
    return errorResponse(409, "快捷方式市场中已存在相同内容", {
      existingId: dup.id,
      existingStatus: dup.status,
    });
  }

  const now = Date.now();
  const authorPlan = await prepareAuthorUpsert(
    env.DB,
    existingAuthor,
    secretHash,
    displayName,
    normalizedName,
    now
  );

  const ipHash = await getClientIpHash(request, env);
  const rateChecks = [{ category: "upload", key: ipHash }];
  if (authorPlan.renamed) {
    rateChecks.push({ category: "rename", key: secretHash });
  }
  const consumedBuckets = await enforceAtomicRateLimits(env.DB, ctx, rateChecks, now);

  const id = crypto.randomUUID();
  const manageToken = generateManageToken();
  const manageTokenHash = await sha256Hex(manageToken);
  const reviewReasons = [];
  if (normalized.hasRootRisk) reviewReasons.push("root_action");
  if (normalized.customImageCount > 0) reviewReasons.push("custom_image");
  const status = reviewReasons.length > 0 ? "pending" : "approved";
  const compactRisks = compactRiskSummaryForMetadata(normalized.riskSummary);

  try {
    await env.DB.batch([
      ...authorPlan.statements,
      env.DB
        .prepare(
          `INSERT INTO shortcut_packs (
            id, name, description, author, author_id, entry_type, preview_item_json, tags_json, shortcut_count, folder_count, action_types_json,
            items_search_text, custom_image_count, has_root_risk, risk_summary_json, review_reasons_json,
            min_app_version_code, app_version, downloads, reports_count, status, sha256,
            size_bytes, manage_token_hash, created_at, updated_at
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 0, ?, ?, ?, ?, ?, ?)`
        )
        .bind(
          id,
          resolvedName,
          meta.description,
          displayName,
          authorPlan.author.id,
          entryType,
          previewItemJson,
          JSON.stringify(meta.tags),
          normalized.shortcutCount,
          normalized.folderCount,
          JSON.stringify(normalized.actionTypes),
          normalized.itemsSearchText,
          normalized.customImageCount,
          normalized.hasRootRisk ? 1 : 0,
          JSON.stringify(compactRisks),
          JSON.stringify(reviewReasons),
          meta.minAppVersionCode,
          meta.appVersion,
          status,
          sha256,
          sizeBytes,
          manageTokenHash,
          now,
          now
        ),
      env.DB
        .prepare("INSERT INTO shortcut_pack_bodies (id, shortcuts_json) VALUES (?, ?)")
        .bind(id, normalized.shortcutsJson),
    ]);
  } catch (err) {
    await refundRateLimitBuckets(env.DB, consumedBuckets).catch(() => {});
    if (isUniqueConstraintError(err)) {
      return errorResponse(409, "该作者昵称已被其他设备占用");
    }
    throw err;
  }

  const createdRow = await env.DB
    .prepare(
      `SELECT s.id, s.name, s.description,
              COALESCE(a.display_name, s.author) AS author,
              s.author_id,
              COALESCE(a.is_official, 0) AS author_is_official,
              COALESCE(a.badge_label, '') AS author_badge_label,
              s.entry_type, s.preview_item_json,
              s.tags_json, s.shortcut_count, s.folder_count, s.action_types_json,
              s.custom_image_count, s.has_root_risk, s.risk_summary_json, s.review_reasons_json,
              s.min_app_version_code, s.app_version, s.downloads, s.reports_count, s.status, s.sha256,
              s.size_bytes, s.created_at, s.updated_at
       FROM shortcut_packs s
       LEFT JOIN authors a ON s.author_id = a.id
       WHERE s.id = ?`
    )
    .bind(id)
    .first();

  return jsonResponse(
    {
      ok: true,
      id,
      status,
      reviewReasons,
      manageToken,
      item: formatShortcutRow(createdRow),
    },
    201
  );
}
