// 数据库行数据格式化器：将 D1 查询结果映射为公开或管理端响应结构
export function safeParseJsonArray(raw) {
  if (!raw || typeof raw !== "string") return [];
  try {
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export function safeParseJsonObject(raw) {
  if (!raw || typeof raw !== "string") return null;
  try {
    const parsed = JSON.parse(raw);
    return typeof parsed === "object" && parsed !== null && !Array.isArray(parsed) ? parsed : null;
  } catch {
    return null;
  }
}

// 映射作者公开信息与管理端作者信息
export function formatPublicAuthor(row) {
  if (!row) return null;
  return {
    id: row.id,
    displayName: row.display_name,
    isOfficial: Boolean(row.is_official),
    badgeLabel: row.badge_label || "",
    createdAt: Number(row.created_at),
    updatedAt: Number(row.updated_at),
  };
}

export function formatAdminAuthor(row) {
  return {
    ...formatPublicAuthor(row),
    normalizedName: row.normalized_name,
    configCount: Number(row.config_count || 0),
    shortcutCount: Number(row.shortcut_count || 0),
  };
}

// 映射配置条目（含可选关联快捷包摘要）
export function formatConfigRow(row, options = { includeLinkedStatus: false }) {
  const hasLinkedPack = Boolean(row.linked_pack_id);
  return {
    id: row.id,
    name: row.name,
    description: row.description,
    author: row.author,
    authorId: row.author_id || null,
    authorIsOfficial: Boolean(row.author_is_official),
    authorBadgeLabel: row.author_badge_label || "",
    linkedShortcutPackId: hasLinkedPack ? row.linked_pack_id : null,
    linkedShortcutPack: hasLinkedPack
      ? {
          id: row.linked_pack_id,
          name: row.linked_pack_name || "",
          shortcutCount: Number(row.linked_pack_shortcut_count || 0),
          folderCount: Number(row.linked_pack_folder_count || 0),
          hasRootRisk: Boolean(row.linked_pack_has_root_risk),
          customImageCount: Number(row.linked_pack_custom_image_count || 0),
          ...(options.includeLinkedStatus ? { status: row.linked_pack_status || "" } : {}),
        }
      : null,
    tags: safeParseJsonArray(row.tags_json),
    layoutStyle: Number(row.layout_style),
    materialStyle: Number(row.material_style),
    keyCount: Number(row.key_count),
    shortcutCount: Number(row.shortcut_count),
    hasShortcuts: Boolean(row.has_shortcuts),
    customImageCount: Number(row.custom_image_count),
    hasRootRisk: Boolean(row.has_root_risk),
    riskSummary: safeParseJsonArray(row.risk_summary_json),
    reviewReasons: safeParseJsonArray(row.review_reasons_json),
    minAppVersionCode: Number(row.min_app_version_code),
    appVersion: row.app_version || "",
    downloads: Number(row.downloads),
    reportsCount: Number(row.reports_count),
    status: row.status,
    sha256: row.sha256,
    sizeBytes: Number(row.size_bytes),
    createdAt: Number(row.created_at),
    updatedAt: Number(row.updated_at),
  };
}

// 映射快捷方式/快捷包条目
export function formatShortcutRow(row) {
  const entryType = row.entry_type === "single" ? "single" : "pack";
  return {
    id: row.id,
    name: row.name,
    description: row.description,
    author: row.author,
    authorId: row.author_id || null,
    authorIsOfficial: Boolean(row.author_is_official),
    authorBadgeLabel: row.author_badge_label || "",
    entryType,
    previewItem: entryType === "single" ? safeParseJsonObject(row.preview_item_json) : null,
    tags: safeParseJsonArray(row.tags_json),
    shortcutCount: Number(row.shortcut_count),
    folderCount: Number(row.folder_count),
    actionTypes: safeParseJsonArray(row.action_types_json),
    customImageCount: Number(row.custom_image_count),
    hasRootRisk: Boolean(row.has_root_risk),
    riskSummary: safeParseJsonArray(row.risk_summary_json),
    reviewReasons: safeParseJsonArray(row.review_reasons_json),
    minAppVersionCode: Number(row.min_app_version_code),
    appVersion: row.app_version || "",
    downloads: Number(row.downloads),
    reportsCount: Number(row.reports_count),
    status: row.status,
    sha256: row.sha256,
    sizeBytes: Number(row.size_bytes),
    createdAt: Number(row.created_at),
    updatedAt: Number(row.updated_at),
  };
}

// 映射管理后台统一列表条目
export function formatUnifiedAdminRow(row) {
  if (row.kind === "config") {
    return {
      kind: "config",
      ...formatConfigRow(row, { includeLinkedStatus: true }),
    };
  }
  return {
    kind: "shortcut",
    ...formatShortcutRow(row),
  };
}
