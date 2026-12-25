// 配置与快捷方式共享的删除鉴权与举报自动隐藏路由
import { evictItemDetailEdgeCache } from "../cache.js";
import {
  constantTimeEqual,
  errorResponse,
  getClientIpHash,
  jsonResponse,
  readLimitedJsonBody,
  sha256Hex,
} from "../http.js";
import { enforceAtomicRateLimits } from "../rateLimit.js";
import { ValidationError } from "../validator.js";

export const REPORT_AUTO_HIDE_THRESHOLD = 5;

function resolveItemTable(kind) {
  if (kind === "config") return "configs";
  if (kind === "fod_icon") return "fod_icons";
  return "shortcut_packs";
}

// 批量删除条目正文、举报记录并解除快捷包关联引用 / 清理 R2 对象
export async function executeDeleteItemBatch(db, kind, id, env = null) {
  if (kind === "shortcut") {
    const now = Date.now();
    await db.batch([
      db
        .prepare("UPDATE configs SET linked_shortcut_pack_id = NULL, updated_at = ? WHERE linked_shortcut_pack_id = ?")
        .bind(now, id),
      db.prepare("DELETE FROM reports WHERE kind = 'shortcut' AND item_id = ?").bind(id),
      db.prepare("DELETE FROM shortcut_pack_bodies WHERE id = ?").bind(id),
      db.prepare("DELETE FROM shortcut_packs WHERE id = ?").bind(id),
    ]);
  } else if (kind === "fod_icon") {
    const row = await db.prepare("SELECT r2_key FROM fod_icons WHERE id = ?").bind(id).first();
    const r2Key = row?.r2_key || "";
    await db.batch([
      db.prepare("DELETE FROM reports WHERE kind = 'fod_icon' AND item_id = ?").bind(id),
      db.prepare("DELETE FROM fod_icons WHERE id = ?").bind(id),
    ]);
    if (r2Key && env?.FOD_MEDIA) {
      await env.FOD_MEDIA.delete(r2Key).catch(() => {});
    }
  } else {
    await db.batch([
      db.prepare("DELETE FROM reports WHERE kind = 'config' AND item_id = ?").bind(id),
      db.prepare("DELETE FROM config_bodies WHERE id = ?").bind(id),
      db.prepare("DELETE FROM configs WHERE id = ?").bind(id),
    ]);
  }
}

// DELETE 条目：支持作者密钥或条目管理令牌双通道鉴权
export async function handleDeleteItem(kind, id, request, env, ctx) {
  const table = resolveItemTable(kind);
  const authorSecret = (request.headers.get("X-Author-Secret") || "").trim();
  const manageToken = (request.headers.get("X-Manage-Token") || "").trim();

  if (!authorSecret && !manageToken) {
    return errorResponse(401, "缺少 X-Author-Secret 或 X-Manage-Token 请求头");
  }

  const row = await env.DB
    .prepare(`SELECT id, author_id, manage_token_hash FROM ${table} WHERE id = ?`)
    .bind(id)
    .first();
  if (!row) {
    return errorResponse(404, "条目不存在");
  }

  let authorized = false;
  if (authorSecret && authorSecret.length >= 16 && authorSecret.length <= 256 && row.author_id) {
    const secretHash = await sha256Hex(authorSecret);
    const authorRow = await env.DB
      .prepare("SELECT id FROM authors WHERE secret_hash = ?")
      .bind(secretHash)
      .first();
    if (authorRow && authorRow.id === row.author_id) {
      authorized = true;
    }
  }

  if (!authorized && manageToken) {
    const providedHash = await sha256Hex(manageToken);
    if (await constantTimeEqual(providedHash, row.manage_token_hash)) {
      authorized = true;
    }
  }

  if (!authorized) {
    return errorResponse(403, "X-Author-Secret 或 X-Manage-Token 无效");
  }

  await executeDeleteItemBatch(env.DB, kind, id, env);
  evictItemDetailEdgeCache(request.url, kind, id, ctx);
  return jsonResponse({ ok: true, id, deleted: true });
}

// POST 举报条目：按 IP 去重防刷，达到阈值自动隐藏并失效详情缓存
export async function handleReportItem(kind, id, request, env, ctx) {
  const table = resolveItemTable(kind);
  const target = await env.DB
    .prepare(`SELECT id, status, reports_count FROM ${table} WHERE id = ? AND status = 'approved'`)
    .bind(id)
    .first();
  if (!target) {
    return errorResponse(404, "条目不存在或未公开");
  }

  const now = Date.now();
  const ipHash = await getClientIpHash(request, env);
  await enforceAtomicRateLimits(env.DB, ctx, [{ category: "report", key: ipHash }], now);

  const body = await readLimitedJsonBody(request, true);
  let reason = "";
  if (body && body.reason !== undefined && body.reason !== null) {
    if (typeof body.reason !== "string") {
      throw new ValidationError("reason 必须是字符串");
    }
    reason = body.reason.trim().slice(0, 300);
  }

  const insertRes = await env.DB
    .prepare(
      `INSERT OR IGNORE INTO reports (kind, item_id, ip_hash, reason, created_at)
       VALUES (?, ?, ?, ?, ?)`
    )
    .bind(kind, id, ipHash, reason, now)
    .run();

  if (!insertRes.meta || Number(insertRes.meta.changes || 0) === 0) {
    return errorResponse(409, "你已经举报过该条目");
  }

  const countRow = await env.DB
    .prepare("SELECT COUNT(*) AS cnt FROM reports WHERE kind = ? AND item_id = ?")
    .bind(kind, id)
    .first();
  const reportsCount = Number(countRow?.cnt || 1);
  const nextStatus = reportsCount >= REPORT_AUTO_HIDE_THRESHOLD ? "hidden" : "approved";

  await env.DB
    .prepare(`UPDATE ${table} SET reports_count = ?, status = ?, updated_at = ? WHERE id = ?`)
    .bind(reportsCount, nextStatus, now, id)
    .run();

  if (nextStatus === "hidden") {
    evictItemDetailEdgeCache(request.url, kind, id, ctx);
  }

  return jsonResponse({
    ok: true,
    id,
    reportsCount,
    hidden: nextStatus === "hidden",
  });
}
