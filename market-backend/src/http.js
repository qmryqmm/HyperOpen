// HTTP 请求解析、CORS/安全响应头、摘要哈希与管理员鉴权工具
import { MAX_PAYLOAD_BYTES, ValidationError } from "./validator.js";

export const MAX_SEARCH_QUERY_LEN = 100;

// 限流触发异常（429）与资源冲突异常（409）
export class RateLimitError extends Error {
  constructor(message, retryAfterSeconds) {
    super(message);
    this.name = "RateLimitError";
    this.status = 429;
    this.retryAfterSeconds = Math.max(1, retryAfterSeconds || 60);
  }
}

export class ConflictError extends Error {
  constructor(message, extra = {}) {
    super(message);
    this.name = "ConflictError";
    this.status = 409;
    this.extra = extra;
  }
}

// 公开接口与管理接口 CORS 及安全响应头构造
export function publicCorsHeaders() {
  return {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "GET, POST, PUT, DELETE, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type, X-Manage-Token, X-Author-Secret, If-None-Match",
    "Access-Control-Expose-Headers": "ETag",
  };
}

export function parseAllowedAdminOrigins(env) {
  const raw = typeof env?.ADMIN_ALLOWED_ORIGINS === "string" ? env.ADMIN_ALLOWED_ORIGINS : "";
  const allowed = new Set();
  for (const part of raw.split(",")) {
    const trimmed = part.trim();
    if (trimmed) {
      allowed.add(trimmed);
    }
  }
  return allowed;
}

export function isAdminOriginAllowed(request, env, requestOrigin) {
  const origin = (request.headers.get("Origin") || "").trim();
  if (!origin) return true;
  if (origin === requestOrigin) return true;
  return parseAllowedAdminOrigins(env).has(origin);
}

export function adminCorsHeaders(request, env, requestOrigin) {
  const headers = {
    "X-Content-Type-Options": "nosniff",
    "Referrer-Policy": "no-referrer",
  };
  const origin = (request.headers.get("Origin") || "").trim();
  if (origin) {
    headers.Vary = "Origin";
    if (origin === requestOrigin || parseAllowedAdminOrigins(env).has(origin)) {
      headers["Access-Control-Allow-Origin"] = origin;
      headers["Access-Control-Allow-Methods"] = "GET, POST, PATCH, DELETE, OPTIONS";
      headers["Access-Control-Allow-Headers"] = "Content-Type, Authorization";
    }
  }
  return headers;
}

// 标准 JSON 响应与错误响应封装
export function jsonResponse(data, status = 200, extraHeaders = {}, baseHeaders = publicCorsHeaders()) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      ...baseHeaders,
      ...extraHeaders,
    },
  });
}

export function errorResponse(
  status,
  message,
  extra = {},
  extraHeaders = {},
  baseHeaders = publicCorsHeaders()
) {
  return jsonResponse({ ok: false, error: message, ...extra }, status, extraHeaders, baseHeaders);
}

export function adminJsonResponse(request, env, url, data, status = 200, extraHeaders = {}) {
  return jsonResponse(
    data,
    status,
    {
      "Cache-Control": "no-store",
      ...extraHeaders,
    },
    adminCorsHeaders(request, env, url.origin)
  );
}

export function adminErrorResponse(request, env, url, status, message, extra = {}, extraHeaders = {}) {
  return adminJsonResponse(
    request,
    env,
    url,
    { ok: false, error: message, ...extra },
    status,
    extraHeaders
  );
}

// SHA-256 摘要、常量时间比对与管理令牌生成
export async function sha256Buffer(text) {
  const bytes = new TextEncoder().encode(text);
  return crypto.subtle.digest("SHA-256", bytes);
}

export async function sha256Hex(text) {
  const buf = await sha256Buffer(text);
  const view = new Uint8Array(buf);
  let out = "";
  for (let i = 0; i < view.length; i++) {
    out += view[i].toString(16).padStart(2, "0");
  }
  return out;
}

export async function sha256HexBytes(bytes) {
  const buf = await crypto.subtle.digest("SHA-256", bytes);
  const view = new Uint8Array(buf);
  let out = "";
  for (let i = 0; i < view.length; i++) {
    out += view[i].toString(16).padStart(2, "0");
  }
  return out;
}

export async function constantTimeEqual(a, b) {
  const [ha, hb] = await Promise.all([sha256Buffer(String(a)), sha256Buffer(String(b))]);
  if (typeof crypto?.subtle?.timingSafeEqual === "function") {
    return crypto.subtle.timingSafeEqual(ha, hb);
  }
  const va = new Uint8Array(ha);
  const vb = new Uint8Array(hb);
  if (va.length !== vb.length) return false;
  let diff = 0;
  for (let i = 0; i < va.length; i++) {
    diff |= va[i] ^ vb[i];
  }
  return diff === 0;
}

export function generateManageToken() {
  const bytes = new Uint8Array(32);
  crypto.getRandomValues(bytes);
  let binary = "";
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

// 客户端 IP 加盐脱敏哈希，用于限流与防刷举报
export async function getClientIpHash(request, env) {
  const cfIp = request.headers.get("CF-Connecting-IP");
  const xff = request.headers.get("X-Forwarded-For");
  const rawIp = (cfIp || (xff ? xff.split(",")[0] : "") || "0.0.0.0").trim();
  const salt = typeof env?.IP_HASH_SALT === "string" ? env.IP_HASH_SALT.trim() : "";
  if (salt) {
    return sha256Hex(`hyperopen-market-ip-v2:${salt}:${rawIp}`);
  }
  return sha256Hex(`hyperopen-market-ip-v1:${rawIp}`);
}

// 读取并校验作者身份请求头（X-Author-Secret）
export async function readAuthorSecret(request, { required = true } = {}) {
  const raw = request.headers.get("X-Author-Secret");
  const secret = typeof raw === "string" ? raw.trim() : "";
  if (!secret) {
    if (!required) return null;
    throw new ValidationError("缺少 X-Author-Secret 请求头", 400);
  }
  if (secret.length < 16 || secret.length > 256) {
    throw new ValidationError("X-Author-Secret 长度必须在 16 到 256 个字符之间", 400);
  }
  const secretHash = await sha256Hex(secret);
  return { secret, secretHash };
}

// 校验管理员 Bearer Token（使用常量时间比对）
export async function verifyAdmin(request, env) {
  const expected = env?.ADMIN_TOKEN;
  if (typeof expected !== "string" || expected.length === 0) {
    return { ok: false, status: 500, error: "服务端未配置 ADMIN_TOKEN" };
  }
  const auth = request.headers.get("Authorization") || "";
  if (!auth.toLowerCase().startsWith("bearer ")) {
    return { ok: false, status: 401, error: "缺少管理员认证凭据" };
  }
  const provided = auth.slice(7).trim();
  if (!provided) {
    return { ok: false, status: 401, error: "管理员凭据为空" };
  }
  const matched = await constantTimeEqual(provided, expected);
  if (!matched) {
    return { ok: false, status: 401, error: "管理员凭据无效" };
  }
  return { ok: true };
}

// 带 512 KB 体积上限的流式 JSON 请求体读取
export async function readLimitedJsonBody(request, allowEmpty = false) {
  const contentLenHeader = request.headers.get("Content-Length");
  if (contentLenHeader !== null) {
    const declared = Number(contentLenHeader);
    if (Number.isFinite(declared) && declared > MAX_PAYLOAD_BYTES) {
      throw new ValidationError("请求体超过 512 KB 上限", 413);
    }
  }

  if (!request.body) {
    if (allowEmpty) return {};
    throw new ValidationError("请求体不能为空");
  }

  const reader = request.body.getReader();
  const chunks = [];
  let totalBytes = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      if (value) {
        totalBytes += value.byteLength;
        if (totalBytes > MAX_PAYLOAD_BYTES) {
          await reader.cancel().catch(() => {});
          throw new ValidationError("请求体超过 512 KB 上限", 413);
        }
        chunks.push(value);
      }
    }
  } finally {
    reader.releaseLock();
  }

  if (totalBytes === 0) {
    if (allowEmpty) return {};
    throw new ValidationError("请求体不能为空");
  }

  const merged = new Uint8Array(totalBytes);
  let offset = 0;
  for (const chunk of chunks) {
    merged.set(chunk, offset);
    offset += chunk.byteLength;
  }

  const text = new TextDecoder().decode(merged);
  if (!text.trim()) {
    if (allowEmpty) return {};
    throw new ValidationError("请求体不能为空");
  }

  try {
    return JSON.parse(text);
  } catch {
    throw new ValidationError("请求体不是合法的 JSON 格式");
  }
}

// 按字节上限流式读取原始请求体（供 multipart 图片/动图上传使用）
export async function readLimitedBytes(request, maxBytes, limitLabel = "请求体超过上限") {
  const contentLenHeader = request.headers.get("Content-Length");
  if (contentLenHeader !== null) {
    const declared = Number(contentLenHeader);
    if (Number.isFinite(declared) && declared > maxBytes) {
      throw new ValidationError(limitLabel, 413);
    }
  }
  if (!request.body) {
    return new Uint8Array(0);
  }
  const reader = request.body.getReader();
  const chunks = [];
  let totalBytes = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      if (value) {
        totalBytes += value.byteLength;
        if (totalBytes > maxBytes) {
          await reader.cancel().catch(() => {});
          throw new ValidationError(limitLabel, 413);
        }
        chunks.push(value);
      }
    }
  } finally {
    reader.releaseLock();
  }
  const merged = new Uint8Array(totalBytes);
  let offset = 0;
  for (const chunk of chunks) {
    merged.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return merged;
}

// 查询转义、分页解析、ETag 匹配与唯一约束判断
export function escapeLike(q) {
  return q.replace(/[\\%_]/g, "\\$&");
}

export function normalizeSearchQuery(rawQ) {
  if (typeof rawQ !== "string") return "";
  return rawQ.trim().slice(0, MAX_SEARCH_QUERY_LEN);
}

export function parsePagination(url) {
  const rawPage = Number.parseInt(url.searchParams.get("page") || "1", 10);
  const rawSize = Number.parseInt(url.searchParams.get("pageSize") || "20", 10);
  const page = Number.isFinite(rawPage) && rawPage >= 1 ? rawPage : 1;
  const pageSize = Number.isFinite(rawSize) ? Math.max(1, Math.min(50, rawSize)) : 20;
  return { page, pageSize, offset: (page - 1) * pageSize };
}

export function etagMatches(headerVal, etag) {
  if (!headerVal || !etag) return false;
  const bare = etag.startsWith('"') && etag.endsWith('"') ? etag.slice(1, -1) : etag;
  const parts = headerVal.split(",");
  for (const part of parts) {
    const normalized = part.trim().replace(/^W\//, "");
    if (normalized === "*" || normalized === etag || normalized === bare) {
      return true;
    }
  }
  return false;
}

export function isUniqueConstraintError(err) {
  const msg = err instanceof Error ? err.message : String(err || "");
  return /UNIQUE constraint failed/i.test(msg);
}
