// 指纹图标市场公开路由：列表筛选、详情查询、R2 媒体读取与人工审核上传
import { matchPublicEdgeCache, storePublicEdgeCache } from "../cache.js";
import {
  MAX_FOD_MULTIPART_BYTES,
  validateFodIconBinary,
  validateFodIconMeta,
} from "../fodValidator.js";
import { formatFodIconRow } from "../formatters.js";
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
  readLimitedBytes,
  sha256Hex,
  sha256HexBytes,
} from "../http.js";
import { enforceAtomicRateLimits, refundRateLimitBuckets } from "../rateLimit.js";
import { ValidationError } from "../validator.js";
import { findAuthorBySecretHash, prepareAuthorUpsert } from "./authors.js";

const FOD_SELECT_COLUMNS = `
  f.id, f.name, f.description,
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
`;

// GET /api/fod-icons：支持搜索、动图/静态、格式筛选与边缘缓存
export async function handleListFodIcons(url, request, env, ctx) {
  const cached = await matchPublicEdgeCache(url, request);
  if (cached) return cached;

  const { page, pageSize, offset } = parsePagination(url);
  const where = ["f.status = 'approved'"];
  const params = [];

  const q = normalizeSearchQuery(url.searchParams.get("q"));
  if (q) {
    const pattern = `%${escapeLike(q)}%`;
    where.push(
      "(f.name LIKE ? ESCAPE '\\' OR f.description LIKE ? ESCAPE '\\' OR COALESCE(a.display_name, f.author) LIKE ? ESCAPE '\\' OR f.tags_json LIKE ? ESCAPE '\\')"
    );
    params.push(pattern, pattern, pattern, pattern);
  }

  const animated = (url.searchParams.get("animated") || "").trim().toLowerCase();
  if (animated === "1" || animated === "true") {
    where.push("f.is_animated = 1");
  } else if (animated === "0" || animated === "false") {
    where.push("f.is_animated = 0");
  } else if (animated && animated !== "all") {
    return errorResponse(400, "animated 参数仅支持 all / 1 / 0");
  }

  const format = (url.searchParams.get("format") || "").trim().toLowerCase();
  if (format && format !== "all") {
    if (!["png", "jpg", "webp", "gif"].includes(format)) {
      return errorResponse(400, "format 参数仅支持 all / png / jpg / webp / gif");
    }
    where.push("f.file_ext = ?");
    params.push(format);
  }

  const sort =
    url.searchParams.get("sort") === "downloads"
      ? "f.downloads DESC, f.created_at DESC"
      : "f.created_at DESC";
  const whereSql = where.join(" AND ");
  const countFromSql = q
    ? "FROM fod_icons f LEFT JOIN authors a ON f.author_id = a.id"
    : "FROM fod_icons f";

  const [countRes, listRes] = await env.DB.batch([
    env.DB
      .prepare(`SELECT COUNT(*) AS total ${countFromSql} WHERE ${whereSql}`)
      .bind(...params),
    env.DB
      .prepare(
        `SELECT ${FOD_SELECT_COLUMNS}
         FROM fod_icons f
         LEFT JOIN authors a ON f.author_id = a.id
         WHERE ${whereSql}
         ORDER BY ${sort}
         LIMIT ? OFFSET ?`
      )
      .bind(...params, pageSize, offset),
  ]);

  const total = Number(countRes.results?.[0]?.total || 0);
  const totalPages = Math.max(1, Math.ceil(total / pageSize));
  const items = (listRes.results || []).map(formatFodIconRow);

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

// GET /api/fod-icons/:id：获取已上架指纹图标元数据（支持 ETag / 304 与 ?download=1）
export async function handleGetFodIconDetail(id, url, request, env, ctx) {
  const isDownload = url.searchParams.get("download") === "1";
  if (!isDownload) {
    const cached = await matchPublicEdgeCache(url, request, { etagAware: true });
    if (cached) return cached;
  }

  const row = await env.DB
    .prepare(
      `SELECT ${FOD_SELECT_COLUMNS}
       FROM fod_icons f
       LEFT JOIN authors a ON f.author_id = a.id
       WHERE f.id = ? AND f.status = 'approved'`
    )
    .bind(id)
    .first();

  if (!row) {
    return errorResponse(404, "指纹图标不存在或未公开");
  }

  const item = formatFodIconRow(row);
  const etagDigest = await sha256Hex(
    JSON.stringify([
      row.sha256,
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
      env.DB.prepare("UPDATE fod_icons SET downloads = downloads + 1 WHERE id = ? AND status = 'approved'")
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

// GET /api/fod-icons/:id/media：读取已上架图标的 R2 二进制媒体流
export async function handleGetFodIconMedia(id, url, request, env, ctx) {
  const isDownload = url.searchParams.get("download") === "1";
  if (!isDownload) {
    const cached = await matchPublicEdgeCache(url, request, { etagAware: true });
    if (cached) return cached;
  }

  if (!env?.FOD_MEDIA) {
    return errorResponse(503, "服务端未绑定 R2 存储桶 FOD_MEDIA");
  }

  const row = await env.DB
    .prepare(
      "SELECT id, r2_key, mime_type, sha256, size_bytes FROM fod_icons WHERE id = ? AND status = 'approved'"
    )
    .bind(id)
    .first();

  if (!row) {
    return errorResponse(404, "指纹图标不存在或未公开");
  }

  const etag = `"${row.sha256}"`;
  const cacheControl = isDownload ? "no-store" : "public, max-age=86400";

  if (isDownload) {
    ctx.waitUntil(
      env.DB.prepare("UPDATE fod_icons SET downloads = downloads + 1 WHERE id = ? AND status = 'approved'")
        .bind(id)
        .run()
        .catch(() => {})
    );
  }

  if (!isDownload && etagMatches(request.headers.get("If-None-Match"), etag)) {
    return new Response(null, {
      status: 304,
      headers: {
        ...publicCorsHeaders(),
        ETag: etag,
        "Cache-Control": cacheControl,
        "X-Cache": "MISS",
      },
    });
  }

  const object = await env.FOD_MEDIA.get(row.r2_key);
  if (!object) {
    return errorResponse(404, "媒体文件已丢失或不存在");
  }

  const headers = new Headers(publicCorsHeaders());
  headers.set("Content-Type", row.mime_type || "application/octet-stream");
  headers.set("ETag", etag);
  headers.set("Cache-Control", cacheControl);
  headers.set("X-Content-Type-Options", "nosniff");
  headers.set("X-Cache", isDownload ? "BYPASS" : "MISS");
  if (Number.isFinite(object.size) && object.size >= 0) {
    headers.set("Content-Length", String(object.size));
  }

  const response = new Response(object.body, { status: 200, headers });
  if (!isDownload) {
    storePublicEdgeCache(url, response, ctx);
  }
  return response;
}

// POST /api/fod-icons：multipart/form-data 上传，全量强制进入 pending 人工审核
export async function handleCreateFodIcon(request, env, ctx) {
  if (!env?.FOD_MEDIA) {
    return errorResponse(503, "服务端未绑定 R2 存储桶 FOD_MEDIA");
  }

  const { secretHash } = await readAuthorSecret(request, { required: true });
  const contentType = request.headers.get("Content-Type") || "";
  if (!contentType.toLowerCase().includes("multipart/form-data")) {
    throw new ValidationError("请使用 multipart/form-data 上传指纹图标与元数据");
  }

  const rawBytes = await readLimitedBytes(
    request,
    MAX_FOD_MULTIPART_BYTES,
    "上传请求体超过 8 MB + 元数据上限"
  );
  if (rawBytes.byteLength === 0) {
    throw new ValidationError("上传内容不能为空");
  }

  let form;
  try {
    form = await new Response(rawBytes, {
      headers: { "Content-Type": contentType },
    }).formData();
  } catch {
    throw new ValidationError("无法解析 multipart/form-data 表单");
  }

  const rawMeta = form.get("metadata");
  if (typeof rawMeta !== "string" || !rawMeta.trim()) {
    throw new ValidationError("缺少 metadata JSON 字段");
  }
  let metaObj;
  try {
    metaObj = JSON.parse(rawMeta);
  } catch {
    throw new ValidationError("metadata 不是合法的 JSON");
  }

  const fileField = form.get("file");
  if (!fileField || typeof fileField === "string" || typeof fileField.arrayBuffer !== "function") {
    throw new ValidationError("缺少 file 图片文件字段");
  }

  const fileBytes = new Uint8Array(await fileField.arrayBuffer());
  const parsedBinary = validateFodIconBinary(fileBytes);

  const existingAuthor = await findAuthorBySecretHash(env.DB, secretHash);
  const meta = validateFodIconMeta(metaObj, {
    allowEmptyAuthor: Boolean(existingAuthor),
  });
  const displayName = meta.author || existingAuthor.display_name;
  const normalizedName = displayName.toLowerCase();

  const sha256 = await sha256HexBytes(fileBytes);
  const dup = await env.DB
    .prepare("SELECT id, status FROM fod_icons WHERE sha256 = ? AND status IN ('pending', 'approved') LIMIT 1")
    .bind(sha256)
    .first();
  if (dup) {
    return errorResponse(409, "指纹图标市场中已存在相同图片内容", {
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
  const rlChecks = [
    { category: "upload", key: ipHash },
    { category: "upload", key: secretHash },
  ];
  if (authorPlan.renamed) {
    rlChecks.push({ category: "rename", key: secretHash });
  }
  const consumedBuckets = await enforceAtomicRateLimits(env.DB, ctx, rlChecks, now);

  const id = crypto.randomUUID();
  const r2Key = `fod_icons/${id}.${parsedBinary.fileExt}`;
  const manageToken = generateManageToken();
  const manageTokenHash = await sha256Hex(manageToken);
  const reviewReasons = ["fod_icon_media"];

  // 所有指纹图标上传（含官方徽章作者）均强制进入 pending 等待管理员人工审核
  const status = "pending";

  try {
    await env.FOD_MEDIA.put(r2Key, fileBytes, {
      httpMetadata: {
        contentType: parsedBinary.mimeType,
        cacheControl: "public, max-age=31536000, immutable",
      },
      customMetadata: {
        itemId: id,
        sha256,
      },
    });
  } catch (err) {
    await refundRateLimitBuckets(env.DB, consumedBuckets).catch(() => {});
    throw err;
  }

  const stmts = [
    ...authorPlan.statements,
    env.DB
      .prepare(
        `INSERT INTO fod_icons (
           id, name, description, author, author_id, tags_json,
           mime_type, file_ext, is_animated, width, height, frame_count, duration_ms,
           rec_scale, rec_alpha, rec_crop_shape, rec_gif_play_mode, rec_gif_speed, rec_gif_max_fps,
           r2_key, review_reasons_json, min_app_version_code, app_version,
           downloads, reports_count, status, sha256, size_bytes, manage_token_hash, created_at, updated_at
         ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 0, ?, ?, ?, ?, ?, ?)`
      )
      .bind(
        id,
        meta.name,
        meta.description,
        displayName,
        authorPlan.author.id,
        JSON.stringify(meta.tags),
        parsedBinary.mimeType,
        parsedBinary.fileExt,
        parsedBinary.isAnimated ? 1 : 0,
        parsedBinary.width,
        parsedBinary.height,
        parsedBinary.frameCount,
        parsedBinary.durationMs,
        meta.recScale,
        meta.recAlpha,
        meta.recCropShape,
        meta.recGifPlayMode,
        meta.recGifSpeed,
        meta.recGifMaxFps,
        r2Key,
        JSON.stringify(reviewReasons),
        meta.minAppVersionCode,
        meta.appVersion,
        status,
        sha256,
        fileBytes.byteLength,
        manageTokenHash,
        now,
        now
      ),
  ];

  try {
    await env.DB.batch(stmts);
  } catch (err) {
    await env.FOD_MEDIA.delete(r2Key).catch(() => {});
    await refundRateLimitBuckets(env.DB, consumedBuckets).catch(() => {});
    if (isUniqueConstraintError(err)) {
      return errorResponse(409, "作者昵称已被占用或存在重复图标");
    }
    throw err;
  }

  const savedItem = formatFodIconRow({
    id,
    name: meta.name,
    description: meta.description,
    author: displayName,
    author_id: authorPlan.author.id,
    author_is_official: authorPlan.author.is_official,
    author_badge_label: authorPlan.author.badge_label,
    tags_json: JSON.stringify(meta.tags),
    mime_type: parsedBinary.mimeType,
    file_ext: parsedBinary.fileExt,
    is_animated: parsedBinary.isAnimated ? 1 : 0,
    width: parsedBinary.width,
    height: parsedBinary.height,
    frame_count: parsedBinary.frameCount,
    duration_ms: parsedBinary.durationMs,
    rec_scale: meta.recScale,
    rec_alpha: meta.recAlpha,
    rec_crop_shape: meta.recCropShape,
    rec_gif_play_mode: meta.recGifPlayMode,
    rec_gif_speed: meta.recGifSpeed,
    rec_gif_max_fps: meta.recGifMaxFps,
    review_reasons_json: JSON.stringify(reviewReasons),
    min_app_version_code: meta.minAppVersionCode,
    app_version: meta.appVersion,
    downloads: 0,
    reports_count: 0,
    status,
    sha256,
    size_bytes: fileBytes.byteLength,
    created_at: now,
    updated_at: now,
  });

  return jsonResponse(
    {
      ok: true,
      id,
      status,
      reviewReasons,
      manageToken,
      item: savedItem,
    },
    201
  );
}
