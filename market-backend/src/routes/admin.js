// 管理后台 /api/admin/* 路由处理：条目审核、作者管理与举报详情
import { evictItemDetailEdgeCache } from "../cache.js";
import {
  formatAdminAuthor,
  formatConfigRow,
  formatFodIconRow,
  formatShortcutRow,
  formatUnifiedAdminRow,
  safeParseJsonArray,
} from "../formatters.js";
import {
  adminCorsHeaders,
  adminErrorResponse,
  adminJsonResponse,
  escapeLike,
  isUniqueConstraintError,
  normalizeSearchQuery,
  parsePagination,
  readLimitedJsonBody,
  verifyAdmin,
} from "../http.js";
import {
  ValidationError,
  normalizeShortcuts,
  validateAndNormalizeConfig,
  validateAuthorDisplayName,
  validateBadgeLabel,
} from "../validator.js";
import { executeDeleteItemBatch } from "./common.js";

// 联合分页查询配置、快捷方式与指纹图标条目（支持状态、形态与关键词筛选）
async function handleAdminListItems(url, request, env) {
  const { page, pageSize, offset } = parsePagination(url);
  const kind = url.searchParams.get("kind") || "all";
  if (!["all", "config", "shortcut", "fod_icon"].includes(kind)) {
    return adminErrorResponse(request, env, url, 400, "kind 参数仅支持 all / config / shortcut / fod_icon");
  }

  const status = url.searchParams.get("status") || "all";
  if (!["all", "pending", "approved", "hidden", "reported"].includes(status)) {
    return adminErrorResponse(
      request,
      env,
      url,
      400,
      "status 参数仅支持 all / pending / approved / hidden / reported"
    );
  }

  const entryType = (url.searchParams.get("entryType") || "all").trim().toLowerCase();
  if (!["all", "single", "pack"].includes(entryType)) {
    return adminErrorResponse(request, env, url, 400, "entryType 参数仅支持 all / single / pack");
  }

  const q = normalizeSearchQuery(url.searchParams.get("q"));

  function buildBranchFilter(alias, authorAlias, branchKind) {
    const conds = [];
    const params = [];
    if (status === "reported") {
      conds.push(`${alias}reports_count > 0`);
    } else if (status !== "all") {
      conds.push(`${alias}status = ?`);
      params.push(status);
    }
    if (branchKind === "shortcut" && (entryType === "single" || entryType === "pack")) {
      conds.push(`${alias}entry_type = ?`);
      params.push(entryType);
    }
    if (q) {
      const pattern = `%${escapeLike(q)}%`;
      if (branchKind === "shortcut") {
        conds.push(
          `(${alias}name LIKE ? ESCAPE '\\' OR ${alias}description LIKE ? ESCAPE '\\' OR COALESCE(${authorAlias}display_name, ${alias}author) LIKE ? ESCAPE '\\' OR ${alias}tags_json LIKE ? ESCAPE '\\' OR ${alias}items_search_text LIKE ? ESCAPE '\\')`
        );
        params.push(pattern, pattern, pattern, pattern, pattern);
      } else {
        conds.push(
          `(${alias}name LIKE ? ESCAPE '\\' OR ${alias}description LIKE ? ESCAPE '\\' OR COALESCE(${authorAlias}display_name, ${alias}author) LIKE ? ESCAPE '\\' OR ${alias}tags_json LIKE ? ESCAPE '\\')`
        );
        params.push(pattern, pattern, pattern, pattern);
      }
    }
    return {
      whereSql: conds.length ? conds.join(" AND ") : "1=1",
      params,
    };
  }

  const branches = [];
  const allParams = [];

  if ((kind === "all" || kind === "config") && entryType === "all") {
    const f = buildBranchFilter("c.", "a.", "config");
    branches.push(
      `SELECT 'config' AS kind, c.id, c.name, c.description,
              COALESCE(a.display_name, c.author) AS author,
              c.author_id,
              COALESCE(a.is_official, 0) AS author_is_official,
              COALESCE(a.badge_label, '') AS author_badge_label,
              sp.id AS linked_pack_id,
              sp.name AS linked_pack_name,
              sp.status AS linked_pack_status,
              sp.shortcut_count AS linked_pack_shortcut_count,
              sp.folder_count AS linked_pack_folder_count,
              sp.has_root_risk AS linked_pack_has_root_risk,
              sp.custom_image_count AS linked_pack_custom_image_count,
              NULL AS entry_type, NULL AS preview_item_json,
              c.tags_json, c.layout_style, c.material_style,
              c.key_count, c.shortcut_count, c.has_shortcuts, NULL AS folder_count, NULL AS action_types_json,
              NULL AS mime_type, NULL AS file_ext, NULL AS is_animated,
              NULL AS width, NULL AS height, NULL AS frame_count, NULL AS duration_ms,
              NULL AS rec_scale, NULL AS rec_alpha, NULL AS rec_crop_shape,
              NULL AS rec_gif_play_mode, NULL AS rec_gif_speed, NULL AS rec_gif_max_fps,
              c.custom_image_count, c.has_root_risk, c.risk_summary_json, c.review_reasons_json,
              c.min_app_version_code, c.app_version, c.downloads, c.reports_count, c.status, c.sha256,
              c.size_bytes, c.created_at, c.updated_at
       FROM configs c
       LEFT JOIN authors a ON c.author_id = a.id
       LEFT JOIN shortcut_packs sp ON c.linked_shortcut_pack_id = sp.id
       WHERE ${f.whereSql}`
    );
    allParams.push(...f.params);
  }

  if (kind === "all" || kind === "shortcut") {
    const f = buildBranchFilter("s.", "a.", "shortcut");
    branches.push(
      `SELECT 'shortcut' AS kind, s.id, s.name, s.description,
              COALESCE(a.display_name, s.author) AS author,
              s.author_id,
              COALESCE(a.is_official, 0) AS author_is_official,
              COALESCE(a.badge_label, '') AS author_badge_label,
              NULL AS linked_pack_id,
              NULL AS linked_pack_name,
              NULL AS linked_pack_status,
              NULL AS linked_pack_shortcut_count,
              NULL AS linked_pack_folder_count,
              NULL AS linked_pack_has_root_risk,
              NULL AS linked_pack_custom_image_count,
              s.entry_type, s.preview_item_json,
              s.tags_json, NULL AS layout_style, NULL AS material_style,
              NULL AS key_count, s.shortcut_count, NULL AS has_shortcuts, s.folder_count, s.action_types_json,
              NULL AS mime_type, NULL AS file_ext, NULL AS is_animated,
              NULL AS width, NULL AS height, NULL AS frame_count, NULL AS duration_ms,
              NULL AS rec_scale, NULL AS rec_alpha, NULL AS rec_crop_shape,
              NULL AS rec_gif_play_mode, NULL AS rec_gif_speed, NULL AS rec_gif_max_fps,
              s.custom_image_count, s.has_root_risk, s.risk_summary_json, s.review_reasons_json,
              s.min_app_version_code, s.app_version, s.downloads, s.reports_count, s.status, s.sha256,
              s.size_bytes, s.created_at, s.updated_at
       FROM shortcut_packs s
       LEFT JOIN authors a ON s.author_id = a.id
       WHERE ${f.whereSql}`
    );
    allParams.push(...f.params);
  }

  if ((kind === "all" || kind === "fod_icon") && entryType === "all") {
    const f = buildBranchFilter("f.", "a.", "fod_icon");
    branches.push(
      `SELECT 'fod_icon' AS kind, f.id, f.name, f.description,
              COALESCE(a.display_name, f.author) AS author,
              f.author_id,
              COALESCE(a.is_official, 0) AS author_is_official,
              COALESCE(a.badge_label, '') AS author_badge_label,
              NULL AS linked_pack_id,
              NULL AS linked_pack_name,
              NULL AS linked_pack_status,
              NULL AS linked_pack_shortcut_count,
              NULL AS linked_pack_folder_count,
              NULL AS linked_pack_has_root_risk,
              NULL AS linked_pack_custom_image_count,
              NULL AS entry_type, NULL AS preview_item_json,
              f.tags_json, NULL AS layout_style, NULL AS material_style,
              NULL AS key_count, NULL AS shortcut_count, NULL AS has_shortcuts, NULL AS folder_count, NULL AS action_types_json,
              f.mime_type, f.file_ext, f.is_animated,
              f.width, f.height, f.frame_count, f.duration_ms,
              f.rec_scale, f.rec_alpha, f.rec_crop_shape,
              f.rec_gif_play_mode, f.rec_gif_speed, f.rec_gif_max_fps,
              0 AS custom_image_count, 0 AS has_root_risk, '[]' AS risk_summary_json, f.review_reasons_json,
              f.min_app_version_code, f.app_version, f.downloads, f.reports_count, f.status, f.sha256,
              f.size_bytes, f.created_at, f.updated_at
       FROM fod_icons f
       LEFT JOIN authors a ON f.author_id = a.id
       WHERE ${f.whereSql}`
    );
    allParams.push(...f.params);
  }

  if (branches.length === 0) {
    return adminJsonResponse(request, env, url, {
      ok: true,
      items: [],
      pagination: {
        page,
        pageSize,
        total: 0,
        totalPages: 1,
        hasMore: false,
      },
    });
  }

  const unionSql = branches.join(" UNION ALL ");
  const [countRes, listRes] = await env.DB.batch([
    env.DB.prepare(`SELECT COUNT(*) AS total FROM (${unionSql})`).bind(...allParams),
    env.DB
      .prepare(`SELECT * FROM (${unionSql}) ORDER BY created_at DESC LIMIT ? OFFSET ?`)
      .bind(...allParams, pageSize, offset),
  ]);

  const total = Number(countRes.results?.[0]?.total || 0);
  const totalPages = Math.max(1, Math.ceil(total / pageSize));
  const items = (listRes.results || []).map(formatUnifiedAdminRow);

  return adminJsonResponse(request, env, url, {
    ok: true,
    items,
    pagination: {
      page,
      pageSize,
      total,
      totalPages,
      hasMore: page < totalPages,
    },
  });
}

// 获取条目完整正文、提取的自定义图片、高危摘要与举报记录
async function handleAdminGetItemDetail(kind, id, url, request, env) {
  if (kind !== "config" && kind !== "shortcut" && kind !== "fod_icon") {
    return adminErrorResponse(request, env, url, 400, "kind 必须是 config / shortcut / fod_icon");
  }

  let row;
  let rawBody;
  let extractedImages = [];
  let fullRiskSummary = [];
  let adminMediaUrl = null;

  if (kind === "config") {
    row = await env.DB
      .prepare(
        `SELECT c.id, c.name, c.description,
                COALESCE(a.display_name, c.author) AS author,
                c.author_id,
                COALESCE(a.is_official, 0) AS author_is_official,
                COALESCE(a.badge_label, '') AS author_badge_label,
                sp.id AS linked_pack_id,
                sp.name AS linked_pack_name,
                sp.status AS linked_pack_status,
                sp.shortcut_count AS linked_pack_shortcut_count,
                sp.folder_count AS linked_pack_folder_count,
                sp.has_root_risk AS linked_pack_has_root_risk,
                sp.custom_image_count AS linked_pack_custom_image_count,
                c.tags_json, c.layout_style, c.material_style,
                c.key_count, c.shortcut_count, c.has_shortcuts, c.custom_image_count, c.has_root_risk,
                c.risk_summary_json, c.review_reasons_json, c.min_app_version_code, c.app_version,
                c.downloads, c.reports_count, c.status, c.sha256, c.size_bytes, c.created_at, c.updated_at,
                b.json_body
         FROM configs c
         JOIN config_bodies b ON b.id = c.id
         LEFT JOIN authors a ON c.author_id = a.id
         LEFT JOIN shortcut_packs sp ON c.linked_shortcut_pack_id = sp.id
         WHERE c.id = ?`
      )
      .bind(id)
      .first();
    if (!row) return adminErrorResponse(request, env, url, 404, "配置不存在");
    rawBody = row.json_body;
    try {
      const inspected = validateAndNormalizeConfig(rawBody);
      extractedImages = inspected.extractedImages;
      fullRiskSummary = inspected.riskSummary;
    } catch {
      fullRiskSummary = safeParseJsonArray(row.risk_summary_json);
    }
  } else if (kind === "fod_icon") {
    row = await env.DB
      .prepare(
        `SELECT f.id, f.name, f.description,
                COALESCE(a.display_name, f.author) AS author,
                f.author_id,
                COALESCE(a.is_official, 0) AS author_is_official,
                COALESCE(a.badge_label, '') AS author_badge_label,
                f.tags_json, f.mime_type, f.file_ext, f.is_animated,
                f.width, f.height, f.frame_count, f.duration_ms,
                f.rec_scale, f.rec_alpha, f.rec_crop_shape,
                f.rec_gif_play_mode, f.rec_gif_speed, f.rec_gif_max_fps,
                f.review_reasons_json, f.min_app_version_code, f.app_version,
                f.downloads, f.reports_count, f.status, f.sha256,
                f.size_bytes, f.created_at, f.updated_at
         FROM fod_icons f
         LEFT JOIN authors a ON f.author_id = a.id
         WHERE f.id = ?`
      )
      .bind(id)
      .first();
    if (!row) return adminErrorResponse(request, env, url, 404, "指纹图标不存在");
    rawBody = JSON.stringify(formatFodIconRow(row));
    adminMediaUrl = `/api/admin/items/fod_icon/${encodeURIComponent(id)}/media`;
  } else {
    row = await env.DB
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
         WHERE s.id = ?`
      )
      .bind(id)
      .first();
    if (!row) return adminErrorResponse(request, env, url, 404, "快捷包不存在");
    rawBody = row.shortcuts_json;
    try {
      const inspected = normalizeShortcuts(JSON.parse(rawBody), { forceZeroOffsets: true });
      extractedImages = inspected.extractedImages;
      fullRiskSummary = inspected.riskSummary;
    } catch {
      fullRiskSummary = safeParseJsonArray(row.risk_summary_json);
    }
  }

  const reportRows = await env.DB
    .prepare(
      `SELECT id, ip_hash, reason, created_at
       FROM reports
       WHERE kind = ? AND item_id = ?
       ORDER BY created_at DESC
       LIMIT 50`
    )
    .bind(kind, id)
    .all();

  const reports = (reportRows.results || []).map((r) => ({
    id: Number(r.id),
    ipHashPrefix: String(r.ip_hash || "").slice(0, 12),
    reason: r.reason || "",
    createdAt: Number(r.created_at),
  }));

  const formattedItem =
    kind === "config"
      ? formatConfigRow(row, { includeLinkedStatus: true })
      : kind === "fod_icon"
        ? formatFodIconRow(row)
        : formatShortcutRow(row);

  return adminJsonResponse(request, env, url, {
    ok: true,
    kind,
    item: formattedItem,
    rawBody,
    ...(adminMediaUrl ? { adminMediaUrl } : {}),
    extractedImages: extractedImages.map((img) => ({
      path: img.path,
      field: img.field,
      mimeType: img.mimeType,
      sizeBytes: img.sizeBytes,
      dataUri: img.dataUri,
    })),
    riskSummary: fullRiskSummary,
    reports,
  });
}

// 管理员鉴权读取任意状态指纹图标的 R2 二进制媒体流（供 /admin blob 预览）
async function handleAdminGetFodIconMedia(id, url, request, env) {
  if (!env?.FOD_MEDIA) {
    return adminErrorResponse(request, env, url, 503, "服务端未绑定 R2 存储桶 FOD_MEDIA");
  }
  const row = await env.DB
    .prepare("SELECT r2_key, mime_type FROM fod_icons WHERE id = ?")
    .bind(id)
    .first();
  if (!row) {
    return adminErrorResponse(request, env, url, 404, "指纹图标不存在");
  }
  const object = await env.FOD_MEDIA.get(row.r2_key);
  if (!object) {
    return adminErrorResponse(request, env, url, 404, "R2 媒体文件不存在");
  }
  const headers = new Headers(adminCorsHeaders(request, env, url.origin));
  headers.set("Content-Type", row.mime_type || "application/octet-stream");
  headers.set("Cache-Control", "no-store");
  headers.set("X-Content-Type-Options", "nosniff");
  if (Number.isFinite(object.size) && object.size >= 0) {
    headers.set("Content-Length", String(object.size));
  }
  return new Response(object.body, { status: 200, headers });
}

function resolveAdminTable(kind) {
  if (kind === "config") return "configs";
  if (kind === "fod_icon") return "fod_icons";
  return "shortcut_packs";
}

// 更新条目审核状态并主动失效详情边缘缓存
async function handleAdminSetStatus(kind, id, url, request, env, ctx) {
  if (kind !== "config" && kind !== "shortcut" && kind !== "fod_icon") {
    return adminErrorResponse(request, env, url, 400, "kind 必须是 config / shortcut / fod_icon");
  }
  const body = await readLimitedJsonBody(request);
  const status = typeof body.status === "string" ? body.status.trim() : "";
  if (!["approved", "pending", "hidden"].includes(status)) {
    return adminErrorResponse(request, env, url, 400, "status 必须是 approved / pending / hidden");
  }

  const table = resolveAdminTable(kind);
  const now = Date.now();
  const res = await env.DB
    .prepare(`UPDATE ${table} SET status = ?, updated_at = ? WHERE id = ?`)
    .bind(status, now, id)
    .run();

  if (!res.meta || Number(res.meta.changes || 0) === 0) {
    return adminErrorResponse(request, env, url, 404, "条目不存在");
  }

  evictItemDetailEdgeCache(request.url, kind, id, ctx);
  return adminJsonResponse(request, env, url, { ok: true, kind, id, status });
}

// 永久删除条目及关联正文、举报记录，并失效详情缓存
async function handleAdminDeleteItem(kind, id, url, request, env, ctx) {
  if (kind !== "config" && kind !== "shortcut" && kind !== "fod_icon") {
    return adminErrorResponse(request, env, url, 400, "kind 必须是 config / shortcut / fod_icon");
  }
  const table = resolveAdminTable(kind);
  const existing = await env.DB.prepare(`SELECT id FROM ${table} WHERE id = ?`).bind(id).first();
  if (!existing) {
    return adminErrorResponse(request, env, url, 404, "条目不存在");
  }

  await executeDeleteItemBatch(env.DB, kind, id, env);
  evictItemDetailEdgeCache(request.url, kind, id, ctx);
  return adminJsonResponse(request, env, url, { ok: true, kind, id, deleted: true });
}

// 分页查询作者列表及名下作品统计
async function handleAdminListAuthors(url, request, env) {
  const { page, pageSize, offset } = parsePagination(url);
  const where = [];
  const params = [];

  const q = normalizeSearchQuery(url.searchParams.get("q"));
  if (q) {
    const pattern = `%${escapeLike(q)}%`;
    where.push(
      "(a.display_name LIKE ? ESCAPE '\\' OR a.normalized_name LIKE ? ESCAPE '\\' OR a.badge_label LIKE ? ESCAPE '\\' OR a.id LIKE ? ESCAPE '\\')"
    );
    params.push(pattern, pattern, pattern, pattern);
  }

  const official = (url.searchParams.get("official") || "").trim().toLowerCase();
  if (official === "1" || official === "true") {
    where.push("a.is_official = 1");
  } else if (official === "0" || official === "false") {
    where.push("a.is_official = 0");
  } else if (official && official !== "all") {
    return adminErrorResponse(
      request,
      env,
      url,
      400,
      "official 参数仅支持 all / 1 / 0 / true / false"
    );
  }

  const whereSql = where.length ? where.join(" AND ") : "1=1";

  const [countRes, listRes] = await env.DB.batch([
    env.DB.prepare(`SELECT COUNT(*) AS total FROM authors a WHERE ${whereSql}`).bind(...params),
    env.DB
      .prepare(
        `SELECT a.id, a.display_name, a.normalized_name, a.is_official, a.badge_label, a.created_at, a.updated_at,
                (SELECT COUNT(*) FROM configs c WHERE c.author_id = a.id) AS config_count,
                (SELECT COUNT(*) FROM shortcut_packs s WHERE s.author_id = a.id) AS shortcut_count,
                (SELECT COUNT(*) FROM fod_icons f WHERE f.author_id = a.id) AS fod_icon_count
         FROM authors a
         WHERE ${whereSql}
         ORDER BY a.is_official DESC, a.updated_at DESC, a.created_at DESC
         LIMIT ? OFFSET ?`
      )
      .bind(...params, pageSize, offset),
  ]);

  const total = Number(countRes.results?.[0]?.total || 0);
  const totalPages = Math.max(1, Math.ceil(total / pageSize));
  const items = (listRes.results || []).map(formatAdminAuthor);

  return adminJsonResponse(request, env, url, {
    ok: true,
    items,
    pagination: {
      page,
      pageSize,
      total,
      totalPages,
      hasMore: page < totalPages,
    },
  });
}

// 修改作者昵称、官方认证标记或徽章文案
async function handleAdminPatchAuthor(id, url, request, env) {
  const existing = await env.DB
    .prepare(
      "SELECT id, display_name, normalized_name, is_official, badge_label, created_at, updated_at FROM authors WHERE id = ?"
    )
    .bind(id)
    .first();
  if (!existing) {
    return adminErrorResponse(request, env, url, 404, "作者不存在");
  }

  const body = await readLimitedJsonBody(request);
  const hasIsOfficial = Object.prototype.hasOwnProperty.call(body, "isOfficial");
  const hasBadgeLabel = Object.prototype.hasOwnProperty.call(body, "badgeLabel");
  const hasDisplayName = Object.prototype.hasOwnProperty.call(body, "displayName");

  if (!hasIsOfficial && !hasBadgeLabel && !hasDisplayName) {
    return adminErrorResponse(
      request,
      env,
      url,
      400,
      "缺少可更新字段（isOfficial / badgeLabel / displayName）"
    );
  }

  let nextIsOfficial = Number(existing.is_official);
  if (hasIsOfficial) {
    if (typeof body.isOfficial !== "boolean") {
      throw new ValidationError("isOfficial 必须是布尔值");
    }
    nextIsOfficial = body.isOfficial ? 1 : 0;
  }

  let nextBadgeLabel = existing.badge_label || "";
  if (hasBadgeLabel) {
    nextBadgeLabel = validateBadgeLabel(body.badgeLabel);
  }

  let nextDisplayName = existing.display_name;
  let nextNormalizedName = existing.normalized_name;
  if (hasDisplayName) {
    const parsed = validateAuthorDisplayName(body.displayName);
    const conflict = await env.DB
      .prepare("SELECT id FROM authors WHERE normalized_name = ? AND id != ? LIMIT 1")
      .bind(parsed.normalizedName, id)
      .first();
    if (conflict) {
      return adminErrorResponse(request, env, url, 409, "该作者昵称已被其他设备占用");
    }
    nextDisplayName = parsed.displayName;
    nextNormalizedName = parsed.normalizedName;
  }

  const now = Date.now();
  try {
    await env.DB
      .prepare(
        `UPDATE authors
         SET display_name = ?, normalized_name = ?, is_official = ?, badge_label = ?, updated_at = ?
         WHERE id = ?`
      )
      .bind(nextDisplayName, nextNormalizedName, nextIsOfficial, nextBadgeLabel, now, id)
      .run();
  } catch (err) {
    if (isUniqueConstraintError(err)) {
      return adminErrorResponse(request, env, url, 409, "该作者昵称已被其他设备占用");
    }
    throw err;
  }

  const updated = await env.DB
    .prepare(
      `SELECT a.id, a.display_name, a.normalized_name, a.is_official, a.badge_label, a.created_at, a.updated_at,
              (SELECT COUNT(*) FROM configs c WHERE c.author_id = a.id) AS config_count,
              (SELECT COUNT(*) FROM shortcut_packs s WHERE s.author_id = a.id) AS shortcut_count,
              (SELECT COUNT(*) FROM fod_icons f WHERE f.author_id = a.id) AS fod_icon_count
       FROM authors a
       WHERE a.id = ?`
    )
    .bind(id)
    .first();

  return adminJsonResponse(request, env, url, { ok: true, author: formatAdminAuthor(updated) });
}

// 删除作者记录以释放昵称（原作品保留快照作者名并解绑 author_id）
async function handleAdminDeleteAuthor(id, url, request, env) {
  const existing = await env.DB
    .prepare("SELECT id, display_name FROM authors WHERE id = ?")
    .bind(id)
    .first();
  if (!existing) {
    return adminErrorResponse(request, env, url, 404, "作者不存在");
  }

  const now = Date.now();
  await env.DB.batch([
    env.DB
      .prepare("UPDATE configs SET author = ?, author_id = NULL, updated_at = ? WHERE author_id = ?")
      .bind(existing.display_name, now, id),
    env.DB
      .prepare("UPDATE shortcut_packs SET author = ?, author_id = NULL, updated_at = ? WHERE author_id = ?")
      .bind(existing.display_name, now, id),
    env.DB
      .prepare("UPDATE fod_icons SET author = ?, author_id = NULL, updated_at = ? WHERE author_id = ?")
      .bind(existing.display_name, now, id),
    env.DB.prepare("DELETE FROM authors WHERE id = ?").bind(id),
  ]);

  return adminJsonResponse(request, env, url, { ok: true, id, deleted: true });
}

// 管理接口统一鉴权与子路由分发入口
export async function handleAdminRequest(pathname, method, url, request, env, ctx) {
  const auth = await verifyAdmin(request, env);
  if (!auth.ok) {
    return adminErrorResponse(request, env, url, auth.status, auth.error);
  }

  if (pathname === "/api/admin/items") {
    if (method === "GET") return handleAdminListItems(url, request, env);
    return adminErrorResponse(request, env, url, 405, "Method Not Allowed");
  }

  const adminFodMediaMatch = /^\/api\/admin\/items\/fod_icon\/([^/]+)\/media$/.exec(pathname);
  if (adminFodMediaMatch) {
    if (method === "GET") {
      return handleAdminGetFodIconMedia(decodeURIComponent(adminFodMediaMatch[1]), url, request, env);
    }
    return adminErrorResponse(request, env, url, 405, "Method Not Allowed");
  }

  const adminStatusMatch = /^\/api\/admin\/items\/(config|shortcut|fod_icon)\/([^/]+)\/status$/.exec(pathname);
  if (adminStatusMatch) {
    if (method === "POST") {
      return handleAdminSetStatus(
        adminStatusMatch[1],
        decodeURIComponent(adminStatusMatch[2]),
        url,
        request,
        env,
        ctx
      );
    }
    return adminErrorResponse(request, env, url, 405, "Method Not Allowed");
  }

  const adminItemMatch = /^\/api\/admin\/items\/(config|shortcut|fod_icon)\/([^/]+)$/.exec(pathname);
  if (adminItemMatch) {
    const kind = adminItemMatch[1];
    const id = decodeURIComponent(adminItemMatch[2]);
    if (method === "GET") return handleAdminGetItemDetail(kind, id, url, request, env);
    if (method === "DELETE") return handleAdminDeleteItem(kind, id, url, request, env, ctx);
    return adminErrorResponse(request, env, url, 405, "Method Not Allowed");
  }

  if (pathname === "/api/admin/authors") {
    if (method === "GET") return handleAdminListAuthors(url, request, env);
    return adminErrorResponse(request, env, url, 405, "Method Not Allowed");
  }

  const adminAuthorMatch = /^\/api\/admin\/authors\/([^/]+)$/.exec(pathname);
  if (adminAuthorMatch) {
    const id = decodeURIComponent(adminAuthorMatch[1]);
    if (method === "PATCH") return handleAdminPatchAuthor(id, url, request, env);
    if (method === "DELETE") return handleAdminDeleteAuthor(id, url, request, env);
    return adminErrorResponse(request, env, url, 405, "Method Not Allowed");
  }

  return adminErrorResponse(request, env, url, 404, "Admin API 路径不存在");
}
