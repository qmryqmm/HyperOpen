package io.github.qmryqmm.hyperopen.provider;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

import io.github.qmryqmm.hyperopen.BuildConfig;
import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;
import io.github.qmryqmm.hyperopen.log.ShortcutLaunchLogStore;
import io.github.qmryqmm.hyperopen.safety.SafetyStore;
import io.github.qmryqmm.hyperopen.util.DePrefs;
import io.github.qmryqmm.hyperopen.util.FodIconStore;

/**
 * 模块核心跨进程 ContentProvider：仅允许自身进程及 SystemUI 调用，
 * 提供配置读取、安全模式状态机、Root Shell 桥接、FOD 坐标保存与启动日志上报接口。
 */
public class SettingsProvider extends ContentProvider {
    private static final String TAG = "HyperOpen_Provider";
    private static final String SYSTEMUI_PACKAGE = "com.android.systemui";
    private static final int PER_USER_RANGE = 100000;
    public static final String AUTHORITY = "io.github.qmryqmm.hyperopen.provider";

    private volatile int cachedSystemUiAppId = -1;

    public static final String METHOD_GET_CONFIG = "get_config";
    public static final String METHOD_SAVE_FOD_CENTER = "save_fod_center";
    /** 轻量静默探活，用于面板展开时后台解冻模块进程 */
    public static final String METHOD_PING = "ping";
    /**
     * 跨进程 Shell/Root 执行桥：由模块 App 进程代执行命令（SystemUI 直接调 su 无法弹授权且易超时）。
     * extras: cmd(必填), useRoot(默认 true), useRootStr(调试兼容)
     */
    public static final String METHOD_RUN_SHELL = "run_shell";
    /** 跨进程系统快捷方式 Root ABX 兜底拉起：SystemUI 调用 startShortcut 受限时由模块 App 解析并执行 am start */
    public static final String METHOD_RUN_SHORTCUT_ROOT_FALLBACK = "run_shortcut_root_fallback";
    /** 跨进程启动日志上报：SystemUI 等外部进程将快捷方式执行结果写入模块独立 DE 日志文件 */
    public static final String METHOD_RECORD_LAUNCH_LOG = "record_launch_log";

    /** 安全模式：启动闸门查询（SystemUI 每次启动时调用，并据此决定是否安装 Hook） */
    public static final String METHOD_SAFETY_CHECK = "safety_check";
    /** 安全模式：即时上报一次 Hook 相关崩溃 */
    public static final String METHOD_SAFETY_REPORT = "safety_report_crash";
    /** 安全模式：存活确认（Hook 装好后一段时间仍活着 → 本次会话视为健康） */
    public static final String METHOD_SAFETY_HEARTBEAT = "safety_heartbeat";
    /** 安全模式：只读状态查询（供模块 UI 显示） */
    public static final String METHOD_SAFETY_STATE = "safety_state";
    /** 安全模式：退出安全模式并重新启用 Hook */
    public static final String METHOD_SAFETY_EXIT = "safety_exit";
    /** 安全模式：清空崩溃计数与崩溃日志 */
    public static final String METHOD_SAFETY_CLEAR = "safety_clear";
    /** 安全模式：Hook 总开关 */
    public static final String METHOD_SAFETY_SET_ENABLED = "safety_set_enabled";
    /** 安全模式：把本次 SystemUI 会话登记为「已安装 Hook」，其异常退出才计入崩溃队列 */
    public static final String METHOD_SAFETY_MARK_HOOKED = "safety_mark_hooked";
    /** 安全模式：SystemUI 上报实时 Hook 注入成功与运行状态 */
    public static final String METHOD_SAFETY_REPORT_INJECTED = "safety_report_injected";

    @Override
    public boolean onCreate() {
        Log.i(TAG, "SettingsProvider 初始化成功");
        // Direct Boot 锁定期拉起时尝试迁移旧版 CE 数据到 DE（未解锁时自动跳过）
        try {
            Context sctx = getContext();
            if (sctx != null) {
                io.github.qmryqmm.hyperopen.util.DePrefs.migrateCeToDe(sctx, HyperOpenConfig.PREF_NAME);
            }
        } catch (Throwable ignored) {}
        return true;
    }

    @Nullable
    @Override
    public Bundle call(@NonNull String method, @Nullable String arg, @Nullable Bundle extras) {
        if (!isCallerAuthorized()) {
            Log.w(TAG, "拒绝未授权 Provider 调用: method=" + method + ", uid=" + Binder.getCallingUid());
            if (METHOD_RUN_SHELL.equals(method)) {
                Bundle denied = new Bundle();
                denied.putBoolean("accepted", false);
                return denied;
            }
            return new Bundle();
        }
        // 每次调用前尝试补一次 CE→DE 迁移（已迁移时内部直接短路返回）
        try {
            Context mctx = getContext();
            if (mctx != null) {
                DePrefs.migrateCeToDe(mctx, HyperOpenConfig.PREF_NAME);
            }
        } catch (Throwable ignored) {}
        // 安全模式方法组：统一捕获异常，防止未捕获异常跨进程抛回 SystemUI
        if (isSafetyMethod(method)) {
            Context sctx = getContext();
            if (sctx == null) {
                return wrap(null);
            }
            try {
                if (METHOD_SAFETY_CHECK.equals(method)) {
                    return wrap(SafetyStore.safetyCheck(sctx));
                }
                if (METHOD_SAFETY_REPORT.equals(method)) {
                    return wrap(SafetyStore.reportCrash(sctx, arg));
                }
                if (METHOD_SAFETY_HEARTBEAT.equals(method)) {
                    return wrap(SafetyStore.heartbeat(sctx));
                }
                if (METHOD_SAFETY_STATE.equals(method)) {
                    return wrap(SafetyStore.getState(sctx));
                }
                if (METHOD_SAFETY_EXIT.equals(method)) {
                    Log.w(TAG, "收到退出安全模式请求，Hook 将在 SystemUI 下次启动时恢复");
                    return wrap(SafetyStore.exitSafeMode(sctx));
                }
                if (METHOD_SAFETY_CLEAR.equals(method)) {
                    return wrap(SafetyStore.clearCrash(sctx));
                }
                if (METHOD_SAFETY_SET_ENABLED.equals(method)) {
                    boolean enabled = extras == null || extras.getBoolean("enabled", true);
                    return wrap(SafetyStore.setHookEnabled(sctx, enabled));
                }
                if (METHOD_SAFETY_MARK_HOOKED.equals(method)) {
                    return wrap(SafetyStore.markSessionHooked(sctx));
                }
                if (METHOD_SAFETY_REPORT_INJECTED.equals(method)) {
                    int pid = extras != null ? extras.getInt("pid", 0) : 0;
                    boolean active = extras == null || extras.getBoolean("active", true);
                    int hookCount = extras != null ? extras.getInt("hook_count", 0) : 0;
                    String version = extras != null ? extras.getString("version", "") : "";
                    return wrap(SafetyStore.reportHookInjected(sctx, pid, active, hookCount, version));
                }
            } catch (Throwable t) {
                Log.e(TAG, "安全模式方法 " + method + " 执行异常，返回保守结果", t);
                return wrap(null);
            }
        }

        if (METHOD_SAVE_FOD_CENTER.equals(method)) {
            Context ctx = getContext();
            if (ctx != null && extras != null) {
                try {
                    float fx = extras.getFloat("fod_x", 0f);
                    float fy = extras.getFloat("fod_y", 0f);
                    if (fx > 0f && fy > 0f && Float.isFinite(fx) && Float.isFinite(fy)) {
                        SharedPreferences sp = DePrefs.get(ctx, HyperOpenConfig.PREF_NAME);
                        sp.edit()
                            .putFloat("last_real_fod_x", fx)
                            .putFloat("last_real_fod_y", fy)
                            .commit();
                        DePrefs.applyWorldReadable(ctx, HyperOpenConfig.PREF_NAME);
                    }
                } catch (Throwable ignored) {}
            }
            return new Bundle();
        }

        if (METHOD_PING.equals(method)) {
            // 轻量静默探活，仅完成进程唤醒解冻
            Bundle r = new Bundle();
            r.putBoolean("pong", true);
            return r;
        }

        if (METHOD_RECORD_LAUNCH_LOG.equals(method)) {
            Bundle r = new Bundle();
            r.putBoolean("ok", false);
            try {
                Context ctx = getContext();
                if (ctx != null && extras != null) {
                    ShortcutLaunchLogStore.Entry entry = ShortcutLaunchLogStore.Entry.fromBundle(extras);
                    if (entry != null) {
                        ShortcutLaunchLogStore.recordLocal(ctx, entry);
                        r.putBoolean("ok", true);
                    }
                }
            } catch (Throwable t) {
                Log.e(TAG, "record_launch_log 执行异常", t);
            }
            return r;
        }

        if (METHOD_RUN_SHELL.equals(method)) {
            Bundle r = new Bundle();
            r.putBoolean("accepted", false);
            try {
                if (extras != null) {
                    String cmd = extras.getString("cmd");
                    boolean useRoot = extras.getBoolean("useRoot", true);
                    if (BuildConfig.DEBUG) {
                        String useRootStr = extras.getString("useRootStr");
                        if (useRootStr != null) {
                            useRoot = "true".equalsIgnoreCase(useRootStr);
                        }
                    }
                    if (cmd != null && !cmd.isEmpty()) {
                        boolean hasLogMeta = extras.getBoolean("has_log_meta", false);
                        ShortcutLaunchLogStore.Entry logTemplate = hasLogMeta
                                ? ShortcutLaunchLogStore.Entry.fromBundle(extras)
                                : null;
                        boolean checkAmError = extras.getBoolean("check_am_error", false);
                        Context ctx = getContext();
                        io.github.qmryqmm.hyperopen.model.ShortcutItem.runShellCommandWithLog(
                                ctx, cmd, useRoot, logTemplate, checkAmError, 4000L);
                        Log.i(TAG, "run_shell 桥接受理(" + (useRoot ? "root" : "shell") + "): " + cmd);
                        r.putBoolean("accepted", true);
                    }
                }
            } catch (Throwable t) {
                Log.e(TAG, "run_shell 桥接执行异常", t);
            }
            return r;
        }

        if (METHOD_GET_CONFIG.equals(method)) {
            Context ctx = getContext();
            if (ctx != null) {
                SharedPreferences sp = DePrefs.get(ctx, HyperOpenConfig.PREF_NAME);
                Bundle bundle = HyperOpenConfig.exportProviderBundle(sp);
                Log.d(TAG, "成功响应 SystemUI 配置查询: offsetY=" + bundle.getInt("offset_y"));
                return bundle;
            }
        }

        if (io.github.qmryqmm.hyperopen.util.SystemShortcutBridge.METHOD_CONSUME_SHORTCUT_CMD.equals(method)) {
            Bundle out = new Bundle();
            Bundle cmd = io.github.qmryqmm.hyperopen.util.SystemShortcutBridge.consumePendingCommand(arg);
            if (cmd != null) {
                out.putAll(cmd);
                out.putBoolean("found", true);
            } else {
                out.putBoolean("found", false);
            }
            return out;
        }

        if (io.github.qmryqmm.hyperopen.util.SystemShortcutBridge.METHOD_REPORT_SHORTCUT_RESULT.equals(method)) {
            Bundle out = new Bundle();
            boolean delivered = io.github.qmryqmm.hyperopen.util.SystemShortcutBridge
                    .completePendingRequest(arg, extras);
            out.putBoolean("ok", delivered);
            return out;
        }

        if (METHOD_RUN_SHORTCUT_ROOT_FALLBACK.equals(method)) {
            Bundle out = new Bundle();
            out.putBoolean("accepted", false);
            try {
                Context ctx = getContext();
                if (ctx != null && extras != null) {
                    String pkg = extras.getString("pkg", "").trim();
                    String shortcutId = extras.getString("shortcut_id", "").trim();
                    int userId = Math.max(0, extras.getInt("user_id", 0));
                    String uri = io.github.qmryqmm.hyperopen.util.SystemShortcutAbxReader
                            .resolveLaunchIntentUriViaRoot(ctx, pkg, shortcutId, userId);
                    if (uri != null && !uri.trim().isEmpty()) {
                        boolean hasLogMeta = extras.getBoolean("has_log_meta", false);
                        ShortcutLaunchLogStore.Entry logTemplate = hasLogMeta
                                ? ShortcutLaunchLogStore.Entry.fromBundle(extras)
                                : null;
                        if (logTemplate != null) {
                            logTemplate.useRoot = true;
                        }
                        String cmd = (userId > 0 ? "am start --user " + userId + " " : "am start ")
                                + io.github.qmryqmm.hyperopen.model.ShortcutItem.quoteForShell(uri);
                        io.github.qmryqmm.hyperopen.model.ShortcutItem.runShellCommandWithLog(
                                ctx, cmd, true, logTemplate, true, 4000L);
                        Log.i(TAG, "系统快捷方式 Root ABX 兜底受理: " + pkg + "/" + shortcutId + " user=" + userId);
                        out.putBoolean("accepted", true);
                    }
                }
            } catch (Throwable t) {
                Log.e(TAG, "run_shortcut_root_fallback 异常", t);
            }
            return out;
        }
        return null;
    }

    private boolean isCallerAuthorized() {
        int callingUid = Binder.getCallingUid();
        if (callingUid < 0) {
            return false;
        }
        int myUid = Process.myUid();
        if (callingUid == myUid) {
            return true;
        }
        if (BuildConfig.DEBUG && (callingUid == Process.ROOT_UID || callingUid == Process.SHELL_UID)) {
            return true;
        }
        Context ctx = getContext();
        if (ctx == null) {
            return false;
        }
        int systemUiAppId = resolveSystemUiAppId(ctx);
        if (systemUiAppId <= 0 || getAppId(callingUid) != systemUiAppId) {
            return false;
        }
        String callingPkg;
        try {
            callingPkg = getCallingPackage();
        } catch (Throwable t) {
            Log.w(TAG, "校验调用方包名异常: uid=" + callingUid, t);
            return false;
        }
        if (callingPkg != null && !SYSTEMUI_PACKAGE.equals(callingPkg)) {
            Log.w(TAG, "拒绝同 UID 非 SystemUI 包名调用: pkg=" + callingPkg + ", uid=" + callingUid);
            return false;
        }
        return true;
    }

    private int resolveSystemUiAppId(@NonNull Context ctx) {
        int cached = cachedSystemUiAppId;
        if (cached > 0) {
            return cached;
        }
        try {
            PackageManager pm = ctx.getPackageManager();
            if (pm == null) {
                return -1;
            }
            ApplicationInfo ai = pm.getApplicationInfo(SYSTEMUI_PACKAGE, PackageManager.MATCH_SYSTEM_ONLY);
            if (ai != null && (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) {
                int appId = getAppId(ai.uid);
                if (appId > 0) {
                    cachedSystemUiAppId = appId;
                    return appId;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "解析 com.android.systemui appId 失败: " + t.getMessage());
        }
        return -1;
    }

    private static int getAppId(int uid) {
        return uid >= 0 ? uid % PER_USER_RANGE : -1;
    }

    @Nullable
    @Override
    public ParcelFileDescriptor openFile(@NonNull Uri uri, @NonNull String mode) throws FileNotFoundException {
        if (!isCallerAuthorized()) {
            Log.w(TAG, "拒绝未授权 openFile 调用: uri=" + uri + ", uid=" + Binder.getCallingUid());
            throw new SecurityException("Unauthorized caller");
        }
        if (mode == null || !"r".equals(mode)) {
            throw new SecurityException("Only read-only mode is supported");
        }
        Context ctx = getContext();
        if (ctx == null) {
            throw new FileNotFoundException("Provider context unavailable");
        }
        List<String> segments = uri.getPathSegments();
        if (segments == null || segments.size() != 2
                || !FodIconStore.PROVIDER_PATH_SEGMENT.equals(segments.get(0))) {
            throw new FileNotFoundException("Unsupported uri: " + uri);
        }
        String assetId = segments.get(1);
        if (!FodIconStore.isValidAssetId(assetId)) {
            throw new FileNotFoundException("Invalid asset id");
        }
        File file = FodIconStore.resolveAssetFile(ctx, assetId);
        if (file == null || !file.exists() || !file.isFile()) {
            throw new FileNotFoundException("Asset not found: " + assetId);
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Nullable
    @Override
    public Cursor query(@NonNull Uri uri, @Nullable String[] projection, @Nullable String selection, @Nullable String[] selectionArgs, @Nullable String sortOrder) {
        return null;
    }

    @Nullable
    @Override
    public String getType(@NonNull Uri uri) {
        return "vnd.android.cursor.item/vnd.io.github.qmryqmm.hyperopen.config";
    }

    @Nullable
    @Override
    public Uri insert(@NonNull Uri uri, @Nullable ContentValues values) {
        return null;
    }

    @Override
    public int delete(@NonNull Uri uri, @Nullable String selection, @Nullable String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(@NonNull Uri uri, @Nullable ContentValues values, @Nullable String selection, @Nullable String[] selectionArgs) {
        return 0;
    }

    private static boolean isSafetyMethod(@Nullable String method) {
        if (method == null) {
            return false;
        }
        return METHOD_SAFETY_CHECK.equals(method)
            || METHOD_SAFETY_REPORT.equals(method)
            || METHOD_SAFETY_HEARTBEAT.equals(method)
            || METHOD_SAFETY_STATE.equals(method)
            || METHOD_SAFETY_EXIT.equals(method)
            || METHOD_SAFETY_CLEAR.equals(method)
            || METHOD_SAFETY_SET_ENABLED.equals(method)
            || METHOD_SAFETY_MARK_HOOKED.equals(method)
            || METHOD_SAFETY_REPORT_INJECTED.equals(method);
    }

    /**
     * 包装状态返回值：当存储暂不可用返回 null 时，补齐 storage_unavailable=true 的未决结果，
     * 避免调用方将 Direct Boot 锁定期误判为安全模式激活。
     */
    @NonNull
    private Bundle wrap(@Nullable Bundle b) {
        if (b != null) {
            return b;
        }
        Log.e(TAG, "安全模式状态读取失败（存储暂不可用），返回可重试的未决结果");
        Bundle fallback = new Bundle();
        fallback.putBoolean("storage_unavailable", true);
        fallback.putBoolean("allowed", false);
        fallback.putBoolean("safe_mode", false);
        fallback.putBoolean("hook_enabled", false);
        fallback.putBoolean("just_triggered", false);
        fallback.putBoolean("premature_exit", false);
        fallback.putInt("crash_count", 0);
        fallback.putInt("total_crash", 0);
        fallback.putInt("threshold", SafetyStore.CRASH_THRESHOLD);
        return fallback;
    }
}
