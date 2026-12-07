package io.github.qmryqmm.hyperopen.model;

import android.util.Log;

import org.json.JSONObject;

/**
 * 「系统快捷方式」动作的结构化规格（actionPayload 的 JSON 载体）。
 * 包含 packageName、shortcutId、label 与 kind（pinned / dynamic / manifest）字段。
 */
public final class SystemShortcutSpec {
    private static final String TAG = "HyperOpen_SysShortcut";

    public static final String KIND_PINNED = "pinned";
    public static final String KIND_DYNAMIC = "dynamic";
    public static final String KIND_MANIFEST = "manifest";
    public static final String KIND_UNKNOWN = "";

    public String packageName = "";
    public String shortcutId = "";
    public String label = "";
    public String kind = KIND_UNKNOWN;

    public SystemShortcutSpec() {}

    public SystemShortcutSpec(String packageName, String shortcutId, String label, String kind) {
        this.packageName = packageName == null ? "" : packageName.trim();
        this.shortcutId = shortcutId == null ? "" : shortcutId.trim();
        this.label = label == null ? "" : label.trim();
        this.kind = normalizeKind(kind);
    }

    public static String normalizeKind(String kind) {
        if (kind == null) return KIND_UNKNOWN;
        String k = kind.trim().toLowerCase(java.util.Locale.ROOT);
        if (KIND_PINNED.equals(k) || KIND_DYNAMIC.equals(k) || KIND_MANIFEST.equals(k)) {
            return k;
        }
        return KIND_UNKNOWN;
    }

    public String toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("packageName", packageName == null ? "" : packageName.trim());
            o.put("shortcutId", shortcutId == null ? "" : shortcutId.trim());
            o.put("label", label == null ? "" : label.trim());
            o.put("kind", normalizeKind(kind));
            return o.toString();
        } catch (Throwable t) {
            Log.e(TAG, "SystemShortcutSpec 序列化失败", t);
            return "{}";
        }
    }

    public static SystemShortcutSpec fromJson(String payload) {
        SystemShortcutSpec spec = new SystemShortcutSpec();
        if (payload == null || payload.trim().isEmpty()) return spec;
        try {
            JSONObject o = new JSONObject(payload.trim());
            spec.packageName = o.optString("packageName", "").trim();
            spec.shortcutId = o.optString("shortcutId", "").trim();
            spec.label = o.optString("label", "").trim();
            spec.kind = normalizeKind(o.optString("kind", KIND_UNKNOWN));
        } catch (Throwable t) {
            Log.w(TAG, "SystemShortcutSpec 解析失败，按空规格处理: " + payload, t);
        }
        return spec;
    }

    public boolean isValid() {
        return packageName != null && !packageName.trim().isEmpty()
                && shortcutId != null && !shortcutId.trim().isEmpty();
    }

    public boolean isPinned() {
        return KIND_PINNED.equals(normalizeKind(kind));
    }

    public String resolvePackage() {
        String pkg = packageName == null ? "" : packageName.trim();
        return pkg.isEmpty() ? null : pkg;
    }

    public String kindDisplayLabel() {
        String k = normalizeKind(kind);
        if (KIND_PINNED.equals(k)) return "桌面固定";
        if (KIND_DYNAMIC.equals(k)) return "动态快捷方式";
        if (KIND_MANIFEST.equals(k)) return "静态快捷方式";
        return "";
    }

    public String describe() {
        String pkg = packageName == null ? "" : packageName.trim();
        String sid = shortcutId == null ? "" : shortcutId.trim();
        String lbl = label == null ? "" : label.trim();
        if (pkg.isEmpty() && sid.isEmpty()) {
            return "";
        }
        String base = pkg + " / " + sid;
        if (!lbl.isEmpty()) {
            return base + " (" + lbl + ")";
        }
        return base;
    }
}
