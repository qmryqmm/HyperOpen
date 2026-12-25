// 管理后台审核台单页 HTML 渲染模块
export function renderAdminHtml() {
  return `<!DOCTYPE html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>HyperOpen Market 审核台</title>
  <style>
    :root {
      color-scheme: light dark;
      --bg: #f5f7fb;
      --card: #ffffff;
      --card-2: #f0f3f9;
      --text: #16181d;
      --muted: #5c6578;
      --border: #dfe4ee;
      --primary: #1a73e8;
      --primary-fg: #ffffff;
      --danger: #d93025;
      --warn: #e37400;
      --ok: #188038;
      --warn-bg: rgba(227, 116, 0, 0.12);
      --danger-bg: rgba(217, 48, 37, 0.12);
      --ok-bg: rgba(24, 128, 56, 0.12);
      --info-bg: rgba(26, 115, 232, 0.12);
    }
    @media (prefers-color-scheme: dark) {
      :root {
        --bg: #0e1116;
        --card: #161b22;
        --card-2: #1f2630;
        --text: #e6edf3;
        --muted: #939ead;
        --border: #2b3441;
        --primary: #4c9aff;
        --primary-fg: #0b1220;
        --danger: #f87171;
        --warn: #fbbf24;
        --ok: #34d399;
        --warn-bg: rgba(251, 191, 36, 0.14);
        --danger-bg: rgba(248, 113, 113, 0.14);
        --ok-bg: rgba(52, 211, 153, 0.14);
        --info-bg: rgba(76, 154, 255, 0.14);
      }
    }
    * { box-sizing: border-box; }
    body {
      margin: 0;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "PingFang SC", "Microsoft YaHei", sans-serif;
      background: var(--bg);
      color: var(--text);
      line-height: 1.5;
    }
    .container { max-width: 1120px; margin: 0 auto; padding: 20px 16px 48px; }
    .topbar {
      display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between;
      gap: 12px; margin-bottom: 18px;
    }
    .brand { font-size: 20px; font-weight: 700; display: flex; align-items: center; gap: 10px; }
    .badge {
      display: inline-flex; align-items: center; padding: 2px 8px; border-radius: 999px;
      font-size: 12px; font-weight: 600; background: var(--info-bg); color: var(--primary);
    }
    .badge.ok { background: var(--ok-bg); color: var(--ok); }
    .badge.warn { background: var(--warn-bg); color: var(--warn); }
    .badge.danger { background: var(--danger-bg); color: var(--danger); }
    .badge.single { background: rgba(124, 58, 237, 0.14); color: #6d28d9; }
    @media (prefers-color-scheme: dark) {
      .badge.single { background: rgba(167, 139, 250, 0.16); color: #c4b5fd; }
    }
    .badge.official { background: var(--info-bg); color: var(--primary); border: 1px solid var(--primary); }
    .card {
      background: var(--card); border: 1px solid var(--border); border-radius: 14px;
      padding: 16px;
    }
    .login-box { max-width: 420px; margin: 80px auto; }
    input[type="text"], input[type="password"], input[type="search"], select {
      width: 100%; padding: 10px 12px; border-radius: 10px; border: 1px solid var(--border);
      background: var(--card-2); color: var(--text); font-size: 14px; outline: none;
    }
    select { width: auto; min-width: 120px; }
    input:focus, select:focus { border-color: var(--primary); }
    button {
      border: 1px solid var(--border); background: var(--card-2); color: var(--text);
      padding: 8px 14px; border-radius: 10px; font-size: 13px; font-weight: 600;
      cursor: pointer; transition: opacity .15s ease;
    }
    button:hover { opacity: 0.88; }
    button:disabled { opacity: 0.45; cursor: not-allowed; }
    button.primary { background: var(--primary); color: var(--primary-fg); border-color: transparent; }
    button.ok { background: var(--ok); color: #fff; border-color: transparent; }
    button.warn { background: var(--warn); color: #111; border-color: transparent; }
    button.danger { background: var(--danger); color: #fff; border-color: transparent; }
    .tabs { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 14px; }
    .tab {
      padding: 7px 14px; border-radius: 999px; border: 1px solid var(--border);
      background: var(--card); color: var(--muted); font-size: 13px; font-weight: 600; cursor: pointer;
    }
    .tab.active { background: var(--primary); color: var(--primary-fg); border-color: transparent; }
    .toolbar { display: flex; flex-wrap: wrap; gap: 10px; margin-bottom: 16px; align-items: center; }
    .toolbar input { flex: 1; min-width: 200px; }
    .grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(320px, 1fr)); gap: 12px; }
    .item-card {
      background: var(--card); border: 1px solid var(--border); border-radius: 14px;
      padding: 14px; display: flex; flex-direction: column; gap: 8px; cursor: pointer;
    }
    .item-card.static-card { cursor: default; }
    .item-card:hover { border-color: var(--primary); }
    .row-between { display: flex; justify-content: space-between; align-items: flex-start; gap: 8px; }
    .title { font-weight: 700; font-size: 15px; word-break: break-word; }
    .muted { color: var(--muted); font-size: 12px; }
    .desc { font-size: 13px; color: var(--muted); display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
    .tags { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; }
    .pagination { display: flex; justify-content: center; align-items: center; gap: 12px; margin-top: 20px; }
    .modal-backdrop {
      position: fixed; inset: 0; background: rgba(0, 0, 0, 0.56);
      display: none; align-items: center; justify-content: center; padding: 16px; z-index: 50;
    }
    .modal-backdrop.open { display: flex; }
    .modal {
      width: min(860px, 100%); max-height: 90vh; overflow-y: auto;
      background: var(--card); border: 1px solid var(--border); border-radius: 16px; padding: 20px;
      display: flex; flex-direction: column; gap: 16px;
    }
    .modal.narrow { width: min(480px, 100%); }
    .section-title { font-size: 14px; font-weight: 700; margin: 0 0 8px; }
    .img-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(120px, 1fr)); gap: 10px; }
    .img-card {
      background: var(--card-2); border: 1px solid var(--border); border-radius: 12px;
      padding: 10px; text-align: center; display: flex; flex-direction: column; gap: 6px; align-items: center;
    }
    .img-card img {
      width: 64px; height: 64px; object-fit: contain; border-radius: 12px;
      background: repeating-conic-gradient(#8882 0% 25%, transparent 0% 50%) 50% / 12px 12px;
    }
    .risk-item {
      background: var(--danger-bg); border: 1px solid var(--danger); border-radius: 12px;
      padding: 12px; margin-bottom: 8px;
    }
    .field-group { display: flex; flex-direction: column; gap: 6px; }
    .field-label { font-size: 13px; font-weight: 600; }
    .checkbox-row { display: flex; align-items: center; gap: 8px; font-size: 14px; cursor: pointer; }
    pre {
      margin: 6px 0 0; padding: 10px; border-radius: 8px; background: var(--card-2);
      border: 1px solid var(--border); overflow-x: auto; font-size: 12px; white-space: pre-wrap; word-break: break-all;
    }
    .actions { display: flex; flex-wrap: wrap; gap: 8px; justify-content: flex-end; }
    .card-actions { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 4px; }
    .card-actions button { padding: 6px 10px; font-size: 12px; }
    .fod-preview-box {
      display: flex; flex-direction: column; align-items: center; justify-content: center;
      gap: 10px; padding: 18px; border-radius: 12px; border: 1px solid var(--border);
      background: #000000;
    }
    .fod-preview-box.dark { background: linear-gradient(180deg, #1b2435, #0e131d); }
    .fod-preview-box.light { background: linear-gradient(180deg, #e9eef5, #d0dceb); }
    .fod-preview-box img { max-width: 140px; max-height: 140px; object-fit: contain; }
    .fod-params-grid {
      display: grid; grid-template-columns: repeat(auto-fill, minmax(140px, 1fr)); gap: 8px;
    }
    .fod-param-cell {
      background: var(--card-2); border: 1px solid var(--border); border-radius: 10px;
      padding: 8px 10px; font-size: 12px;
    }
    .error-msg { color: var(--danger); font-size: 13px; margin-top: 8px; }
    .empty { text-align: center; padding: 48px 16px; color: var(--muted); }
  </style>
</head>
<body>
  <div class="container">
    <div id="loginView" class="card login-box" style="display:none">
      <h2 style="margin:0 0 6px">HyperOpen Market 审核台</h2>
      <p class="muted" style="margin:0 0 14px">请输入管理员 ADMIN_TOKEN 进行身份验证（仅保存在当前标签页 sessionStorage）。</p>
      <form id="loginForm">
        <input id="tokenInput" type="password" placeholder="ADMIN_TOKEN" autocomplete="off" required />
        <div id="loginError" class="error-msg"></div>
        <div style="margin-top:12px; display:flex; justify-content:flex-end;">
          <button type="submit" class="primary">登录审核台</button>
        </div>
      </form>
    </div>

    <div id="appView" style="display:none">
      <div class="topbar">
        <div class="brand">
          <span>HyperOpen Market 审核台</span>
          <span class="badge" id="totalBadge">0 条</span>
        </div>
        <button id="logoutBtn">退出登录</button>
      </div>

      <div class="tabs" id="tabBar">
        <button class="tab active" data-view="items" data-kind="shortcut" data-status="pending">待审快捷方式</button>
        <button class="tab" data-view="items" data-kind="fod_icon" data-status="pending">待审指纹图标</button>
        <button class="tab" data-view="items" data-kind="config" data-status="pending">待审配置</button>
        <button class="tab" data-view="items" data-kind="all" data-status="approved">已上架</button>
        <button class="tab" data-view="items" data-kind="all" data-status="hidden">已隐藏</button>
        <button class="tab" data-view="items" data-kind="all" data-status="reported">被举报</button>
        <button class="tab" data-view="items" data-kind="all" data-status="all">全部条目</button>
        <button class="tab" data-view="authors">作者管理</button>
      </div>

      <div class="toolbar">
        <input id="searchInput" type="search" placeholder="搜索名称、作者、标签或简介..." />
        <select id="entryTypeFilter">
          <option value="all">全部快捷形态</option>
          <option value="single">仅单个快捷方式</option>
          <option value="pack">仅快捷包</option>
        </select>
        <select id="officialFilter" style="display:none">
          <option value="all">全部作者</option>
          <option value="1">仅官方作者</option>
          <option value="0">非官方作者</option>
        </select>
        <button id="searchBtn" class="primary">搜索</button>
        <button id="refreshBtn">刷新</button>
      </div>

      <div id="listError" class="error-msg"></div>
      <div id="itemGrid" class="grid"></div>
      <div id="emptyState" class="empty" style="display:none">当前筛选条件下暂无条目</div>

      <div class="pagination">
        <button id="prevBtn">上一页</button>
        <span id="pageInfo" class="muted">第 1 / 1 页</span>
        <button id="nextBtn">下一页</button>
      </div>
    </div>
  </div>

  <div id="detailBackdrop" class="modal-backdrop">
    <div class="modal">
      <div class="row-between">
        <div>
          <div id="detailTitle" class="title" style="font-size:18px"></div>
          <div id="detailMeta" class="muted"></div>
        </div>
        <button id="closeModalBtn">关闭</button>
      </div>
      <div id="detailBadges" class="tags"></div>
      <div id="detailDesc" style="font-size:14px"></div>
      <div id="detailLinkedSection" style="display:none">
        <h4 class="section-title">关联快捷方式包</h4>
        <div id="detailLinkedCard" class="card"></div>
      </div>
      <div id="detailFodSection" style="display:none">
        <div class="row-between" style="align-items:center; margin-bottom:8px;">
          <h4 class="section-title" style="margin:0;">指纹图标实时预览（含动图）</h4>
          <div class="tags">
            <button type="button" id="fodBgOled">纯黑 OLED</button>
            <button type="button" id="fodBgDark">深色底</button>
            <button type="button" id="fodBgLight">浅色底</button>
          </div>
        </div>
        <div id="fodPreviewBox" class="fod-preview-box">
          <img id="fodPreviewImg" alt="指纹图标预览" />
          <div id="fodPreviewStatus" class="muted"></div>
        </div>
        <div id="fodParamsGrid" class="fod-params-grid" style="margin-top:10px;"></div>
      </div>
      <div id="detailImagesSection" style="display:none">
        <h4 class="section-title">自定义 base64 图标预览</h4>
        <div id="detailImagesGrid" class="img-grid"></div>
      </div>
      <div id="detailRiskSection" style="display:none">
        <h4 class="section-title">高危动作与载荷明文审查</h4>
        <div id="detailRiskList"></div>
      </div>
      <div id="detailReportsSection" style="display:none">
        <h4 class="section-title">用户举报记录</h4>
        <div id="detailReportsList"></div>
      </div>
      <details>
        <summary style="cursor:pointer; font-size:13px; font-weight:600">查看完整规范化 JSON 正文</summary>
        <pre id="detailRawBody"></pre>
      </details>
      <div id="detailError" class="error-msg"></div>
      <div class="actions">
        <button id="btnApprove" class="ok">通过上架</button>
        <button id="btnPending" class="warn">退回待审</button>
        <button id="btnHide">隐藏下架</button>
        <button id="btnDelete" class="danger">永久删除</button>
      </div>
    </div>
  </div>

  <div id="authorBackdrop" class="modal-backdrop">
    <div class="modal narrow">
      <div class="row-between">
        <div>
          <div class="title" style="font-size:18px">编辑作者信息</div>
          <div id="authorModalMeta" class="muted"></div>
        </div>
        <button id="closeAuthorModalBtn">关闭</button>
      </div>
      <form id="authorEditForm" style="display:flex; flex-direction:column; gap:14px;">
        <div class="field-group">
          <label class="field-label" for="authorNameInput">作者昵称（1..40 字，全站不区分大小写唯一）</label>
          <input id="authorNameInput" type="text" maxlength="40" required />
        </div>
        <label class="checkbox-row">
          <input id="authorOfficialInput" type="checkbox" />
          <span>点亮官方徽章（isOfficial）</span>
        </label>
        <div class="field-group">
          <label class="field-label" for="authorBadgeInput">徽章文案（如：官方、认证创作者，最多 20 字）</label>
          <input id="authorBadgeInput" type="text" maxlength="20" placeholder="例如：官方" />
        </div>
        <div id="authorModalError" class="error-msg"></div>
        <div class="actions">
          <button type="button" id="cancelAuthorBtn">取消</button>
          <button type="submit" class="primary">保存更改</button>
        </div>
      </form>
    </div>
  </div>

  <script>
    // 全局状态与 DOM/格式化辅助
    const STORAGE_KEY = "hyperopen_admin_token";
    const state = {
      token: sessionStorage.getItem(STORAGE_KEY) || "",
      view: "items",
      kind: "shortcut",
      status: "pending",
      entryType: "all",
      official: "all",
      q: "",
      page: 1,
      pageSize: 20,
      totalPages: 1,
      currentDetail: null,
      editingAuthor: null,
      fodBlobUrl: null,
    };

    const $ = (id) => document.getElementById(id);

    function el(tag, className, text) {
      const node = document.createElement(tag);
      if (className) node.className = className;
      if (text !== undefined && text !== null) node.textContent = String(text);
      return node;
    }

    function formatTime(ms) {
      if (!ms) return "-";
      return new Date(ms).toLocaleString("zh-CN", { hour12: false });
    }

    function statusText(status) {
      if (status === "approved") return "已上架";
      if (status === "hidden") return "已隐藏";
      return "待审核";
    }

    function statusBadge(status) {
      if (status === "approved") return el("span", "badge ok", "已上架");
      if (status === "hidden") return el("span", "badge danger", "已隐藏");
      return el("span", "badge warn", "待审核");
    }

    function officialBadge(isOfficial, badgeLabel) {
      if (!isOfficial) return null;
      const label = (badgeLabel || "").trim() || "官方";
      return el("span", "badge official", "✓ " + label);
    }

    function shortcutTypeLabel(item) {
      return item && item.entryType === "single" ? "单个快捷方式" : "快捷包";
    }

    function revokeFodBlobUrl() {
      if (state.fodBlobUrl) {
        URL.revokeObjectURL(state.fodBlobUrl);
        state.fodBlobUrl = null;
      }
    }

    // 鉴权请求与视图切换
    async function apiFetch(path, options = {}) {
      const headers = new Headers(options.headers || {});
      headers.set("Authorization", "Bearer " + state.token);
      if (options.body && !headers.has("Content-Type")) {
        headers.set("Content-Type", "application/json");
      }
      const res = await fetch(path, { ...options, headers });
      const data = await res.json().catch(() => ({}));
      if (res.status === 401) {
        logout("管理员凭据无效或已过期，请重新登录");
        throw new Error("Unauthorized");
      }
      if (!res.ok || data.ok === false) {
        throw new Error(data.error || ("HTTP " + res.status));
      }
      return data;
    }

    function showLogin(msg = "") {
      $("loginView").style.display = "block";
      $("appView").style.display = "none";
      $("loginError").textContent = msg;
    }

    function showApp() {
      $("loginView").style.display = "none";
      $("appView").style.display = "block";
    }

    function logout(msg = "") {
      state.token = "";
      sessionStorage.removeItem(STORAGE_KEY);
      closeModal();
      closeAuthorModal();
      showLogin(msg);
    }

    function updateToolbarForView() {
      if (state.view === "authors") {
        $("searchInput").placeholder = "搜索作者昵称、徽章文案或 ID...";
        $("officialFilter").style.display = "inline-block";
        $("entryTypeFilter").style.display = "none";
      } else {
        $("searchInput").placeholder = "搜索名称、作者、标签或简介...";
        $("officialFilter").style.display = "none";
        $("entryTypeFilter").style.display = (state.kind === "config" || state.kind === "fod_icon") ? "none" : "inline-block";
      }
    }

    async function loadCurrentView() {
      updateToolbarForView();
      if (state.view === "authors") {
        await loadAuthors();
      } else {
        await loadItems();
      }
    }

    // 条目与作者列表加载及渲染
    async function loadItems() {
      $("listError").textContent = "";
      const params = new URLSearchParams({
        kind: state.kind,
        status: state.status,
        page: String(state.page),
        pageSize: String(state.pageSize),
      });
      if (state.kind !== "config" && state.kind !== "fod_icon" && state.entryType !== "all") {
        params.set("entryType", state.entryType);
      }
      if (state.q.trim()) params.set("q", state.q.trim());
      try {
        const data = await apiFetch("/api/admin/items?" + params.toString());
        renderItems(data.items || [], data.pagination || { page: 1, totalPages: 1, total: 0 });
      } catch (err) {
        if (err.message !== "Unauthorized") {
          $("listError").textContent = "加载失败: " + err.message;
        }
      }
    }

    async function loadAuthors() {
      $("listError").textContent = "";
      const params = new URLSearchParams({
        official: state.official,
        page: String(state.page),
        pageSize: String(state.pageSize),
      });
      if (state.q.trim()) params.set("q", state.q.trim());
      try {
        const data = await apiFetch("/api/admin/authors?" + params.toString());
        renderAuthors(data.items || [], data.pagination || { page: 1, totalPages: 1, total: 0 });
      } catch (err) {
        if (err.message !== "Unauthorized") {
          $("listError").textContent = "加载作者失败: " + err.message;
        }
      }
    }

    function updatePagination(pag) {
      $("totalBadge").textContent = (pag.total ?? 0) + (state.view === "authors" ? " 位" : " 条");
      state.totalPages = Math.max(1, pag.totalPages || 1);
      $("pageInfo").textContent = "第 " + (pag.page || 1) + " / " + state.totalPages + " 页";
      $("prevBtn").disabled = (pag.page || 1) <= 1;
      $("nextBtn").disabled = (pag.page || 1) >= state.totalPages;
    }

    function renderItems(items, pag) {
      const grid = $("itemGrid");
      grid.innerHTML = "";
      updatePagination({ ...pag, total: pag.total ?? items.length });
      $("emptyState").style.display = items.length === 0 ? "block" : "none";

      for (const item of items) {
        const card = el("div", "item-card");
        card.addEventListener("click", () => openDetail(item.kind, item.id));

        const top = el("div", "row-between");
        top.appendChild(el("div", "title", item.name));
        const rightBadges = el("div", "tags");
        if (item.kind === "config") {
          rightBadges.appendChild(el("span", "badge", "配置"));
        } else if (item.kind === "fod_icon") {
          rightBadges.appendChild(el("span", "badge single", "指纹图标"));
          rightBadges.appendChild(el("span", item.isAnimated ? "badge warn" : "badge", item.isAnimated ? "动图" : "静态"));
        } else {
          rightBadges.appendChild(
            el("span", item.entryType === "single" ? "badge single" : "badge", shortcutTypeLabel(item))
          );
        }
        rightBadges.appendChild(statusBadge(item.status));
        top.appendChild(rightBadges);
        card.appendChild(top);

        const authorRow = el("div", "tags");
        authorRow.appendChild(el("span", "muted", "作者: " + item.author));
        const ob = officialBadge(item.authorIsOfficial, item.authorBadgeLabel);
        if (ob) authorRow.appendChild(ob);
        authorRow.appendChild(el("span", "muted", "· 下载: " + item.downloads + " · " + formatTime(item.createdAt)));
        card.appendChild(authorRow);

        if (item.description) {
          card.appendChild(el("div", "desc", item.description));
        }

        const flags = el("div", "tags");
        if (item.hasRootRisk) flags.appendChild(el("span", "badge danger", "高危动作"));
        if (item.customImageCount > 0) flags.appendChild(el("span", "badge warn", "自定义图 " + item.customImageCount + " 张"));
        if (item.reportsCount > 0) flags.appendChild(el("span", "badge danger", "举报 " + item.reportsCount));
        if (item.kind === "config") {
          flags.appendChild(el("span", "badge", item.keyCount + " 键"));
          if (item.linkedShortcutPack) {
            const lp = item.linkedShortcutPack;
            const cls = lp.status === "approved" ? "badge ok" : lp.status === "hidden" ? "badge danger" : "badge warn";
            flags.appendChild(el("span", cls, "关联快捷包: " + lp.name + " (" + statusText(lp.status) + ")"));
          } else if (item.linkedShortcutPackId) {
            flags.appendChild(el("span", "badge warn", "关联快捷包: " + item.linkedShortcutPackId));
          }
        } else if (item.kind === "fod_icon") {
          flags.appendChild(el("span", "badge", String(item.fileExt || "").toUpperCase() + " · " + item.width + "×" + item.height));
          if (item.isAnimated) {
            flags.appendChild(el("span", "badge warn", item.frameCount + " 帧 / " + Math.round((item.durationMs || 0) / 100) / 10 + "s"));
          }
          flags.appendChild(el("span", "badge", Math.round((item.sizeBytes / 1024) * 10) / 10 + " KB"));
        } else if (item.entryType === "single") {
          const preview = item.previewItem;
          const summaryParts = [];
          if (preview && preview.actionType) {
            summaryParts.push("动作: " + preview.actionType);
          } else if (Array.isArray(item.actionTypes) && item.actionTypes.length > 0) {
            summaryParts.push("动作: " + item.actionTypes.join(", "));
          }
          if (preview && preview.subtitle) {
            summaryParts.push(preview.subtitle);
          }
          if (item.folderCount > 0) {
            summaryParts.push("含 " + item.folderCount + " 文件夹");
          }
          flags.appendChild(el("span", "badge", summaryParts.length > 0 ? summaryParts.join(" · ") : "单项预览"));
        } else {
          flags.appendChild(el("span", "badge", item.shortcutCount + " 项 / " + item.folderCount + " 文件夹"));
        }
        card.appendChild(flags);
        grid.appendChild(card);
      }
    }

    function renderAuthors(authors, pag) {
      const grid = $("itemGrid");
      grid.innerHTML = "";
      updatePagination({ ...pag, total: pag.total ?? authors.length });
      $("emptyState").style.display = authors.length === 0 ? "block" : "none";

      for (const author of authors) {
        const card = el("div", "item-card static-card");
        const top = el("div", "row-between");
        top.appendChild(el("div", "title", author.displayName));
        const badges = el("div", "tags");
        const ob = officialBadge(author.isOfficial, author.badgeLabel);
        if (ob) {
          badges.appendChild(ob);
        } else {
          badges.appendChild(el("span", "badge", "普通作者"));
          if (author.badgeLabel) {
            badges.appendChild(el("span", "badge warn", "预设文案: " + author.badgeLabel));
          }
        }
        top.appendChild(badges);
        card.appendChild(top);

        card.appendChild(el("div", "muted", "规范化名称: " + author.normalizedName + " · ID: " + author.id.slice(0, 8) + "..."));
        card.appendChild(
          el(
            "div",
            "muted",
            "作品数: " + author.configCount + " 配置 / " + author.shortcutCount + " 快捷包 / " + (author.fodIconCount || 0) + " 指纹图标 · 更新: " + formatTime(author.updatedAt)
          )
        );

        const actions = el("div", "card-actions");
        const toggleBtn = el(
          "button",
          author.isOfficial ? "warn" : "ok",
          author.isOfficial ? "取消官方徽章" : "开启官方徽章"
        );
        toggleBtn.addEventListener("click", () => toggleOfficialBadge(author));
        actions.appendChild(toggleBtn);

        const editBtn = el("button", "primary", "编辑 / 徽章文案");
        editBtn.addEventListener("click", () => openAuthorModal(author));
        actions.appendChild(editBtn);

        const delBtn = el("button", "danger", "释放昵称");
        delBtn.addEventListener("click", () => deleteAuthor(author));
        actions.appendChild(delBtn);

        card.appendChild(actions);
        grid.appendChild(card);
      }
    }

    // 作者信息编辑与徽章操作
    async function toggleOfficialBadge(author) {
      $("listError").textContent = "";
      const nextOfficial = !author.isOfficial;
      const nextBadgeLabel = nextOfficial && !(author.badgeLabel || "").trim() ? "官方" : author.badgeLabel || "";
      try {
        await apiFetch("/api/admin/authors/" + encodeURIComponent(author.id), {
          method: "PATCH",
          body: JSON.stringify({ isOfficial: nextOfficial, badgeLabel: nextBadgeLabel }),
        });
        await loadAuthors();
      } catch (err) {
        if (err.message !== "Unauthorized") {
          $("listError").textContent = "操作失败: " + err.message;
        }
      }
    }

    async function deleteAuthor(author) {
      if (
        !confirm(
          "确定删除作者「" +
            author.displayName +
            "」并释放该昵称？其已发布配置与快捷包将保留并保留快照作者名，不再绑定原设备。"
        )
      ) {
        return;
      }
      $("listError").textContent = "";
      try {
        await apiFetch("/api/admin/authors/" + encodeURIComponent(author.id), {
          method: "DELETE",
        });
        await loadAuthors();
      } catch (err) {
        if (err.message !== "Unauthorized") {
          $("listError").textContent = "删除失败: " + err.message;
        }
      }
    }

    function openAuthorModal(author) {
      state.editingAuthor = author;
      $("authorModalError").textContent = "";
      $("authorModalMeta").textContent = "ID: " + author.id + " · 作品: " + author.configCount + " 配置 / " + author.shortcutCount + " 快捷包 / " + (author.fodIconCount || 0) + " 指纹图标";
      $("authorNameInput").value = author.displayName || "";
      $("authorOfficialInput").checked = Boolean(author.isOfficial);
      $("authorBadgeInput").value = author.badgeLabel || "";
      $("authorBackdrop").classList.add("open");
    }

    function closeAuthorModal() {
      $("authorBackdrop").classList.remove("open");
      state.editingAuthor = null;
    }

    $("authorEditForm").addEventListener("submit", async (e) => {
      e.preventDefault();
      if (!state.editingAuthor) return;
      $("authorModalError").textContent = "";
      const displayName = $("authorNameInput").value.trim();
      const isOfficial = $("authorOfficialInput").checked;
      const badgeLabel = $("authorBadgeInput").value.trim();
      try {
        await apiFetch("/api/admin/authors/" + encodeURIComponent(state.editingAuthor.id), {
          method: "PATCH",
          body: JSON.stringify({ displayName, isOfficial, badgeLabel }),
        });
        closeAuthorModal();
        await loadAuthors();
      } catch (err) {
        if (err.message !== "Unauthorized") {
          $("authorModalError").textContent = "保存失败: " + err.message;
        }
      }
    });

    // 条目详情弹窗与审核状态变更
    async function openDetail(kind, id) {
      $("detailError").textContent = "";
      $("detailBackdrop").classList.add("open");
      $("detailTitle").textContent = "加载中...";
      $("detailLinkedSection").style.display = "none";
      $("detailFodSection").style.display = "none";
      $("detailImagesSection").style.display = "none";
      $("detailRiskSection").style.display = "none";
      $("detailReportsSection").style.display = "none";
      $("detailRawBody").textContent = "";
      revokeFodBlobUrl();
      $("fodPreviewImg").removeAttribute("src");
      $("fodPreviewStatus").textContent = "";

      try {
        const data = await apiFetch("/api/admin/items/" + encodeURIComponent(kind) + "/" + encodeURIComponent(id));
        const item = data.item;
        state.currentDetail = { kind, id };
        $("detailTitle").textContent = item.name;
        const kindLabel = kind === "config" ? "配置" : kind === "fod_icon" ? "指纹图标" : shortcutTypeLabel(item);
        $("detailMeta").textContent =
          kindLabel +
          " · ID: " + item.id +
          " · 作者: " + item.author +
          (item.authorId ? " (AuthorID: " + item.authorId.slice(0, 8) + "...)" : "") +
          " · 大小: " + item.sizeBytes + " B" +
          " · SHA256: " + item.sha256.slice(0, 12) + "..." +
          " · 创建: " + formatTime(item.createdAt);

        const badges = $("detailBadges");
        badges.innerHTML = "";
        if (kind === "shortcut") {
          badges.appendChild(
            el("span", item.entryType === "single" ? "badge single" : "badge", shortcutTypeLabel(item))
          );
        } else if (kind === "fod_icon") {
          badges.appendChild(el("span", item.isAnimated ? "badge warn" : "badge", item.isAnimated ? "动图" : "静态"));
          badges.appendChild(el("span", "badge", item.width + "×" + item.height));
        }
        badges.appendChild(statusBadge(item.status));
        const ob = officialBadge(item.authorIsOfficial, item.authorBadgeLabel);
        if (ob) badges.appendChild(ob);
        for (const r of (item.reviewReasons || [])) {
          badges.appendChild(el("span", "badge warn", "触发审核: " + r));
        }
        for (const t of (item.tags || [])) {
          badges.appendChild(el("span", "badge", "#" + t));
        }
        $("detailDesc").textContent = item.description || "（无简介）";

        if (kind === "config" && item.linkedShortcutPack) {
          const lp = item.linkedShortcutPack;
          const card = $("detailLinkedCard");
          card.innerHTML = "";
          const row = el("div", "row-between");
          const left = el("div");
          left.appendChild(el("strong", "", lp.name));
          left.appendChild(
            el(
              "div",
              "muted",
              "ID: " + lp.id + " · " + lp.shortcutCount + " 项 / " + lp.folderCount + " 文件夹" +
              (lp.hasRootRisk ? " · 含高危动作" : "") +
              (lp.customImageCount > 0 ? " · 自定义图 " + lp.customImageCount + " 张" : "")
            )
          );
          row.appendChild(left);
          const right = el("div", "tags");
          right.appendChild(statusBadge(lp.status));
          const jumpBtn = el("button", "primary", "查看快捷包");
          jumpBtn.addEventListener("click", () => openDetail("shortcut", lp.id));
          right.appendChild(jumpBtn);
          row.appendChild(right);
          card.appendChild(row);
          $("detailLinkedSection").style.display = "block";
        }

        if (kind === "fod_icon" && data.adminMediaUrl) {
          $("detailFodSection").style.display = "block";
          const pGrid = $("fodParamsGrid");
          pGrid.innerHTML = "";
          const paramPairs = [
            ["格式 / MIME", String(item.fileExt || "").toUpperCase() + " (" + item.mimeType + ")"],
            ["尺寸 / 大小", item.width + "×" + item.height + " · " + Math.round((item.sizeBytes / 1024) * 10) / 10 + " KB"],
            ["帧数 / 时长", item.isAnimated ? (item.frameCount + " 帧 · " + Math.round((item.durationMs || 0) / 100) / 10 + "s") : "静态单帧"],
            ["推荐缩放", Math.round((item.recScale || 1) * 100) + "%"],
            ["推荐透明度", Math.round((item.recAlpha || 1) * 100) + "%"],
            ["推荐裁切", item.recCropShape === 1 ? "圆形裁切" : "原图比例"],
            ["推荐播放", (item.recGifPlayMode === 1 ? "循环" : "播放 1 轮") + " · " + (item.recGifSpeed || 1) + "x · " + (item.recGifMaxFps || 20) + "fps"],
          ];
          for (const [k, v] of paramPairs) {
            const cell = el("div", "fod-param-cell");
            cell.appendChild(el("div", "muted", k));
            cell.appendChild(el("div", "", v));
            pGrid.appendChild(cell);
          }
          $("fodPreviewStatus").textContent = "正在加载 R2 媒体预览...";
          fetch(data.adminMediaUrl, { headers: { Authorization: "Bearer " + state.token } })
            .then((r) => {
              if (!r.ok) throw new Error("HTTP " + r.status);
              return r.blob();
            })
            .then((blob) => {
              if (!state.currentDetail || state.currentDetail.id !== id) return;
              revokeFodBlobUrl();
              const objUrl = URL.createObjectURL(blob);
              state.fodBlobUrl = objUrl;
              $("fodPreviewImg").src = objUrl;
              $("fodPreviewStatus").textContent = "";
            })
            .catch((e) => {
              if (!state.currentDetail || state.currentDetail.id !== id) return;
              $("fodPreviewStatus").textContent = "预览加载失败: " + e.message;
            });
        }

        const imgs = data.extractedImages || [];
        if (imgs.length > 0) {
          const grid = $("detailImagesGrid");
          grid.innerHTML = "";
          for (const img of imgs) {
            const box = el("div", "img-card");
            const imageEl = document.createElement("img");
            imageEl.src = img.dataUri;
            imageEl.alt = img.path;
            box.appendChild(imageEl);
            box.appendChild(el("div", "muted", img.path + " (" + img.field + ")"));
            box.appendChild(el("div", "muted", img.mimeType + " · " + Math.round((img.sizeBytes / 1024) * 10) / 10 + " KB"));
            grid.appendChild(box);
          }
          $("detailImagesSection").style.display = "block";
        }

        const risks = data.riskSummary || [];
        if (risks.length > 0) {
          const list = $("detailRiskList");
          list.innerHTML = "";
          for (const r of risks) {
            const box = el("div", "risk-item");
            const head = el("div", "row-between");
            head.appendChild(el("strong", "", r.path + " [" + r.actionType + "]"));
            head.appendChild(el("span", "badge danger", r.reason));
            box.appendChild(head);
            box.appendChild(el("div", "muted", "shellUseRoot=" + Boolean(r.shellUseRoot) + ", userId=" + (r.userId || 0)));
            const pre = el("pre", "", r.payload || "(空载荷)");
            box.appendChild(pre);
            list.appendChild(box);
          }
          $("detailRiskSection").style.display = "block";
        }

        const reports = data.reports || [];
        if (reports.length > 0) {
          const rList = $("detailReportsList");
          rList.innerHTML = "";
          for (const rep of reports) {
            const row = el("div", "card");
            row.style.marginBottom = "6px";
            row.appendChild(el("div", "muted", formatTime(rep.createdAt) + " · IP#" + rep.ipHashPrefix));
            row.appendChild(el("div", "", rep.reason || "（未填写理由）"));
            rList.appendChild(row);
          }
          $("detailReportsSection").style.display = "block";
        }

        try {
          $("detailRawBody").textContent = JSON.stringify(JSON.parse(data.rawBody), null, 2);
        } catch {
          $("detailRawBody").textContent = data.rawBody || "";
        }
      } catch (err) {
        $("detailError").textContent = "加载详情失败: " + err.message;
      }
    }

    function closeModal() {
      $("detailBackdrop").classList.remove("open");
      revokeFodBlobUrl();
      $("fodPreviewImg").removeAttribute("src");
      state.currentDetail = null;
    }

    async function updateStatus(status) {
      if (!state.currentDetail) return;
      const { kind, id } = state.currentDetail;
      $("detailError").textContent = "";
      try {
        await apiFetch("/api/admin/items/" + encodeURIComponent(kind) + "/" + encodeURIComponent(id) + "/status", {
          method: "POST",
          body: JSON.stringify({ status }),
        });
        closeModal();
        await loadCurrentView();
      } catch (err) {
        $("detailError").textContent = "更新状态失败: " + err.message;
      }
    }

    async function deleteCurrentItem() {
      if (!state.currentDetail) return;
      if (!confirm("确定永久删除该条目及其正文与举报记录？此操作不可恢复。")) return;
      const { kind, id } = state.currentDetail;
      $("detailError").textContent = "";
      try {
        await apiFetch("/api/admin/items/" + encodeURIComponent(kind) + "/" + encodeURIComponent(id), {
          method: "DELETE",
        });
        closeModal();
        await loadCurrentView();
      } catch (err) {
        $("detailError").textContent = "删除失败: " + err.message;
      }
    }

    // 事件绑定与初始化
    $("loginForm").addEventListener("submit", async (e) => {
      e.preventDefault();
      const token = $("tokenInput").value.trim();
      if (!token) return;
      state.token = token;
      $("loginError").textContent = "";
      try {
        await apiFetch("/api/admin/items?pageSize=1");
        sessionStorage.setItem(STORAGE_KEY, token);
        $("tokenInput").value = "";
        showApp();
        await loadCurrentView();
      } catch (err) {
        state.token = "";
        sessionStorage.removeItem(STORAGE_KEY);
        $("loginError").textContent = err.message === "Unauthorized" ? "ADMIN_TOKEN 不正确" : err.message;
      }
    });

    $("logoutBtn").addEventListener("click", () => logout());
    $("closeModalBtn").addEventListener("click", closeModal);
    $("detailBackdrop").addEventListener("click", (e) => {
      if (e.target === $("detailBackdrop")) closeModal();
    });
    $("closeAuthorModalBtn").addEventListener("click", closeAuthorModal);
    $("cancelAuthorBtn").addEventListener("click", closeAuthorModal);
    $("authorBackdrop").addEventListener("click", (e) => {
      if (e.target === $("authorBackdrop")) closeAuthorModal();
    });

    $("btnApprove").addEventListener("click", () => updateStatus("approved"));
    $("btnPending").addEventListener("click", () => updateStatus("pending"));
    $("btnHide").addEventListener("click", () => updateStatus("hidden"));
    $("btnDelete").addEventListener("click", deleteCurrentItem);
    $("fodBgOled").addEventListener("click", () => { $("fodPreviewBox").className = "fod-preview-box"; });
    $("fodBgDark").addEventListener("click", () => { $("fodPreviewBox").className = "fod-preview-box dark"; });
    $("fodBgLight").addEventListener("click", () => { $("fodPreviewBox").className = "fod-preview-box light"; });

    $("tabBar").addEventListener("click", (e) => {
      const btn = e.target.closest(".tab");
      if (!btn) return;
      for (const node of $("tabBar").querySelectorAll(".tab")) node.classList.remove("active");
      btn.classList.add("active");
      state.view = btn.dataset.view || "items";
      if (state.view === "items") {
        state.kind = btn.dataset.kind;
        state.status = btn.dataset.status;
      }
      state.page = 1;
      loadCurrentView();
    });

    $("entryTypeFilter").addEventListener("change", () => {
      state.entryType = $("entryTypeFilter").value;
      state.page = 1;
      loadCurrentView();
    });

    $("officialFilter").addEventListener("change", () => {
      state.official = $("officialFilter").value;
      state.page = 1;
      loadCurrentView();
    });

    $("searchBtn").addEventListener("click", () => {
      state.q = $("searchInput").value;
      state.page = 1;
      loadCurrentView();
    });
    $("searchInput").addEventListener("keydown", (e) => {
      if (e.key === "Enter") {
        state.q = $("searchInput").value;
        state.page = 1;
        loadCurrentView();
      }
    });
    $("refreshBtn").addEventListener("click", loadCurrentView);
    $("prevBtn").addEventListener("click", () => {
      if (state.page > 1) {
        state.page -= 1;
        loadCurrentView();
      }
    });
    $("nextBtn").addEventListener("click", () => {
      if (state.page < state.totalPages) {
        state.page += 1;
        loadCurrentView();
      }
    });

    if (state.token) {
      showApp();
      loadCurrentView();
    } else {
      showLogin();
    }
  </script>
</body>
</html>`;
}
