package io.github.qmryqmm.hyperopen.util;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 锁屏指纹快捷启动联动解锁 MIUI/HyperOS 应用锁的核心工具类：
 * 1. 免 Root 直启路径（方案 A）：复用原生 `fod_quick_open` + `Settings.Secure("fod_auth_fingerprint")` 协议，
 *    交由 SecurityCenter 的 AppLockActivity / ConfirmAccessControl 自动校验并放行，且带 3s 超时与息屏兜底清零。
 * 2. Root / Shell 路径（方案 B）：绕过 AppLockActivity 对 callingPackage == com.android.systemui 的校验限制，
 *    在完整复刻系统安全闸门后调用 `SecurityManager.addAccessControlPassForUser(pkg, userId)` 预授权。
 *
 * 注意：禁止引用 de.robv.android.xposed.*，因为该类会被模块 App 进程与 JVM 单元测试直接加载。
 */
public final class AppLockLinkageHelper {
    private static final String TAG = "HyperOpen_AppLock";

    private static final String OWN_PACKAGE = "io.github.qmryqmm.hyperopen";
    public static final String EXTRA_FOD_QUICK_OPEN = "fod_quick_open";
    public static final String SECURE_FOD_QUICK_OPEN = "fod_quick_open";
    public static final String SECURE_FOD_AUTH_FINGERPRINT = "fod_auth_fingerprint";
    public static final String SECURE_AC_LOCK_ENABLED = "access_control_lock_enabled";
    /** 小米系统历史拼写即 "applicatinlock"（少一个 o），必须原样对齐。 */
    public static final String SECURE_USE_FINGERPRINT_STATE = "com_miui_applicatinlock_use_fingerprint_state";
    public static final String SECURE_WRONG_FP_ATTEMPTS = "auth_wrong_fingerprint_attempt_num";
    public static final String SECURE_LOCKOUT_DEADLINE = "applock_countDownTimer_deadline";

    public static final int USE_FINGERPRINT_ENABLED_VALUE = 2;
    public static final int MAX_WRONG_FP_ATTEMPTS = 5;
    public static final long MAX_LOCKOUT_WINDOW_MS = 30_000L;
    public static final long CLEANUP_DELAY_MS = 3_000L;
    public static final int XSPACE_USER_ID = 999;

    public static final int AUTH_SOURCE_NONE = 0;
    public static final int AUTH_SOURCE_FINGERPRINT = 1;
    public static final int AUTH_SOURCE_FACE = 1 << 1;
    public static final int AUTH_SOURCE_BLE = 1 << 2;
    public static final int SYNTHETIC_STAY_SCREEN_FINGER_ID = 1;

    private static final Set<String> RESOLVER_PACKAGES = new HashSet<>(Arrays.asList(
            "android",
            "com.android.intentresolver",
            "com.miui.resolver"
    ));

    private static final Set<String> TWO_ARG_EXTRA_FLAGS = new HashSet<>(Arrays.asList(
            "-e", "--es", "--ez", "--ei", "--el", "--ef", "--eu", "--ecn",
            "--eia", "--eial", "--ela", "--elal", "--efa", "--efal", "--esa", "--esal"
    ));

    private static final Set<String> ONE_ARG_VALUE_FLAGS = new HashSet<>(Arrays.asList(
            "-a", "-t", "-c", "-f", "-R", "-P",
            "--start-profiler", "--display", "--windowingMode", "--activityType",
            "--receiver-permission"
    ));

    private static final AtomicLong sArmGeneration = new AtomicLong(0);
    private static volatile boolean sArmedByUs = false;
    private static volatile int sArmedSettingsUser = 0;

    private static volatile Method sGetCurrentUserMethod;
    private static volatile boolean sGetCurrentUserLookedUp;
    private static volatile Method sGetSecureIntForUserMethod;
    private static volatile boolean sGetSecureIntForUserLookedUp;
    private static volatile Method sGetSecureLongForUserMethod;
    private static volatile boolean sGetSecureLongForUserLookedUp;
    private static volatile Method sPutSecureIntForUserMethod;
    private static volatile boolean sPutSecureIntForUserLookedUp;
    private static volatile Method sGetAppAcEnabledAsUserMethod;
    private static volatile Method sCheckAcPassAsUserMethod;
    private static volatile Method sAddAcPassForUserMethod;
    private static volatile Method sResolveActivityAsUserMethod;
    private static volatile boolean sResolveActivityAsUserLookedUp;

    private AppLockLinkageHelper() {}

    /** 解析后的 `am start` 目标信息（供 Root Shell 联动预解锁应用锁使用）。 */
    public static final class AmStartTarget {
        public final String packageName;
        public final int userId;
        public final String intentUri;
        public final String dataUri;

        public AmStartTarget(String packageName, int userId, String intentUri, String dataUri) {
            this.packageName = packageName != null ? packageName : "";
            this.userId = userId;
            this.intentUri = intentUri != null ? intentUri : "";
            this.dataUri = dataUri != null ? dataUri : "";
        }
    }

    /** 双开用户 (999) 与主用户共用主空间 Settings.Secure 配置（对齐 AppLockHelper.isACLockEnabledAsUser）。 */
    public static int normalizeSettingsUserId(int userId) {
        if (userId <= 0 || userId == XSPACE_USER_ID) {
            return 0;
        }
        return userId;
    }

    /** 判断指纹验证是否处于错误次数耗尽或 30 秒倒计时锁定期（对齐 ConfirmAccessControl.h2()）。 */
    public static boolean isLockoutActive(int wrongAttempts, long deadlineElapsedMs, long nowElapsedMs) {
        if (wrongAttempts >= MAX_WRONG_FP_ATTEMPTS) {
            return true;
        }
        return deadlineElapsedMs > 0L
                && deadlineElapsedMs >= nowElapsedMs
                && deadlineElapsedMs <= nowElapsedMs + MAX_LOCKOUT_WINDOW_MS;
    }

    /** 仅真实指纹识别场景要求系统应用锁已启用指纹验证；人脸/蓝牙由模块独立开关授权。 */
    public static boolean requiresSystemFingerprintAppLockSetting(int authSource) {
        return authSource == AUTH_SOURCE_FINGERPRINT;
    }

    /** 结合主开关、子开关与本次解锁来源快照，计算最终允许联动的应用锁认证来源位掩码。 */
    public static int resolveEffectiveAuthSource(
            int authFingerId,
            int stayScreenSource,
            boolean masterEnabled,
            boolean faceEnabled,
            boolean bleEnabled) {
        if (!masterEnabled) {
            return AUTH_SOURCE_NONE;
        }
        if (authFingerId != 0) {
            return AUTH_SOURCE_FINGERPRINT;
        }
        int out = AUTH_SOURCE_NONE;
        if ((stayScreenSource & AUTH_SOURCE_FACE) != 0 && faceEnabled) {
            out |= AUTH_SOURCE_FACE;
        }
        if ((stayScreenSource & AUTH_SOURCE_BLE) != 0 && bleEnabled) {
            out |= AUTH_SOURCE_BLE;
        }
        return out;
    }

    /** 计算最终传递的指纹 ID：真实指纹原样保留，人脸/蓝牙（策略 2）返回合成非零值 1。 */
    public static int resolveEffectiveFingerId(int authFingerId, int effectiveAuthSource) {
        if (effectiveAuthSource == AUTH_SOURCE_NONE) {
            return 0;
        }
        if ((effectiveAuthSource & AUTH_SOURCE_FINGERPRINT) != 0) {
            return authFingerId;
        }
        return SYNTHETIC_STAY_SCREEN_FINGER_ID;
    }

    /** 解析 Shell 命令中首个 `am start` / `cmd activity start-activity` 的目标包名、用户与 URI。 */
    public static AmStartTarget parseAmStartCommand(String shellCmd, int defaultUserId) {
        if (shellCmd == null) {
            return null;
        }
        String trimmed = shellCmd.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        List<List<String>> segments = tokenizeCommandSegments(trimmed);
        for (List<String> tokens : segments) {
            AmStartTarget parsed = parseSingleSegment(tokens, defaultUserId);
            if (parsed != null) {
                return parsed;
            }
        }
        return null;
    }

    private static AmStartTarget parseSingleSegment(List<String> tokens, int defaultUserId) {
        if (tokens == null || tokens.isEmpty()) {
            return null;
        }
        int idx = 0;
        // 跳过前导 env / 变量赋值（如 ENV=1 /system/bin/am ...）
        while (idx < tokens.size() && looksLikeEnvAssignment(tokens.get(idx))) {
            idx++;
        }
        if (idx >= tokens.size()) {
            return null;
        }
        String cmdName = baseName(tokens.get(idx));
        int argStart = -1;
        if ("am".equals(cmdName) && idx + 1 < tokens.size()) {
            String sub = tokens.get(idx + 1);
            if ("start".equals(sub) || "start-activity".equals(sub)) {
                argStart = idx + 2;
            }
        } else if ("cmd".equals(cmdName) && idx + 2 < tokens.size()
                && "activity".equals(tokens.get(idx + 1))
                && ("start-activity".equals(tokens.get(idx + 2)) || "start".equals(tokens.get(idx + 2)))) {
            argStart = idx + 3;
        }
        if (argStart < 0) {
            return null;
        }

        int userId = defaultUserId;
        String componentPkg = "";
        String explicitPkg = "";
        String optionDataUri = "";
        String positionalIntentUri = "";
        String positionalDataUri = "";

        for (int i = argStart; i < tokens.size(); i++) {
            String tok = tokens.get(i);
            if (tok.isEmpty()) {
                continue;
            }
            if ("--user".equals(tok) && i + 1 < tokens.size()) {
                userId = parseUserIdToken(tokens.get(++i), userId);
            } else if (tok.startsWith("--user=")) {
                userId = parseUserIdToken(tok.substring("--user=".length()), userId);
            } else if (("-n".equals(tok) || "--component".equals(tok)) && i + 1 < tokens.size()) {
                String compPkg = extractPackageFromComponent(tokens.get(++i));
                if (!compPkg.isEmpty()) {
                    componentPkg = compPkg;
                }
            } else if (tok.startsWith("-n=")) {
                String compPkg = extractPackageFromComponent(tok.substring(3));
                if (!compPkg.isEmpty()) {
                    componentPkg = compPkg;
                }
            } else if (tok.startsWith("--component=")) {
                String compPkg = extractPackageFromComponent(tok.substring("--component=".length()));
                if (!compPkg.isEmpty()) {
                    componentPkg = compPkg;
                }
            } else if (("-p".equals(tok) || "--package".equals(tok)) && i + 1 < tokens.size()) {
                String p = tokens.get(++i).trim();
                if (!p.isEmpty()) {
                    explicitPkg = p;
                }
            } else if (tok.startsWith("--package=")) {
                String p = tok.substring("--package=".length()).trim();
                if (!p.isEmpty()) {
                    explicitPkg = p;
                }
            } else if ("-d".equals(tok) && i + 1 < tokens.size()) {
                optionDataUri = tokens.get(++i).trim();
            } else if (tok.startsWith("-d=")) {
                optionDataUri = tok.substring(3).trim();
            } else if (TWO_ARG_EXTRA_FLAGS.contains(tok)) {
                i = Math.min(tokens.size() - 1, i + 2);
            } else if (ONE_ARG_VALUE_FLAGS.contains(tok)) {
                if (i + 1 < tokens.size()) {
                    i++;
                }
            } else if (tok.startsWith("-")) {
                // 其它单参数标志（如 -W / -S / --grant-read-uri-permission / --flag=val）跳过即可
            } else {
                if (tok.startsWith("intent:") && positionalIntentUri.isEmpty()) {
                    positionalIntentUri = tok;
                } else if (tok.contains("://") && positionalDataUri.isEmpty()) {
                    positionalDataUri = tok;
                }
            }
        }

        String resolvedPkg = !componentPkg.isEmpty() ? componentPkg : explicitPkg;
        String resolvedData = !optionDataUri.isEmpty() ? optionDataUri : positionalDataUri;
        if (resolvedPkg.isEmpty() && positionalIntentUri.isEmpty() && resolvedData.isEmpty()) {
            return null;
        }
        return new AmStartTarget(resolvedPkg, userId, positionalIntentUri, resolvedData);
    }

    private static boolean looksLikeEnvAssignment(String tok) {
        int eq = tok.indexOf('=');
        if (eq <= 0) {
            return false;
        }
        for (int i = 0; i < eq; i++) {
            char c = tok.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '_')) {
                return false;
            }
        }
        return true;
    }

    private static String baseName(String path) {
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    private static int parseUserIdToken(String raw, int fallback) {
        if (raw == null) {
            return fallback;
        }
        String t = raw.trim();
        if (t.isEmpty() || "current".equalsIgnoreCase(t) || "all".equalsIgnoreCase(t)) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(t);
            return parsed >= 0 ? parsed : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static String extractPackageFromComponent(String comp) {
        if (comp == null) {
            return "";
        }
        String trimmed = comp.trim();
        int slash = trimmed.indexOf('/');
        if (slash <= 0) {
            return "";
        }
        return trimmed.substring(0, slash).trim();
    }

    private static List<List<String>> tokenizeCommandSegments(String cmd) {
        List<List<String>> segments = new ArrayList<>();
        List<String> current = new ArrayList<>();
        StringBuilder buf = new StringBuilder();
        boolean inSingle = false;
        boolean inDouble = false;
        boolean hasTokenContent = false;

        for (int i = 0; i < cmd.length(); i++) {
            char c = cmd.charAt(i);
            if (inSingle) {
                if (c == '\'') {
                    inSingle = false;
                } else {
                    buf.append(c);
                }
                continue;
            }
            if (inDouble) {
                if (c == '"') {
                    inDouble = false;
                } else if (c == '\\' && i + 1 < cmd.length()) {
                    char next = cmd.charAt(++i);
                    buf.append(next);
                } else {
                    buf.append(c);
                }
                continue;
            }
            if (c == '\'') {
                inSingle = true;
                hasTokenContent = true;
            } else if (c == '"') {
                inDouble = true;
                hasTokenContent = true;
            } else if (c == '\\' && i + 1 < cmd.length()) {
                buf.append(cmd.charAt(++i));
                hasTokenContent = true;
            } else if (Character.isWhitespace(c)) {
                if (hasTokenContent) {
                    current.add(buf.toString());
                    buf.setLength(0);
                    hasTokenContent = false;
                }
                if (c == '\n' && !current.isEmpty()) {
                    segments.add(current);
                    current = new ArrayList<>();
                }
            } else if (c == ';' || c == '|' || c == '&') {
                if (hasTokenContent) {
                    current.add(buf.toString());
                    buf.setLength(0);
                    hasTokenContent = false;
                }
                if ((c == '|' || c == '&') && i + 1 < cmd.length() && cmd.charAt(i + 1) == c) {
                    i++;
                }
                if (!current.isEmpty()) {
                    segments.add(current);
                    current = new ArrayList<>();
                }
            } else {
                buf.append(c);
                hasTokenContent = true;
            }
        }
        if (hasTokenContent) {
            current.add(buf.toString());
        }
        if (!current.isEmpty()) {
            segments.add(current);
        }
        return segments;
    }

    private static boolean isOwnAppProcess(Context context) {
        try {
            return context != null && OWN_PACKAGE.equals(context.getPackageName());
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 方案 A：为 SystemUI 免 Root 直启的 Intent 打标并写入临时指纹验证状态。 */
    public static boolean armNativeAppLock(
            Context context,
            String targetPkg,
            int targetUserId,
            int fingerId,
            Intent intentToTag) {
        if (context == null || fingerId == 0 || targetPkg == null || targetPkg.isEmpty() || isOwnAppProcess(context)) {
            return false;
        }
        try {
            ContentResolver cr = context.getContentResolver();
            if (cr == null) {
                return false;
            }
            int currentUser = getCurrentUserId();
            int settingsUser = normalizeSettingsUserId(currentUser);
            int queryUser = targetUserId > 0 ? targetUserId : currentUser;

            if (getSecureIntForUser(cr, SECURE_FOD_QUICK_OPEN, 1, 0) != 1) {
                return false;
            }
            if (getSecureIntForUser(cr, SECURE_AC_LOCK_ENABLED, 0, settingsUser) != 1) {
                return false;
            }
            Object secMgr = getSecurityManager(context);
            if (secMgr == null
                    || !isAppAccessControlEnabled(secMgr, targetPkg, queryUser)
                    || isAppAccessControlPassed(secMgr, targetPkg, queryUser)) {
                return false;
            }

            if (intentToTag != null) {
                intentToTag.putExtra(EXTRA_FOD_QUICK_OPEN, true);
            }
            final long gen = sArmGeneration.incrementAndGet();
            if (!putSecureIntForUser(cr, SECURE_FOD_AUTH_FINGERPRINT, fingerId, settingsUser)) {
                if (intentToTag != null) {
                    intentToTag.removeExtra(EXTRA_FOD_QUICK_OPEN);
                }
                return false;
            }
            sArmedSettingsUser = settingsUser;
            sArmedByUs = true;

            final Context appCtx = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            final int clearUser = settingsUser;
            IpcExecutor.runAsyncDelayed(new Runnable() {
                @Override
                public void run() {
                    if (sArmGeneration.get() != gen || !sArmedByUs) {
                        return;
                    }
                    sArmedByUs = false;
                    try {
                        ContentResolver delayedCr = appCtx.getContentResolver();
                        if (delayedCr != null && getSecureIntForUser(delayedCr, SECURE_FOD_AUTH_FINGERPRINT, 0, clearUser) != 0) {
                            putSecureIntForUser(delayedCr, SECURE_FOD_AUTH_FINGERPRINT, 0, clearUser);
                        }
                    } catch (Throwable ignored) {}
                }
            }, CLEANUP_DELAY_MS);
            Log.i(TAG, "方案 A 已写入原生联动状态: pkg=" + targetPkg + ", queryUser=" + queryUser + ", settingsUser=" + settingsUser);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "方案 A 联动预置异常: pkg=" + targetPkg, t);
            return false;
        }
    }

    /** 方案 A 便捷重载：从 Intent 自动解析目标包名后再打标。 */
    public static boolean armNativeAppLockForIntent(
            Context context,
            Intent intent,
            int targetUserId,
            int fingerId) {
        if (context == null || intent == null || fingerId == 0 || isOwnAppProcess(context)) {
            return false;
        }
        String pkg = resolveTargetPackage(context, intent, targetUserId);
        return armNativeAppLock(context, pkg, targetUserId, fingerId, intent);
    }

    /** 当直启抛出异常或退回 Root 兜底时，立即剥离 Intent 标记并清零本模块写入的 `fod_auth_fingerprint`。 */
    public static void cancelNativeAppLock(Context context, Intent intentToUntag) {
        if (intentToUntag != null) {
            try {
                intentToUntag.removeExtra(EXTRA_FOD_QUICK_OPEN);
            } catch (Throwable ignored) {}
        }
        if (context == null || isOwnAppProcess(context) || !sArmedByUs) {
            return;
        }
        sArmGeneration.incrementAndGet();
        final int clearUser = sArmedSettingsUser;
        sArmedByUs = false;
        try {
            ContentResolver cr = context.getContentResolver();
            if (cr != null) {
                putSecureIntForUser(cr, SECURE_FOD_AUTH_FINGERPRINT, 0, clearUser);
            }
        } catch (Throwable t) {
            Log.w(TAG, "回滚清除 fod_auth_fingerprint 失败", t);
        }
    }

    /** 息屏或卸载 Hook 时异步清零仍处于武装态的 `fod_auth_fingerprint`，防止状态残留。 */
    public static void clearPendingAuthAsync(Context context) {
        if (context == null || isOwnAppProcess(context) || !sArmedByUs) {
            return;
        }
        sArmGeneration.incrementAndGet();
        final int clearUser = sArmedSettingsUser;
        sArmedByUs = false;
        final Context appCtx = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        IpcExecutor.runAsync(new Runnable() {
            @Override
            public void run() {
                try {
                    ContentResolver cr = appCtx.getContentResolver();
                    if (cr != null && getSecureIntForUser(cr, SECURE_FOD_AUTH_FINGERPRINT, 0, clearUser) != 0) {
                        putSecureIntForUser(cr, SECURE_FOD_AUTH_FINGERPRINT, 0, clearUser);
                    }
                } catch (Throwable ignored) {}
            }
        });
    }

    /** 方案 B：供 Root `am start` 路径在启动前通过 SecurityManager 预授权解除应用锁（默认按真实指纹来源）。 */
    public static boolean unlockAppLockDirectForRoot(
            Context context,
            String targetPkg,
            int targetUserId,
            int fingerId) {
        return unlockAppLockDirectForRoot(
                context,
                targetPkg,
                targetUserId,
                fingerId,
                fingerId != 0 ? AUTH_SOURCE_FINGERPRINT : AUTH_SOURCE_NONE);
    }

    /** 方案 B：供 Root `am start` 路径在启动前通过 SecurityManager 预授权解除应用锁，按解锁来源分流系统设置校验。 */
    public static boolean unlockAppLockDirectForRoot(
            Context context,
            String targetPkg,
            int targetUserId,
            int fingerId,
            int authSource) {
        if (context == null || fingerId == 0 || authSource == AUTH_SOURCE_NONE
                || targetPkg == null || targetPkg.isEmpty() || isOwnAppProcess(context)) {
            return false;
        }
        try {
            ContentResolver cr = context.getContentResolver();
            if (cr == null) {
                return false;
            }
            int currentUser = getCurrentUserId();
            int settingsUser = normalizeSettingsUserId(currentUser);
            int queryUser = targetUserId > 0 ? targetUserId : currentUser;

            // 1. 系统总开关与指纹一键直达开关
            if (getSecureIntForUser(cr, SECURE_FOD_QUICK_OPEN, 1, 0) != 1) {
                return false;
            }
            if (getSecureIntForUser(cr, SECURE_AC_LOCK_ENABLED, 0, settingsUser) != 1) {
                return false;
            }
            // 2. 真实指纹要求系统应用锁设置开启指纹验证；人脸/蓝牙在模块内开启即放行
            if (requiresSystemFingerprintAppLockSetting(authSource)
                    && getSecureIntForUser(cr, SECURE_USE_FINGERPRINT_STATE, 1, settingsUser) != USE_FINGERPRINT_ENABLED_VALUE) {
                return false;
            }
            // 3. 密码错误次数与 30s 倒计时锁定期检查
            int wrongAttempts = getSecureIntForUser(cr, SECURE_WRONG_FP_ATTEMPTS, 0, settingsUser);
            long deadline = getSecureLongForUser(cr, SECURE_LOCKOUT_DEADLINE, 0L, settingsUser);
            if (isLockoutActive(wrongAttempts, deadline, SystemClock.elapsedRealtime())) {
                return false;
            }
            // 4. 目标应用确实开启了应用锁且当前未处于已验证放行态
            Object secMgr = getSecurityManager(context);
            if (secMgr == null
                    || !isAppAccessControlEnabled(secMgr, targetPkg, queryUser)
                    || isAppAccessControlPassed(secMgr, targetPkg, queryUser)) {
                return false;
            }

            boolean passed = addAccessControlPassForUser(secMgr, targetPkg, queryUser);
            if (passed) {
                Log.i(TAG, "方案 B 已直解应用锁: pkg=" + targetPkg + ", user=" + queryUser + ", source=" + authSource);
            }
            return passed;
        } catch (Throwable t) {
            Log.w(TAG, "方案 B 直解应用锁异常: pkg=" + targetPkg, t);
            return false;
        }
    }

    /** 方案 B 扩展：解析 Shell 命令中的 `am start` 目标并在全部安全闸门通过时直解应用锁（默认按真实指纹来源）。 */
    public static boolean unlockAppLockDirectForShell(
            Context context,
            String normalizedShellCmd,
            int fingerId) {
        return unlockAppLockDirectForShell(
                context,
                normalizedShellCmd,
                fingerId,
                fingerId != 0 ? AUTH_SOURCE_FINGERPRINT : AUTH_SOURCE_NONE);
    }

    /** 方案 B 扩展：解析 Shell 命令中的 `am start` 目标并在全部安全闸门通过时直解应用锁。 */
    public static boolean unlockAppLockDirectForShell(
            Context context,
            String normalizedShellCmd,
            int fingerId,
            int authSource) {
        if (context == null || fingerId == 0 || authSource == AUTH_SOURCE_NONE
                || normalizedShellCmd == null || normalizedShellCmd.isEmpty()
                || isOwnAppProcess(context)) {
            return false;
        }
        try {
            int currentUser = getCurrentUserId();
            AmStartTarget target = parseAmStartCommand(normalizedShellCmd, currentUser);
            if (target == null) {
                return false;
            }
            int targetUser = target.userId;
            String pkg = target.packageName;
            if (pkg.isEmpty() && !target.intentUri.isEmpty()) {
                try {
                    Intent parsed = Intent.parseUri(target.intentUri, Intent.URI_INTENT_SCHEME);
                    int uriUser = parsed.getIntExtra(
                            io.github.qmryqmm.hyperopen.model.ShortcutItem.EXTRA_TARGET_USER, -1);
                    if (uriUser > 0 && targetUser == currentUser) {
                        targetUser = uriUser;
                    }
                    pkg = resolveTargetPackage(context, parsed, targetUser);
                } catch (Throwable ignored) {}
            } else if (pkg.isEmpty() && !target.dataUri.isEmpty()) {
                try {
                    Intent viewIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(target.dataUri));
                    pkg = resolveTargetPackage(context, viewIntent, targetUser);
                } catch (Throwable ignored) {}
            }
            if (pkg == null || pkg.isEmpty()) {
                return false;
            }
            return unlockAppLockDirectForRoot(context, pkg, targetUser, fingerId, authSource);
        } catch (Throwable t) {
            Log.w(TAG, "解析 Shell 命令并直解应用锁失败", t);
            return false;
        }
    }

    /** 按显式包名 -> Component -> PackageManager resolveActivity 解析目标包名，过滤系统选择窗包名。 */
    public static String resolveTargetPackage(Context context, Intent intent, int targetUserId) {
        if (intent == null) {
            return null;
        }
        String pkg = intent.getPackage();
        if (pkg != null && !pkg.trim().isEmpty()) {
            return pkg.trim();
        }
        ComponentName cn = intent.getComponent();
        if (cn != null && cn.getPackageName() != null && !cn.getPackageName().trim().isEmpty()) {
            return cn.getPackageName().trim();
        }
        if (context == null) {
            return null;
        }
        try {
            PackageManager pm = context.getPackageManager();
            if (pm == null) {
                return null;
            }
            ResolveInfo info = null;
            if (targetUserId > 0) {
                info = resolveActivityAsUser(pm, intent, PackageManager.MATCH_DEFAULT_ONLY, targetUserId);
            }
            if (info == null) {
                info = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
            }
            if (info != null && info.activityInfo != null && info.activityInfo.packageName != null) {
                String resolved = info.activityInfo.packageName.trim();
                if (!resolved.isEmpty() && !RESOLVER_PACKAGES.contains(resolved)) {
                    return resolved;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static ResolveInfo resolveActivityAsUser(PackageManager pm, Intent intent, int flags, int userId) {
        try {
            Method m = sResolveActivityAsUserMethod;
            if (!sResolveActivityAsUserLookedUp) {
                try {
                    m = PackageManager.class.getMethod("resolveActivityAsUser", Intent.class, int.class, int.class);
                    m.setAccessible(true);
                    sResolveActivityAsUserMethod = m;
                } catch (Throwable ignored) {
                } finally {
                    sResolveActivityAsUserLookedUp = true;
                }
            }
            if (m != null) {
                Object res = m.invoke(pm, intent, flags, userId);
                return res instanceof ResolveInfo ? (ResolveInfo) res : null;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static int getCurrentUserId() {
        try {
            Method m = sGetCurrentUserMethod;
            if (!sGetCurrentUserLookedUp) {
                try {
                    m = ActivityManager.class.getMethod("getCurrentUser");
                    m.setAccessible(true);
                    sGetCurrentUserMethod = m;
                } catch (Throwable ignored) {
                } finally {
                    sGetCurrentUserLookedUp = true;
                }
            }
            if (m != null) {
                Object res = m.invoke(null);
                if (res instanceof Integer) {
                    return (Integer) res;
                }
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    private static int getSecureIntForUser(ContentResolver cr, String name, int def, int userId) {
        try {
            Method m = sGetSecureIntForUserMethod;
            if (!sGetSecureIntForUserLookedUp) {
                try {
                    m = Settings.Secure.class.getMethod(
                            "getIntForUser", ContentResolver.class, String.class, int.class, int.class);
                    m.setAccessible(true);
                    sGetSecureIntForUserMethod = m;
                } catch (Throwable ignored) {
                } finally {
                    sGetSecureIntForUserLookedUp = true;
                }
            }
            if (m != null) {
                Object res = m.invoke(null, cr, name, def, userId);
                if (res instanceof Integer) {
                    return (Integer) res;
                }
            }
        } catch (Throwable ignored) {}
        try {
            return Settings.Secure.getInt(cr, name, def);
        } catch (Throwable ignored) {
            return def;
        }
    }

    private static long getSecureLongForUser(ContentResolver cr, String name, long def, int userId) {
        try {
            Method m = sGetSecureLongForUserMethod;
            if (!sGetSecureLongForUserLookedUp) {
                try {
                    m = Settings.Secure.class.getMethod(
                            "getLongForUser", ContentResolver.class, String.class, long.class, int.class);
                    m.setAccessible(true);
                    sGetSecureLongForUserMethod = m;
                } catch (Throwable ignored) {
                } finally {
                    sGetSecureLongForUserLookedUp = true;
                }
            }
            if (m != null) {
                Object res = m.invoke(null, cr, name, def, userId);
                if (res instanceof Long) {
                    return (Long) res;
                }
            }
        } catch (Throwable ignored) {}
        try {
            return Settings.Secure.getLong(cr, name, def);
        } catch (Throwable ignored) {
            return def;
        }
    }

    private static boolean putSecureIntForUser(ContentResolver cr, String name, int value, int userId) {
        try {
            Method m = sPutSecureIntForUserMethod;
            if (!sPutSecureIntForUserLookedUp) {
                try {
                    m = Settings.Secure.class.getMethod(
                            "putIntForUser", ContentResolver.class, String.class, int.class, int.class);
                    m.setAccessible(true);
                    sPutSecureIntForUserMethod = m;
                } catch (Throwable ignored) {
                } finally {
                    sPutSecureIntForUserLookedUp = true;
                }
            }
            if (m != null) {
                Object res = m.invoke(null, cr, name, value, userId);
                return !Boolean.FALSE.equals(res);
            }
        } catch (Throwable ignored) {}
        try {
            return Settings.Secure.putInt(cr, name, value);
        } catch (Throwable t) {
            Log.w(TAG, "写入 Settings.Secure 失败: " + name, t);
            return false;
        }
    }

    private static Object getSecurityManager(Context context) {
        try {
            return context.getSystemService("security");
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isAppAccessControlEnabled(Object secMgr, String pkg, int targetUser) {
        try {
            Method m = sGetAppAcEnabledAsUserMethod;
            if (m == null || m.getDeclaringClass() != secMgr.getClass()) {
                m = secMgr.getClass().getMethod("getApplicationAccessControlEnabledAsUser", String.class, int.class);
                m.setAccessible(true);
                sGetAppAcEnabledAsUserMethod = m;
            }
            return Boolean.TRUE.equals(m.invoke(secMgr, pkg, targetUser));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isAppAccessControlPassed(Object secMgr, String pkg, int targetUser) {
        try {
            Method m = sCheckAcPassAsUserMethod;
            if (m == null || m.getDeclaringClass() != secMgr.getClass()) {
                m = secMgr.getClass().getMethod("checkAccessControlPassAsUser", String.class, int.class);
                m.setAccessible(true);
                sCheckAcPassAsUserMethod = m;
            }
            return Boolean.TRUE.equals(m.invoke(secMgr, pkg, targetUser));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean addAccessControlPassForUser(Object secMgr, String pkg, int targetUser) {
        try {
            Method m = sAddAcPassForUserMethod;
            if (m == null || m.getDeclaringClass() != secMgr.getClass()) {
                m = secMgr.getClass().getMethod("addAccessControlPassForUser", String.class, int.class);
                m.setAccessible(true);
                sAddAcPassForUserMethod = m;
            }
            m.invoke(secMgr, pkg, targetUser);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "调用 SecurityManager.addAccessControlPassForUser 失败: pkg=" + pkg + ", user=" + targetUser, t);
            return false;
        }
    }
}
