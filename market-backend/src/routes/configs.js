// 配置市场公开路由：列表检索、详情下载（含 ETag）与上传校验
import { matchPublicEdgeCache, storePublicEdgeCache } from "../cache.js";
import { formatConfigRow } from "../formatters.js";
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
  validateAndNormalizeConfig,
  validateUploadMetadata,
} from "../validator.js";
import { findAuthorBySecretHash, prepareAuthorUpsert } from "./authors.js";

// GET /api/configs：支持关键字、布局/材质筛选、排序与边缘缓存
export async function handleListConfigs(url, request, env, ctx) {
  const cached = await matchPublicEdgeCache(url, request);
  if (cached) return cached;

  const { page, pageSize, offset } = parsePagination(url);
  const where = ["c.status = 'approved'"];
  const params = [];

  const q = normalizeSearchQuery(url.searchParams.get("q"));
  if (q) {
    const pattern = `%${escapeLike(q)}%`;
    where.push(
      "(c.name LIKE ? ESCAPE '\\' OR c.description LIKE ? ESCAPE '\\' OR COALESCE(a.display_name, c.author) LIKE ? ESCAPE '\\' OR c.tags_json LIKE ? ESCAPE '\\')"
    );
    params.push(pattern, pattern, pattern, pattern);
  }

  const layoutParam = url.searchParams.get("layout");
  if (layoutParam !== null && layoutParam !== "") {
    const layout = Number.parseInt(layoutParam, 10);
    if (!Number.isFinite(layout)) return errorResponse(400, "layout 参数无效");
    where.push("c.layout_style = ?");
    params.push(layout);
  }

  const materialParam = url.searchParams.get("material");
  if (materialParam !== null && materialParam !== "") {
    const material = Number.parseInt(materialParam, 10);
    if (!Number.isFinite(material)) return errorResponse(400, "material 参数无效");
    where.push("c.material_style = ?");
    params.push(material);
  }

  const hasShortcutsParam = url.searchParams.get("hasShortcuts");
  if (hasShortcutsParam === "1" || hasShortcutsParam === "true") {
    where.push("c.has_shortcuts = 1");
  } else if (hasShortcutsParam === "0" || hasShortcutsParam === "false") {
    where.push("c.has_shortcuts = 0");
  }

  const sort =
    url.searchParams.get("sort") === "downloads"
      ? "c.downloads DESC, c.created_at DESC"
      : "c.created_at DESC";
  const whereSql = where.join(" AND ");
  const countFromSql = q
    ? "FROM configs c LEFT JOIN authors a ON c.author_id = a.id"
    : "FROM configs c";

  const [countRes, listRes] = await env.DB.batch([
    env.DB
      .prepare(`SELECT COUNT(*) AS total ${countFromSql} WHERE ${whereSql}`)
      .bind(...params),
    env.DB
      .prepare(
        `SELECT c.id, c.name, c.description,
                COALESCE(a.display_name, c.author) AS author,
                c.author_id,
                COALESCE(a.is_official, 0) AS author_is_official,
                COALESCE(a.badge_label, '') AS author_badge_label,
                sp.id AS linked_pack_id,
                sp.name AS linked_pack_name,
                sp.shortcut_count AS linked_pack_shortcut_count,
                sp.folder_count AS linked_pack_folder_count,
                sp.has_root_risk AS linked_pack_has_root_risk,
                sp.custom_image_count AS linked_pack_custom_image_count,
                c.tags_json, c.layout_style, c.material_style, c.key_count,
                c.shortcut_count, c.has_shortcuts, c.custom_image_count, c.has_root_risk, c.risk_summary_json,
                c.review_reasons_json, c.min_app_version_code, c.app_version, c.downloads, c.reports_count,
                c.status, c.sha256, c.size_bytes, c.created_at, c.updated_at
         FROM configs c
         LEFT JOIN authors a ON c.author_id = a.id
         LEFT JOIN shortcut_packs sp ON c.linked_shortcut_pack_id = sp.id AND sp.status = 'approved'
         WHERE ${whereSql}
         ORDER BY ${sort}
         LIMIT ? OFFSET ?`
      )
      .bind(...params, pageSize, offset),
  ]);

  const total = Number(countRes.results?.[0]?.total || 0);
  const totalPages = Math.max(1, Math.ceil(total / pageSize));
  const items = (listRes.results || []).map((r) => formatConfigRow(r));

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

// GET /api/configs/:id：支持 ETag 协商与 ?download=1 下载计数旁路
export async function handleGetConfigDetail(id, url, request, env, ctx) {
  const isDownload = url.searchParams.get("download") === "1";
  if (!isDownload) {
    const cached = await matchPublicEdgeCache(url, request, { etagAware: true });
    if (cached) return cached;
  }

  const row = await env.DB
    .prepare(
      `SELECT c.id, c.name, c.description,
              COALESCE(a.display_name, c.author) AS author,
              c.author_id,
              COALESCE(a.is_official, 0) AS author_is_official,
              COALESCE(a.badge_label, '') AS author_badge_label,
              sp.id AS linked_pack_id,
              sp.name AS linked_pack_name,
              sp.shortcut_count AS linked_pack_shortcut_count,
              sp.folder_count AS linked_pack_folder_count,
              sp.has_root_risk AS linked_pack_has_root_risk,
              sp.custom_image_count AS linked_pack_custom_image_count,
              sp.updated_at AS linked_pack_updated_at,
              c.tags_json, c.layout_style, c.material_style,
              c.key_count, c.shortcut_count, c.has_shortcuts, c.custom_image_count, c.has_root_risk,
              c.risk_summary_json, c.review_reasons_json, c.min_app_version_code, c.app_version,
              c.downloads, c.reports_count, c.status, c.sha256, c.size_bytes, c.created_at, c.updated_at,
              b.json_body
       FROM configs c
       JOIN config_bodies b ON b.id = c.id
       LEFT JOIN authors a ON c.author_id = a.id
       LEFT JOIN shortcut_packs sp ON c.linked_shortcut_pack_id = sp.id AND sp.status = 'approved'
       WHERE c.id = ? AND c.status = 'approved'`
    )
    .bind(id)
    .first();

  if (!row) {
    return errorResponse(404, "配置不存在或未公开");
  }

  const item = formatConfigRow(row);
  const etagDigest = await sha256Hex(
    JSON.stringify([
      row.sha256,
      item.updatedAt,
      item.authorId,
      item.author,
      item.authorIsOfficial,
      item.authorBadgeLabel,
      item.linkedShortcutPackId,
      item.linkedShortcutPack ? item.linkedShortcutPack.name : null,
      Number(row.linked_pack_updated_at || 0),
    ])
  );
  const etag = `"${row.sha256.slice(0, 16)}-${etagDigest.slice(0, 16)}"`;
  const cacheControl = isDownload ? "no-store" : "public, max-age=60";

  if (isDownload) {
    ctx.waitUntil(
      env.DB.prepare("UPDATE configs SET downloads = downloads + 1 WHERE id = ? AND status = 'approved'")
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
      jsonBody: row.json_body,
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

// POST /api/configs：规范化配置正文、校验关联快捷包、限流去重后入库
export async function handleCreateConfig(request, env, ctx) {
  const { secretHash } = await readAuthorSecret(request, { required: true });
  const body = await readLimitedJsonBody(request);
  const existingAuthor = await findAuthorBySecretHash(env.DB, secretHash);
  const meta = validateUploadMetadata(body, { allowEmptyAuthor: Boolean(existingAuthor) });
  const displayName = meta.author || existingAuthor.display_name;
  const normalizedName = displayName.toLowerCase();

  const rawConfig = body.jsonBody !== undefined ? body.jsonBody : body.config;
  if (rawConfig === undefined) {
    throw new ValidationError("缺少 jsonBody 字段");
  }

  let linkedShortcutPackId = null;
  if (body.linkedShortcutPackId !== undefined && body.linkedShortcutPackId !== null) {
    if (typeof body.linkedShortcutPackId !== "string") {
      throw new ValidationError("linkedShortcutPackId 必须是字符串");
    }
    const trimmedPackId = body.linkedShortcutPackId.trim();
    if (trimmedPackId) {
      if (trimmedPackId.length > 128) {
        throw new ValidationError("linkedShortcutPackId 长度超出限制");
      }
      const pack = await env.DB
        .prepare("SELECT id, status, author_id FROM shortcut_packs WHERE id = ?")
        .bind(trimmedPackId)
        .first();
      if (!pack) {
        throw new ValidationError("关联的快捷包不存在");
      }
      const isApproved = pack.status === "approved";
      const isOwnPending =
        pack.status !== "hidden" && Boolean(existingAuthor && pack.author_id && pack.author_id === existingAuthor.id);
      if (!isApproved && !isOwnPending) {
        throw new ValidationError("只能关联已上架或本人上传的待审快捷包");
      }
      linkedShortcutPackId = pack.id;
    }
  }

  const normalized = validateAndNormalizeConfig(rawConfig);
  const sizeBytes = new TextEncoder().encode(normalized.jsonBody).byteLength;
  if (sizeBytes > MAX_PAYLOAD_BYTES) {
    throw new ValidationError("规范化后的配置正文超过 512 KB 上限", 413);
  }

  const sha256 = await sha256Hex(normalized.jsonBody);
  const dup = await env.DB
    .prepare("SELECT id, status FROM configs WHERE sha256 = ? AND status IN ('pending', 'approved') LIMIT 1")
    .bind(sha256)
    .first();
  if (dup) {
    return errorResponse(409, "配置市场中已存在相同内容", {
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
  const appVersion = meta.appVersion || normalized.appVersion;
  const compactRisks = compactRiskSummaryForMetadata(normalized.riskSummary);

  try {
    await env.DB.batch([
      ...authorPlan.statements,
      env.DB
        .prepare(
          `INSERT INTO configs (
            id, name, description, author, author_id, linked_shortcut_pack_id, tags_json,
            layout_style, material_style, key_count, shortcut_count, has_shortcuts,
            custom_image_count, has_root_risk, risk_summary_json, review_reasons_json,
            min_app_version_code, app_version, downloads, reports_count,
            status, sha256, size_bytes, manage_token_hash, created_at, updated_at
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 0, ?, ?, ?, ?, ?, ?)`
        )
        .bind(
          id,
          meta.name,
          meta.description,
          displayName,
          authorPlan.author.id,
          linkedShortcutPackId,
          JSON.stringify(meta.tags),
          normalized.layoutStyle,
          normalized.materialStyle,
          normalized.keyCount,
          normalized.shortcutCount,
          normalized.hasShortcuts ? 1 : 0,
          normalized.customImageCount,
          normalized.hasRootRisk ? 1 : 0,
          JSON.stringify(compactRisks),
          JSON.stringify(normalized.reviewReasons),
          meta.minAppVersionCode,
          appVersion,
          normalized.status,
          sha256,
          sizeBytes,
          manageTokenHash,
          now,
          now
        ),
      env.DB.prepare("INSERT INTO config_bodies (id, json_body) VALUES (?, ?)").bind(id, normalized.jsonBody),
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
      `SELECT c.id, c.name, c.description,
              COALESCE(a.display_name, c.author) AS author,
              c.author_id,
              COALESCE(a.is_official, 0) AS author_is_official,
              COALESCE(a.badge_label, '') AS author_badge_label,
              sp.id AS linked_pack_id,
              sp.name AS linked_pack_name,
              sp.shortcut_count AS linked_pack_shortcut_count,
              sp.folder_count AS linked_pack_folder_count,
              sp.has_root_risk AS linked_pack_has_root_risk,
              sp.custom_image_count AS linked_pack_custom_image_count,
              c.tags_json, c.layout_style, c.material_style, c.key_count,
              c.shortcut_count, c.has_shortcuts, c.custom_image_count, c.has_root_risk, c.risk_summary_json,
              c.review_reasons_json, c.min_app_version_code, c.app_version, c.downloads, c.reports_count,
              c.status, c.sha256, c.size_bytes, c.created_at, c.updated_at
       FROM configs c
       LEFT JOIN authors a ON c.author_id = a.id
       LEFT JOIN shortcut_packs sp ON c.linked_shortcut_pack_id = sp.id AND sp.status = 'approved'
       WHERE c.id = ?`
    )
    .bind(id)
    .first();

  return jsonResponse(
    {
      ok: true,
      id,
      status: normalized.status,
      reviewReasons: normalized.reviewReasons,
      manageToken,
      item: formatConfigRow(createdRow),
    },
    201
  );
}
