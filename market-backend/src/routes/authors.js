// 作者身份注册、昵称更新与匿名密钥查询路由
import { formatPublicAuthor } from "../formatters.js";
import {
  ConflictError,
  errorResponse,
  isUniqueConstraintError,
  jsonResponse,
  readAuthorSecret,
  readLimitedJsonBody,
} from "../http.js";
import { enforceAtomicRateLimits, refundRateLimitBuckets } from "../rateLimit.js";
import { validateAuthorDisplayName } from "../validator.js";

// 按设备密钥哈希查询作者记录
export async function findAuthorBySecretHash(db, secretHash) {
  return db
    .prepare(
      "SELECT id, secret_hash, display_name, normalized_name, is_official, badge_label, created_at, updated_at FROM authors WHERE secret_hash = ?"
    )
    .bind(secretHash)
    .first();
}

// 生成作者新建或改名的原子数据库操作计划，并校验全站昵称唯一性
export async function prepareAuthorUpsert(
  db,
  existingAuthor,
  secretHash,
  displayName,
  normalizedName,
  now
) {
  if (existingAuthor) {
    const renamed = existingAuthor.display_name !== displayName;
    if (!renamed) {
      return { author: existingAuthor, renamed: false, statements: [] };
    }
    const conflict = await db
      .prepare("SELECT id FROM authors WHERE normalized_name = ? AND id != ? LIMIT 1")
      .bind(normalizedName, existingAuthor.id)
      .first();
    if (conflict) {
      throw new ConflictError("该作者昵称已被其他设备占用");
    }
    const updatedAuthor = {
      ...existingAuthor,
      display_name: displayName,
      normalized_name: normalizedName,
      updated_at: now,
    };
    const stmt = db
      .prepare("UPDATE authors SET display_name = ?, normalized_name = ?, updated_at = ? WHERE id = ?")
      .bind(displayName, normalizedName, now, existingAuthor.id);
    return { author: updatedAuthor, renamed: true, statements: [stmt] };
  }

  const conflict = await db
    .prepare("SELECT id FROM authors WHERE normalized_name = ? LIMIT 1")
    .bind(normalizedName)
    .first();
  if (conflict) {
    throw new ConflictError("该作者昵称已被其他设备占用");
  }

  const newAuthor = {
    id: crypto.randomUUID(),
    secret_hash: secretHash,
    display_name: displayName,
    normalized_name: normalizedName,
    is_official: 0,
    badge_label: "",
    created_at: now,
    updated_at: now,
  };
  const stmt = db
    .prepare(
      `INSERT INTO authors (id, secret_hash, display_name, normalized_name, is_official, badge_label, created_at, updated_at)
       VALUES (?, ?, ?, ?, 0, '', ?, ?)`
    )
    .bind(newAuthor.id, secretHash, displayName, normalizedName, now, now);
  return { author: newAuthor, renamed: false, statements: [stmt] };
}

// GET /api/author/me：查询当前设备绑定的作者信息
export async function handleGetAuthorMe(request, env) {
  const auth = await readAuthorSecret(request, { required: false });
  if (!auth) {
    return jsonResponse({ ok: true, author: null }, 200, { "Cache-Control": "no-store" });
  }
  const row = await findAuthorBySecretHash(env.DB, auth.secretHash);
  return jsonResponse(
    { ok: true, author: row ? formatPublicAuthor(row) : null },
    200,
    { "Cache-Control": "no-store" }
  );
}

// PUT /api/author/me：注册或修改当前设备作者昵称（改名受小时限流）
export async function handlePutAuthorMe(request, env, ctx) {
  const { secretHash } = await readAuthorSecret(request, { required: true });
  const body = await readLimitedJsonBody(request);
  const { displayName, normalizedName } = validateAuthorDisplayName(body.displayName);
  const existingAuthor = await findAuthorBySecretHash(env.DB, secretHash);
  const now = Date.now();

  const plan = await prepareAuthorUpsert(
    env.DB,
    existingAuthor,
    secretHash,
    displayName,
    normalizedName,
    now
  );
  if (plan.statements.length === 0) {
    return jsonResponse({ ok: true, author: formatPublicAuthor(plan.author) }, 200, {
      "Cache-Control": "no-store",
    });
  }

  const consumedBuckets = plan.renamed
    ? await enforceAtomicRateLimits(env.DB, ctx, [{ category: "rename", key: secretHash }], now)
    : [];

  try {
    await env.DB.batch(plan.statements);
  } catch (err) {
    if (consumedBuckets.length > 0) {
      await refundRateLimitBuckets(env.DB, consumedBuckets).catch(() => {});
    }
    if (isUniqueConstraintError(err)) {
      return errorResponse(409, "该作者昵称已被其他设备占用", {}, { "Cache-Control": "no-store" });
    }
    throw err;
  }

  const saved = await findAuthorBySecretHash(env.DB, secretHash);
  return jsonResponse(
    { ok: true, author: formatPublicAuthor(saved || plan.author) },
    200,
    { "Cache-Control": "no-store" }
  );
}
