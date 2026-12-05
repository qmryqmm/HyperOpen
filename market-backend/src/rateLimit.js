// 基于 D1 的原子化多桶限流与过期桶异步清理
import { RateLimitError } from "./http.js";

export const UPLOAD_HOURLY_LIMIT = 5;
export const UPLOAD_DAILY_LIMIT = 15;
export const REPORT_HOURLY_LIMIT = 10;
export const AUTHOR_RENAME_HOURLY_LIMIT = 3;

const ATOMIC_RATE_LIMIT_SQL = `
  INSERT INTO rate_limits (bucket_key, count, reset_at)
  VALUES (?, 1, ?)
  ON CONFLICT(bucket_key) DO UPDATE SET
    count = CASE
      WHEN rate_limits.reset_at <= ? THEN 1
      WHEN rate_limits.count < ? THEN rate_limits.count + 1
      ELSE ?
    END,
    reset_at = CASE
      WHEN rate_limits.reset_at <= ? THEN excluded.reset_at
      ELSE rate_limits.reset_at
    END
  RETURNING count, reset_at
`;

const REFUND_RATE_LIMIT_SQL = `
  UPDATE rate_limits
  SET count = MAX(0, count - 1)
  WHERE bucket_key = ? AND reset_at = ? AND count > 0
`;

// 依据检查项生成对应的小时/日限流桶描述
export function buildRateLimitSpecs(checks, now = Date.now()) {
  if (!checks || checks.length === 0) return [];
  const hourBucket = Math.floor(now / 3600000);
  const hrReset = (hourBucket + 1) * 3600000;
  const dayBucket = Math.floor(now / 86400000);
  const dayReset = (dayBucket + 1) * 86400000;

  const specs = [];
  for (const { category, key } of checks) {
    if (category === "upload") {
      specs.push({
        bucketKey: `upload:hr:${key}:${hourBucket}`,
        limit: UPLOAD_HOURLY_LIMIT,
        resetAt: hrReset,
        message: `上传过于频繁，每小时最多 ${UPLOAD_HOURLY_LIMIT} 次`,
      });
      specs.push({
        bucketKey: `upload:day:${key}:${dayBucket}`,
        limit: UPLOAD_DAILY_LIMIT,
        resetAt: dayReset,
        message: `今日上传次数已达上限（每日最多 ${UPLOAD_DAILY_LIMIT} 次）`,
      });
    } else if (category === "report") {
      specs.push({
        bucketKey: `report:hr:${key}:${hourBucket}`,
        limit: REPORT_HOURLY_LIMIT,
        resetAt: hrReset,
        message: `举报过于频繁，每小时最多 ${REPORT_HOURLY_LIMIT} 次`,
      });
    } else if (category === "rename") {
      specs.push({
        bucketKey: `rename:hr:${key}:${hourBucket}`,
        limit: AUTHOR_RENAME_HOURLY_LIMIT,
        resetAt: hrReset,
        message: `修改作者昵称过于频繁，每小时最多 ${AUTHOR_RENAME_HOURLY_LIMIT} 次`,
      });
    }
  }
  return specs;
}

// 回退已扣减但后续事务失败的限流桶计数
export async function refundRateLimitBuckets(db, buckets) {
  if (!db || !buckets || buckets.length === 0) return;
  const stmts = buckets.map((b) =>
    db.prepare(REFUND_RATE_LIMIT_SQL).bind(b.bucketKey, b.resetAt)
  );
  await db.batch(stmts);
}

// 异步清理已过期的限流记录，避免表膨胀
export function scheduleRateLimitCleanup(db, ctx, now = Date.now()) {
  if (!ctx || typeof ctx.waitUntil !== "function") return;
  ctx.waitUntil(
    db
      .prepare("DELETE FROM rate_limits WHERE reset_at <= ?")
      .bind(now)
      .run()
      .catch(() => {})
  );
}

/**
 * 原子化限流校验与计数：
 * 在单次 `db.batch` 事务中以 `ON CONFLICT DO UPDATE ... RETURNING count, reset_at` 完成读写，
 * 彻底消除旧版「先 SELECT 再 UPSERT」的并发竞争窗口；
 * 若任意桶超出阈值，则回退同一批次中未超阈值的兄弟桶计数并抛出 [RateLimitError]。
 */
export async function enforceAtomicRateLimits(db, ctx, checks, now = Date.now()) {
  const specs = buildRateLimitSpecs(checks, now);
  if (specs.length === 0) return [];

  const stmts = specs.map((spec) =>
    db
      .prepare(ATOMIC_RATE_LIMIT_SQL)
      .bind(spec.bucketKey, spec.resetAt, now, spec.limit + 1, spec.limit + 1, now)
  );
  const results = await db.batch(stmts);

  const exceeded = [];
  const consumed = [];
  for (let i = 0; i < specs.length; i++) {
    const spec = specs[i];
    const row = results?.[i]?.results?.[0];
    const count = Number(row?.count || 0);
    const resetAt = Number(row?.reset_at || spec.resetAt);
    if (count > spec.limit) {
      exceeded.push({ ...spec, resetAt });
    } else {
      consumed.push({ bucketKey: spec.bucketKey, resetAt });
    }
  }

  if (exceeded.length > 0) {
    if (consumed.length > 0) {
      await refundRateLimitBuckets(db, consumed).catch(() => {});
    }
    const firstExceeded = exceeded[0];
    throw new RateLimitError(
      firstExceeded.message,
      Math.ceil((firstExceeded.resetAt - now) / 1000)
    );
  }

  scheduleRateLimitCleanup(db, ctx, now);
  return consumed;
}
