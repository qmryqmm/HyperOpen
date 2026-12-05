import { renderAdminHtml } from "./admin.js";
import {
  ConflictError,
  RateLimitError,
  adminCorsHeaders,
  adminErrorResponse,
  errorResponse,
  isAdminOriginAllowed,
  jsonResponse,
  publicCorsHeaders,
} from "./http.js";
import { handleAdminRequest } from "./routes/admin.js";
import { handleGetAuthorMe, handlePutAuthorMe } from "./routes/authors.js";
import { handleDeleteItem, handleReportItem } from "./routes/common.js";
import {
  handleCreateConfig,
  handleGetConfigDetail,
  handleListConfigs,
} from "./routes/configs.js";
import {
  handleCreateShortcutPack,
  handleGetShortcutDetail,
  handleListShortcuts,
} from "./routes/shortcuts.js";
import { ValidationError } from "./validator.js";

const ADMIN_HTML_CSP =
  "default-src 'self'; img-src 'self' data:; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";

async function handleHealth(env) {
  await env.DB.prepare("SELECT 1 AS ok").first();
  return jsonResponse({ ok: true, service: "hyperopen-market", timestamp: Date.now() });
}

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    const pathname = url.pathname;
    const method = request.method.toUpperCase();
    const isAdminApi = pathname.startsWith("/api/admin/");

    if (method === "OPTIONS") {
      if (isAdminApi) {
        if (!isAdminOriginAllowed(request, env, url.origin)) {
          return adminErrorResponse(request, env, url, 403, "不允许跨站访问管理接口");
        }
        return new Response(null, {
          status: 204,
          headers: adminCorsHeaders(request, env, url.origin),
        });
      }
      return new Response(null, { status: 204, headers: publicCorsHeaders() });
    }

    const errResp = isAdminApi
      ? (status, message, extra = {}, extraHeaders = {}) =>
          adminErrorResponse(request, env, url, status, message, extra, extraHeaders)
      : (status, message, extra = {}, extraHeaders = {}) =>
          errorResponse(status, message, extra, extraHeaders);

    try {
      if (method === "GET" && (pathname === "/admin" || pathname === "/admin/")) {
        return new Response(renderAdminHtml(), {
          status: 200,
          headers: {
            "Content-Type": "text/html; charset=utf-8",
            "Cache-Control": "no-store",
            "X-Content-Type-Options": "nosniff",
            "X-Frame-Options": "DENY",
            "Referrer-Policy": "no-referrer",
            "Content-Security-Policy": ADMIN_HTML_CSP,
          },
        });
      }

      if (method === "GET" && pathname === "/api/health") {
        return await handleHealth(env);
      }

      if (pathname === "/api/author/me") {
        if (method === "GET") return await handleGetAuthorMe(request, env);
        if (method === "PUT") return await handlePutAuthorMe(request, env, ctx);
        return errorResponse(405, "Method Not Allowed");
      }

      if (pathname === "/api/configs") {
        if (method === "GET") return await handleListConfigs(url, request, env, ctx);
        if (method === "POST") return await handleCreateConfig(request, env, ctx);
        return errorResponse(405, "Method Not Allowed");
      }

      const configReportMatch = /^\/api\/configs\/([^/]+)\/report$/.exec(pathname);
      if (configReportMatch) {
        if (method === "POST") {
          return await handleReportItem("config", decodeURIComponent(configReportMatch[1]), request, env, ctx);
        }
        return errorResponse(405, "Method Not Allowed");
      }

      const configItemMatch = /^\/api\/configs\/([^/]+)$/.exec(pathname);
      if (configItemMatch) {
        const id = decodeURIComponent(configItemMatch[1]);
        if (method === "GET") return await handleGetConfigDetail(id, url, request, env, ctx);
        if (method === "DELETE") return await handleDeleteItem("config", id, request, env, ctx);
        return errorResponse(405, "Method Not Allowed");
      }

      if (pathname === "/api/shortcuts") {
        if (method === "GET") return await handleListShortcuts(url, request, env, ctx);
        if (method === "POST") return await handleCreateShortcutPack(request, env, ctx);
        return errorResponse(405, "Method Not Allowed");
      }

      const shortcutReportMatch = /^\/api\/shortcuts\/([^/]+)\/report$/.exec(pathname);
      if (shortcutReportMatch) {
        if (method === "POST") {
          return await handleReportItem("shortcut", decodeURIComponent(shortcutReportMatch[1]), request, env, ctx);
        }
        return errorResponse(405, "Method Not Allowed");
      }

      const shortcutItemMatch = /^\/api\/shortcuts\/([^/]+)$/.exec(pathname);
      if (shortcutItemMatch) {
        const id = decodeURIComponent(shortcutItemMatch[1]);
        if (method === "GET") return await handleGetShortcutDetail(id, url, request, env, ctx);
        if (method === "DELETE") return await handleDeleteItem("shortcut", id, request, env, ctx);
        return errorResponse(405, "Method Not Allowed");
      }

      if (isAdminApi) {
        return await handleAdminRequest(pathname, method, url, request, env, ctx);
      }

      return errorResponse(404, "Not Found");
    } catch (err) {
      if (err instanceof ValidationError) {
        return errResp(err.status, err.message);
      }
      if (err instanceof ConflictError) {
        return errResp(err.status, err.message, err.extra || {});
      }
      if (err instanceof RateLimitError) {
        return errResp(
          429,
          err.message,
          { retryAfterSeconds: err.retryAfterSeconds },
          { "Retry-After": String(err.retryAfterSeconds) }
        );
      }
      console.error(
        JSON.stringify({
          message: "unhandled request error",
          method,
          path: pathname,
          error: err instanceof Error ? err.message : String(err),
        })
      );
      return errResp(500, "服务器内部错误");
    }
  },
};
