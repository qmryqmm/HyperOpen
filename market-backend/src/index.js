// Worker 入口与全局路由分发：负责 CORS 预检、安全响应头及统一异常处理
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
  handleCreateFodIcon,
  handleGetFodIconDetail,
  handleGetFodIconMedia,
  handleListFodIcons,
} from "./routes/fodIcons.js";
import {
  handleCreateShortcutPack,
  handleGetShortcutDetail,
  handleListShortcuts,
} from "./routes/shortcuts.js";
import { ValidationError } from "./validator.js";

const ADMIN_HTML_CSP =
  "default-src 'self'; img-src 'self' data: blob:; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";

// 健康检查（验证 D1 连通性）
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

    // 预检请求按公开/管理路由分别校验 CORS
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
      // 管理审核台单页入口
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

      // 公开市场 API（健康检查、作者、配置、快捷方式）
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

      if (pathname === "/api/fod-icons") {
        if (method === "GET") return await handleListFodIcons(url, request, env, ctx);
        if (method === "POST") return await handleCreateFodIcon(request, env, ctx);
        return errorResponse(405, "Method Not Allowed");
      }

      const fodMediaMatch = /^\/api\/fod-icons\/([^/]+)\/media$/.exec(pathname);
      if (fodMediaMatch) {
        if (method === "GET") {
          return await handleGetFodIconMedia(decodeURIComponent(fodMediaMatch[1]), url, request, env, ctx);
        }
        return errorResponse(405, "Method Not Allowed");
      }

      const fodReportMatch = /^\/api\/fod-icons\/([^/]+)\/report$/.exec(pathname);
      if (fodReportMatch) {
        if (method === "POST") {
          return await handleReportItem("fod_icon", decodeURIComponent(fodReportMatch[1]), request, env, ctx);
        }
        return errorResponse(405, "Method Not Allowed");
      }

      const fodItemMatch = /^\/api\/fod-icons\/([^/]+)$/.exec(pathname);
      if (fodItemMatch) {
        const id = decodeURIComponent(fodItemMatch[1]);
        if (method === "GET") return await handleGetFodIconDetail(id, url, request, env, ctx);
        if (method === "DELETE") return await handleDeleteItem("fod_icon", id, request, env, ctx);
        return errorResponse(405, "Method Not Allowed");
      }

      // 管理后台 API（/api/admin/*）
      if (isAdminApi) {
        return await handleAdminRequest(pathname, method, url, request, env, ctx);
      }

      return errorResponse(404, "Not Found");
    } catch (err) {
      // 将业务异常映射为对应 HTTP 状态码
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
