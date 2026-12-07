package io.github.qmryqmm.hyperopen.util;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 模块 App 与 SystemUI 之间的系统快捷方式认证拉取桥接器：
 * App 登记一次性指令并通过广播唤醒 SystemUI，SystemUI 经鉴权 Provider 拉取指令、执行 LauncherApps 调用并回传结果，
 * 避免第三方伪造广播直接触发敏感操作。
 */
public final class SystemShortcutBridge {
    private static final String TAG = "HyperOpen_ScBridge";

    public static final String ACTION_SHORTCUT_CMD = "io.github.qmryqmm.hyperopen.ACTION_SYSTEM_SHORTCUT_CMD";
    public static final String METHOD_CONSUME_SHORTCUT_CMD = "consume_shortcut_cmd";
    public static final String METHOD_REPORT_SHORTCUT_RESULT = "report_shortcut_result";

    public static final String EXTRA_REQUEST_ID = "request_id";
    public static final String OP_QUERY = "query";
    public static final String OP_ICON = "icon";
    public static final String OP_LAUNCH = "launch";

    private static final long ENTRY_TTL_MS = 15_000L;
    private static final int MAX_SERIALIZED_ITEMS = 1500;
    private static final int MAX_SERIALIZED_CHARS = 420_000;

    private static final ConcurrentHashMap<String, PendingEntry> PENDING = new ConcurrentHashMap<>();

    private SystemShortcutBridge() {}

    /** 单条系统快捷方式轻量元数据（跨进程仅传元数据，不带图标位图）。 */
    public static final class ShortcutMeta {
        public String packageName = "";
        public String shortcutId = "";
        public String shortLabel = "";
        public String longLabel = "";
        public int userId = 0;
        public boolean isPinned = false;
        public boolean isDynamic = false;
        public boolean isManifest = false;
        public int rank = 0;
        public int iconResId = 0;
        public String iconResName = "";
        public boolean hasBitmapIcon = false;
        public String bitmapPath = "";

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("p", packageName);
                o.put("i", shortcutId);
                o.put("s", shortLabel);
                o.put("l", longLabel);
                o.put("u", userId);
                o.put("pin", isPinned);
                o.put("dyn", isDynamic);
                o.put("man", isManifest);
                o.put("r", rank);
                if (iconResId != 0) o.put("ir", iconResId);
                if (iconResName != null && !iconResName.isEmpty()) o.put("irn", iconResName);
                if (hasBitmapIcon) o.put("hb", true);
                if (bitmapPath != null && !bitmapPath.isEmpty()) o.put("bp", bitmapPath);
            } catch (Throwable ignored) {}
            return o;
        }

        public static ShortcutMeta fromJson(JSONObject o) {
            ShortcutMeta m = new ShortcutMeta();
            if (o == null) return m;
            m.packageName = o.optString("p", "").trim();
            m.shortcutId = o.optString("i", "").trim();
            m.shortLabel = o.optString("s", "").trim();
            m.longLabel = o.optString("l", "").trim();
            m.userId = o.optInt("u", 0);
            m.isPinned = o.optBoolean("pin", false);
            m.isDynamic = o.optBoolean("dyn", false);
            m.isManifest = o.optBoolean("man", false);
            m.rank = o.optInt("r", 0);
            m.iconResId = o.optInt("ir", 0);
            m.iconResName = o.optString("irn", "").trim();
            m.hasBitmapIcon = o.optBoolean("hb", false);
            m.bitmapPath = o.optString("bp", "").trim();
            return m;
        }
    }

    public static final class QueryResult {
        public final boolean reachedSystemUi;
        public final boolean hasPermission;
        public final List<ShortcutMeta> items;
        public final String error;
        public final String source;

        public QueryResult(boolean reachedSystemUi, boolean hasPermission,
                List<ShortcutMeta> items, String error, String source) {
            this.reachedSystemUi = reachedSystemUi;
            this.hasPermission = hasPermission;
            this.items = items != null ? items : new ArrayList<>();
            this.error = error != null ? error : "";
            this.source = source != null ? source : "";
        }
    }

    public static final class LaunchResult {
        public final boolean reachedSystemUi;
        public final boolean hasPermission;
        public final boolean ok;
        public final String error;

        public LaunchResult(boolean reachedSystemUi, boolean hasPermission, boolean ok, String error) {
            this.reachedSystemUi = reachedSystemUi;
            this.hasPermission = hasPermission;
            this.ok = ok;
            this.error = error != null ? error : "";
        }
    }

    private static final class PendingEntry {
        final Bundle command;
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean consumed = new AtomicBoolean(false);
        final long createdAtMs = System.currentTimeMillis();
        volatile Bundle result;

        PendingEntry(Bundle command) {
            this.command = command;
        }
    }

    /** 供 SettingsProvider 在校验 SystemUI 调用方身份后原子消费待处理指令。 */
    public static Bundle consumePendingCommand(String requestId) {
        pruneExpired();
        if (requestId == null || requestId.trim().isEmpty()) {
            return null;
        }
        PendingEntry entry = PENDING.get(requestId);
        if (entry == null) {
            return null;
        }
        if (System.currentTimeMillis() - entry.createdAtMs > ENTRY_TTL_MS) {
            PENDING.remove(requestId, entry);
            return null;
        }
        if (!entry.consumed.compareAndSet(false, true)) {
            return null;
        }
        return new Bundle(entry.command);
    }

    /** 供 SettingsProvider 接收 SystemUI 回传的执行结果并唤醒等待线程。 */
    public static boolean completePendingRequest(String requestId, Bundle result) {
        if (requestId == null || requestId.trim().isEmpty()) {
            return false;
        }
        PendingEntry entry = PENDING.remove(requestId);
        if (entry == null) {
            return false;
        }
        entry.result = result != null ? new Bundle(result) : new Bundle();
        entry.latch.countDown();
        return true;
    }

    /** 通过 SystemUI 代理查询全部已启用系统快捷方式（应在后台线程调用）。 */
    public static QueryResult queryViaSystemUi(Context ctx, long timeoutMs) {
        Bundle cmd = new Bundle();
        cmd.putString("op", OP_QUERY);
        Bundle res = dispatchAndAwait(ctx, cmd, timeoutMs);
        if (res == null) {
            return new QueryResult(false, false, new ArrayList<>(), "SystemUI 未响应或尚未挂载模块", "");
        }
        boolean hasPerm = res.getBoolean("has_permission", false);
        String error = res.getString("error", "");
        String json = res.getString("items_json", "");
        List<ShortcutMeta> items = fromCompactJson(json);
        return new QueryResult(true, hasPerm, items, error, "systemui");
    }

    /** 通过 SystemUI 代理获取单条快捷方式的专属图标 PNG 字节（应在后台线程调用）。 */
    public static byte[] fetchShortcutIconViaSystemUi(
            Context ctx, String pkg, String shortcutId, int userId, long timeoutMs) {
        if (pkg == null || pkg.trim().isEmpty() || shortcutId == null || shortcutId.trim().isEmpty()) {
            return null;
        }
        Bundle cmd = new Bundle();
        cmd.putString("op", OP_ICON);
        cmd.putString("pkg", pkg.trim());
        cmd.putString("shortcut_id", shortcutId.trim());
        cmd.putInt("user_id", Math.max(0, userId));
        Bundle res = dispatchAndAwait(ctx, cmd, timeoutMs);
        if (res == null) {
            return null;
        }
        byte[] bytes = res.getByteArray("icon_png");
        return (bytes != null && bytes.length > 0) ? bytes : null;
    }

    /** 通过 SystemUI 代理测试拉起指定系统快捷方式（应在后台线程调用）。 */
    public static LaunchResult launchViaSystemUi(
            Context ctx, String pkg, String shortcutId, int userId, long timeoutMs) {
        if (pkg == null || pkg.trim().isEmpty() || shortcutId == null || shortcutId.trim().isEmpty()) {
            return new LaunchResult(false, false, false, "包名或快捷方式 ID 为空");
        }
        Bundle cmd = new Bundle();
        cmd.putString("op", OP_LAUNCH);
        cmd.putString("pkg", pkg.trim());
        cmd.putString("shortcut_id", shortcutId.trim());
        cmd.putInt("user_id", Math.max(0, userId));
        Bundle res = dispatchAndAwait(ctx, cmd, timeoutMs);
        if (res == null) {
            return new LaunchResult(false, false, false, "SystemUI 未响应或尚未挂载模块");
        }
        boolean hasPerm = res.getBoolean("has_permission", false);
        boolean ok = res.getBoolean("ok", false);
        String err = res.getString("error", "");
        return new LaunchResult(true, hasPerm, ok, err);
    }

    private static Bundle dispatchAndAwait(Context ctx, Bundle cmd, long timeoutMs) {
        if (ctx == null) return null;
        pruneExpired();
        String requestId = UUID.randomUUID().toString();
        PendingEntry entry = new PendingEntry(cmd);
        PENDING.put(requestId, entry);
        try {
            Intent wake = new Intent(ACTION_SHORTCUT_CMD);
            wake.setPackage("com.android.systemui");
            wake.putExtra(EXTRA_REQUEST_ID, requestId);
            ctx.sendBroadcast(wake);

            long waitMs = Math.max(200L, timeoutMs);
            if (!entry.latch.await(waitMs, TimeUnit.MILLISECONDS)) {
                PENDING.remove(requestId, entry);
                return null;
            }
            return entry.result;
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            PENDING.remove(requestId, entry);
            return null;
        } catch (Throwable t) {
            Log.w(TAG, "发送系统快捷方式代理指令失败", t);
            PENDING.remove(requestId, entry);
            return null;
        }
    }

    public static String toCompactJson(List<ShortcutMeta> items) {
        if (items == null || items.isEmpty()) {
            return "[]";
        }
        JSONArray arr = new JSONArray();
        int totalChars = 2;
        int limit = Math.min(items.size(), MAX_SERIALIZED_ITEMS);
        for (int i = 0; i < limit; i++) {
            ShortcutMeta m = items.get(i);
            if (m == null) continue;
            JSONObject o = m.toJson();
            String s = o.toString();
            if (totalChars + s.length() + 1 > MAX_SERIALIZED_CHARS) {
                break;
            }
            arr.put(o);
            totalChars += s.length() + 1;
        }
        return arr.toString();
    }

    public static List<ShortcutMeta> fromCompactJson(String json) {
        List<ShortcutMeta> out = new ArrayList<>();
        if (json == null || json.trim().isEmpty()) {
            return out;
        }
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                ShortcutMeta m = ShortcutMeta.fromJson(o);
                if (!m.packageName.isEmpty() && !m.shortcutId.isEmpty()) {
                    out.add(m);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "解析系统快捷方式元数据 JSON 失败", t);
        }
        return out;
    }

    /** 将 Root 读取到的桌面固定快捷方式补充合并到主结果列表（如 API 29 或跨桌面限制场景）。 */
    public static boolean mergePinnedShortcuts(List<ShortcutMeta> primary, List<ShortcutMeta> rootItems) {
        if (primary == null || rootItems == null || rootItems.isEmpty()) {
            return false;
        }
        Map<String, ShortcutMeta> existingMap = new java.util.HashMap<>(primary.size());
        for (ShortcutMeta item : primary) {
            if (item == null || item.packageName.isEmpty() || item.shortcutId.isEmpty()) continue;
            existingMap.put(item.userId + ":" + item.packageName + ":" + item.shortcutId, item);
        }
        boolean merged = false;
        for (ShortcutMeta r : rootItems) {
            if (r == null || !r.isPinned || r.packageName.isEmpty() || r.shortcutId.isEmpty()) {
                continue;
            }
            String key = r.userId + ":" + r.packageName + ":" + r.shortcutId;
            ShortcutMeta existing = existingMap.get(key);
            if (existing != null) {
                if (!existing.isPinned) {
                    existing.isPinned = true;
                    if (existing.bitmapPath.isEmpty() && !r.bitmapPath.isEmpty()) {
                        existing.bitmapPath = r.bitmapPath;
                    }
                    if (!existing.hasBitmapIcon && r.hasBitmapIcon) {
                        existing.hasBitmapIcon = true;
                    }
                    merged = true;
                }
            } else {
                ShortcutMeta copy = new ShortcutMeta();
                copy.packageName = r.packageName;
                copy.shortcutId = r.shortcutId;
                copy.shortLabel = r.shortLabel;
                copy.longLabel = r.longLabel;
                copy.userId = r.userId;
                copy.isPinned = true;
                copy.isDynamic = r.isDynamic;
                copy.isManifest = r.isManifest;
                copy.rank = r.rank;
                copy.iconResId = r.iconResId;
                copy.iconResName = r.iconResName;
                copy.hasBitmapIcon = r.hasBitmapIcon;
                copy.bitmapPath = r.bitmapPath;
                primary.add(copy);
                existingMap.put(key, copy);
                merged = true;
            }
        }
        return merged;
    }

    private static void pruneExpired() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, PendingEntry>> it = PENDING.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, PendingEntry> e = it.next();
            if (now - e.getValue().createdAtMs > ENTRY_TTL_MS) {
                it.remove();
            }
        }
    }
}
