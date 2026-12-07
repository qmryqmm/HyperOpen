package io.github.qmryqmm.hyperopen.hook;

import android.content.Context;
import android.content.Intent;
import android.content.pm.LauncherApps;
import android.content.pm.ShortcutInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.DisplayMetrics;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.qmryqmm.hyperopen.model.ShortcutItem;
import io.github.qmryqmm.hyperopen.util.IpcExecutor;
import io.github.qmryqmm.hyperopen.util.SystemShortcutBridge;

/**
 * 运行在 SystemUI 进程内的系统快捷方式代理处理器：
 * 收到唤醒广播后先向模块 SettingsProvider 原子拉取待执行指令（确保无法伪造），
 * 再调用 LauncherApps 执行查询、专属图标提取或 startShortcut，并将结果回传模块 App。
 */
public final class SystemShortcutHostHandler {
    private static final String TAG = "HyperOpen_ScHost";
    private static final Uri PROVIDER_URI = Uri.parse("content://io.github.qmryqmm.hyperopen.provider");
    private static final int MAX_ICON_PX = 128;
    private static final int FALLBACK_ICON_PX = 96;
    private static final int MAX_ICON_BYTES = 48 * 1024;

    private static volatile Method sGetIconResIdMethod;
    private static volatile boolean sGetIconResIdLookedUp = false;
    private static volatile Method sHasIconFileMethod;
    private static volatile boolean sHasIconFileLookedUp = false;

    private SystemShortcutHostHandler() {}

    public static void handleBroadcast(final Context context, final Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        final String requestId = intent.getStringExtra(SystemShortcutBridge.EXTRA_REQUEST_ID);
        if (requestId == null || requestId.trim().isEmpty()) {
            return;
        }
        final Context appCtx = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        IpcExecutor.runAsync(new Runnable() {
            @Override
            public void run() {
                processRequest(appCtx, requestId.trim());
            }
        });
    }

    private static void processRequest(Context ctx, String requestId) {
        Bundle cmd;
        try {
            cmd = ctx.getContentResolver().call(
                    PROVIDER_URI,
                    SystemShortcutBridge.METHOD_CONSUME_SHORTCUT_CMD,
                    requestId,
                    null);
        } catch (Throwable t) {
            Log.w(TAG, "拉取系统快捷方式指令失败: " + requestId, t);
            return;
        }
        if (cmd == null || !cmd.getBoolean("found", false)) {
            return;
        }

        String op = cmd.getString("op", "");
        Bundle result = new Bundle();
        result.putString(SystemShortcutBridge.EXTRA_REQUEST_ID, requestId);

        try {
            LauncherApps la = (LauncherApps) ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE);
            boolean hasPermission = la != null && safeHasHostPermission(la);
            result.putBoolean("has_permission", hasPermission);

            if (SystemShortcutBridge.OP_QUERY.equals(op)) {
                handleQuery(ctx, la, hasPermission, result);
            } else if (SystemShortcutBridge.OP_ICON.equals(op)) {
                handleIcon(la, hasPermission, cmd, result);
            } else if (SystemShortcutBridge.OP_LAUNCH.equals(op)) {
                handleLaunch(la, hasPermission, cmd, result);
            } else {
                result.putBoolean("ok", false);
                result.putString("error", "未知操作: " + op);
            }
        } catch (Throwable t) {
            Log.e(TAG, "执行系统快捷方式代理指令异常: op=" + op, t);
            result.putBoolean("ok", false);
            result.putString("error", t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName());
        }

        try {
            ctx.getContentResolver().call(
                    PROVIDER_URI,
                    SystemShortcutBridge.METHOD_REPORT_SHORTCUT_RESULT,
                    requestId,
                    result);
        } catch (Throwable t) {
            Log.w(TAG, "回传系统快捷方式代理结果失败: " + requestId, t);
        }
    }

    private static void handleQuery(Context ctx, LauncherApps la, boolean hasPerm, Bundle out) {
        if (la == null || !hasPerm) {
            out.putString("items_json", "[]");
            out.putString("error", la == null ? "LauncherApps 不可用" : "SystemUI 缺少系统快捷方式宿主权限");
            return;
        }
        Map<Integer, UserHandle> users = collectTargetUsers(ctx, la);
        List<SystemShortcutBridge.ShortcutMeta> metas = new ArrayList<>();

        for (Map.Entry<Integer, UserHandle> ue : users.entrySet()) {
            int uid = ue.getKey();
            UserHandle handle = ue.getValue();
            try {
                LauncherApps.ShortcutQuery query = new LauncherApps.ShortcutQuery();
                List<ShortcutInfo> list = queryShortcutsSafe(la, query, handle);
                if (list == null) continue;
                for (ShortcutInfo info : list) {
                    if (info == null || !info.isEnabled()) continue;
                    String pkg = info.getPackage();
                    String id = info.getId();
                    if (pkg == null || pkg.isEmpty() || id == null || id.isEmpty()) continue;

                    SystemShortcutBridge.ShortcutMeta meta = new SystemShortcutBridge.ShortcutMeta();
                    meta.packageName = pkg;
                    meta.shortcutId = id;
                    CharSequence sl = info.getShortLabel();
                    CharSequence ll = info.getLongLabel();
                    meta.shortLabel = sl != null ? sl.toString().trim() : "";
                    meta.longLabel = ll != null ? ll.toString().trim() : "";
                    meta.userId = uid;
                    meta.isPinned = info.isPinned();
                    meta.isDynamic = info.isDynamic();
                    meta.isManifest = info.isDeclaredInManifest();
                    meta.rank = info.getRank();
                    meta.iconResId = readIconResourceId(info);
                    meta.hasBitmapIcon = readHasIconFile(info) || (meta.iconResId == 0 && meta.isPinned);
                    metas.add(meta);
                }
            } catch (Throwable t) {
                Log.w(TAG, "查询用户 " + uid + " 系统快捷方式失败", t);
            }
        }
        out.putString("items_json", SystemShortcutBridge.toCompactJson(metas));
        out.putBoolean("ok", true);
    }

    private static void handleIcon(LauncherApps la, boolean hasPerm, Bundle cmd, Bundle out) {
        if (la == null || !hasPerm) {
            return;
        }
        String pkg = cmd.getString("pkg", "").trim();
        String sid = cmd.getString("shortcut_id", "").trim();
        int uid = cmd.getInt("user_id", 0);
        if (pkg.isEmpty() || sid.isEmpty()) {
            return;
        }
        UserHandle handle = ShortcutItem.resolveUserHandleOrCurrent(uid);
        if (handle == null) {
            return;
        }
        LauncherApps.ShortcutQuery query = new LauncherApps.ShortcutQuery();
        query.setPackage(pkg);
        List<String> ids = new ArrayList<>(1);
        ids.add(sid);
        query.setShortcutIds(ids);
        List<ShortcutInfo> list = queryShortcutsSafe(la, query, handle);
        if (list == null || list.isEmpty()) {
            return;
        }
        ShortcutInfo info = list.get(0);
        Drawable drawable = null;
        try {
            drawable = la.getShortcutIconDrawable(info, DisplayMetrics.DENSITY_XHIGH);
        } catch (Throwable ignored) {}
        if (drawable == null) {
            try {
                drawable = la.getShortcutBadgedIconDrawable(info, DisplayMetrics.DENSITY_XHIGH);
            } catch (Throwable ignored) {}
        }
        if (drawable == null) {
            return;
        }
        byte[] png = encodeDrawableToBoundedPng(drawable);
        if (png != null && png.length > 0) {
            out.putByteArray("icon_png", png);
        }
    }

    private static void handleLaunch(LauncherApps la, boolean hasPerm, Bundle cmd, Bundle out) {
        if (la == null || !hasPerm) {
            out.putBoolean("ok", false);
            out.putString("error", la == null ? "LauncherApps 不可用" : "SystemUI 缺少系统快捷方式宿主权限");
            return;
        }
        String pkg = cmd.getString("pkg", "").trim();
        String sid = cmd.getString("shortcut_id", "").trim();
        int uid = cmd.getInt("user_id", 0);
        if (pkg.isEmpty() || sid.isEmpty()) {
            out.putBoolean("ok", false);
            out.putString("error", "包名或快捷方式 ID 为空");
            return;
        }
        UserHandle handle = ShortcutItem.resolveUserHandleOrCurrent(uid);
        if (handle == null) {
            out.putBoolean("ok", false);
            out.putString("error", "无效用户 ID: " + uid);
            return;
        }
        try {
            la.startShortcut(pkg, sid, null, null, handle);
            out.putBoolean("ok", true);
        } catch (Throwable t) {
            out.putBoolean("ok", false);
            out.putString("error", t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName());
        }
    }

    private static Map<Integer, UserHandle> collectTargetUsers(Context ctx, LauncherApps la) {
        Map<Integer, UserHandle> users = new LinkedHashMap<>();
        UserHandle myHandle = Process.myUserHandle();
        users.put(extractUserId(myHandle), myHandle);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && la != null) {
            try {
                List<UserHandle> profiles = la.getProfiles();
                if (profiles != null) {
                    for (UserHandle h : profiles) {
                        if (h == null) continue;
                        int id = extractUserId(h);
                        if (id >= 0 && !users.containsKey(id)) {
                            users.put(id, h);
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        try {
            UserManager um = (UserManager) ctx.getSystemService(Context.USER_SERVICE);
            if (um != null) {
                List<UserHandle> profiles = um.getUserProfiles();
                if (profiles != null) {
                    for (UserHandle h : profiles) {
                        if (h == null) continue;
                        int id = extractUserId(h);
                        if (id >= 0 && !users.containsKey(id)) {
                            users.put(id, h);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return users;
    }

    private static int extractUserId(UserHandle handle) {
        if (handle == null) return 0;
        try {
            Method m = UserHandle.class.getMethod("getIdentifier");
            Object res = m.invoke(handle);
            if (res instanceof Integer) {
                return (Integer) res;
            }
        } catch (Throwable ignored) {}
        String s = handle.toString();
        int l = s.indexOf('{');
        int r = s.indexOf('}');
        if (l >= 0 && r > l + 1) {
            try {
                return Integer.parseInt(s.substring(l + 1, r).trim());
            } catch (NumberFormatException ignored) {}
        }
        return 0;
    }

    private static List<ShortcutInfo> queryShortcutsSafe(
            LauncherApps la,
            LauncherApps.ShortcutQuery query,
            UserHandle handle) {
        int baseFlags = LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                | LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                | LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                query.setQueryFlags(baseFlags | LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED_BY_ANY_LAUNCHER);
                return la.getShortcuts(query, handle);
            } catch (SecurityException se) {
                Log.w(TAG, "FLAG_MATCH_PINNED_BY_ANY_LAUNCHER 查询受限，降级为基础标志", se);
            }
        }
        query.setQueryFlags(baseFlags);
        return la.getShortcuts(query, handle);
    }

    private static boolean safeHasHostPermission(LauncherApps la) {
        try {
            return la.hasShortcutHostPermission();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static int readIconResourceId(ShortcutInfo info) {
        try {
            if (!sGetIconResIdLookedUp) {
                sGetIconResIdMethod = ShortcutInfo.class.getMethod("getIconResourceId");
                sGetIconResIdLookedUp = true;
            }
            if (sGetIconResIdMethod != null) {
                Object res = sGetIconResIdMethod.invoke(info);
                if (res instanceof Integer) {
                    return (Integer) res;
                }
            }
        } catch (Throwable ignored) {
            sGetIconResIdLookedUp = true;
        }
        return 0;
    }

    private static boolean readHasIconFile(ShortcutInfo info) {
        try {
            if (!sHasIconFileLookedUp) {
                sHasIconFileMethod = ShortcutInfo.class.getMethod("hasIconFile");
                sHasIconFileLookedUp = true;
            }
            if (sHasIconFileMethod != null) {
                Object res = sHasIconFileMethod.invoke(info);
                if (res instanceof Boolean) {
                    return (Boolean) res;
                }
            }
        } catch (Throwable ignored) {
            sHasIconFileLookedUp = true;
        }
        return false;
    }

    private static byte[] encodeDrawableToBoundedPng(Drawable drawable) {
        Bitmap bmp = renderDrawableBitmap(drawable, MAX_ICON_PX);
        if (bmp == null) return null;
        byte[] bytes = compressPng(bmp);
        if (bytes != null && bytes.length > MAX_ICON_BYTES) {
            Bitmap smaller = Bitmap.createScaledBitmap(bmp, FALLBACK_ICON_PX, FALLBACK_ICON_PX, true);
            if (smaller != bmp) {
                bmp.recycle();
                bmp = smaller;
            }
            bytes = compressPng(bmp);
        }
        bmp.recycle();
        return bytes;
    }

    private static Bitmap renderDrawableBitmap(Drawable drawable, int maxEdgePx) {
        try {
            if (drawable instanceof BitmapDrawable) {
                Bitmap raw = ((BitmapDrawable) drawable).getBitmap();
                if (raw != null && !raw.isRecycled() && raw.getWidth() > 0 && raw.getHeight() > 0) {
                    int w = raw.getWidth();
                    int h = raw.getHeight();
                    if (w <= maxEdgePx && h <= maxEdgePx) {
                        return raw.copy(Bitmap.Config.ARGB_8888, false);
                    }
                    float scale = Math.min((float) maxEdgePx / w, (float) maxEdgePx / h);
                    int tw = Math.max(1, Math.round(w * scale));
                    int th = Math.max(1, Math.round(h * scale));
                    return Bitmap.createScaledBitmap(raw, tw, th, true);
                }
            }
            int w = drawable.getIntrinsicWidth();
            int h = drawable.getIntrinsicHeight();
            if (w <= 0 || h <= 0) {
                w = maxEdgePx;
                h = maxEdgePx;
            } else if (w > maxEdgePx || h > maxEdgePx) {
                float scale = Math.min((float) maxEdgePx / w, (float) maxEdgePx / h);
                w = Math.max(1, Math.round(w * scale));
                h = Math.max(1, Math.round(h * scale));
            }
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);
            drawable.setBounds(0, 0, w, h);
            drawable.draw(canvas);
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private static byte[] compressPng(Bitmap bmp) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, bos)) {
                return null;
            }
            return bos.toByteArray();
        } catch (Throwable t) {
            return null;
        }
    }
}
