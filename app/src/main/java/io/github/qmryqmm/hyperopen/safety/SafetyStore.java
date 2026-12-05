package io.github.qmryqmm.hyperopen.safety;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Log;

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 安全模式持久化状态机（仅由模块 App 进程写入，SystemUI 通过 ContentProvider 读写）。
 * 综合「启动期未确认存活即退出」与「运行期 Hook 相关未捕获异常」两类信号维护崩溃队列，
 * 在 CRASH_WINDOW_MS 内累计达 CRASH_THRESHOLD 次即自动进入安全模式并停用全部 Hook。
 */
public final class SafetyStore {
    private static final String TAG = "HyperOpen_Safety";

    private static final Object LOCK = new Object();

    /** 是否处于安全模式（Hook 被强制停用，粘性，需用户手动退出） */
    public static final String KEY_SAFE_MODE       = "safety_safe_mode";
    /** Hook 总开关（用户手动开关） */
    public static final String KEY_HOOK_ENABLED    = "safety_hook_enabled";
    /** 连续崩溃时间戳队列（逗号分隔的 epoch ms） */
    public static final String KEY_CRASH_TIMES     = "safety_crash_times";
    /** 人类可读的崩溃日志（换行分隔） */
    public static final String KEY_CRASH_LOG       = "safety_crash_log";
    /** 本次 SystemUI 会话的启动时间 */
    public static final String KEY_SESSION_START   = "safety_session_start";
    /** 本次会话是否已上报存活确认 */
    public static final String KEY_SESSION_HEALTHY = "safety_session_healthy";
    /** 历史崩溃总次数 */
    public static final String KEY_TOTAL_CRASH     = "safety_total_crash";
    /** 本次会话是否已上报过崩溃，用于去重（避免同一次崩溃被哨兵和启动期检查重复计数） */
    public static final String KEY_SESSION_REPORTED = "safety_session_reported";
    /** 本次会话是否实际安装过 Hook；未安装 Hook 时的宿主重启不计入崩溃队列 */
    public static final String KEY_SESSION_HOOKED  = "safety_session_hooked";

    /** 实时 Hook 注入状态字段 */
    public static final String KEY_HOOK_INJECTED_TIME = "hook_injected_time";
    public static final String KEY_HOOK_INJECTED_PID  = "hook_injected_pid";
    public static final String KEY_HOOK_ACTIVE        = "hook_active";
    public static final String KEY_HOOK_METHOD_COUNT  = "hook_method_count";
    public static final String KEY_HOOK_SYSUI_VERSION = "hook_sysui_version";

    /** 连续崩溃阈值：连续 2 次即进入安全模式 */
    public static final int CRASH_THRESHOLD = 2;
    /** 连续崩溃判定窗口：5 分钟内的崩溃才算「连续」 */
    public static final long CRASH_WINDOW_MS = 5 * 60 * 1000L;
    /** 只有启动后 3 分钟内异常结束的会话，才算「启动期崩溃」 */
    public static final long SESSION_MAX_MS = 3 * 60 * 1000L;
    /** 存活确认延迟：SystemUI 启动 15 秒未崩溃即视为本次 Hook 安装成功 */
    public static final long HEARTBEAT_DELAY_MS = 15 * 1000L;

    private static final int CRASH_LOG_MAX = 12;

    private SafetyStore() {}

    // 对外状态机接口（由 SettingsProvider 在模块进程内调用）

    /**
     * SystemUI 启动时调用：检查上一次会话是否启动期异常退出并更新崩溃队列，返回本次是否允许安装 Hook。
     * 新会话默认标记为未装 Hook，待调用 markSessionHooked 后才纳入崩溃归因。
     */
    public static Bundle safetyCheck(Context ctx) {
        synchronized (LOCK) {
            SharedPreferences p = prefs(ctx);
            long now = System.currentTimeMillis();

            long prevStart = p.getLong(KEY_SESSION_START, 0L);
            boolean prevHealthy = p.getBoolean(KEY_SESSION_HEALTHY, true);
            boolean prevReported = p.getBoolean(KEY_SESSION_REPORTED, false);
            boolean prevHooked = p.getBoolean(KEY_SESSION_HOOKED, false);

            // 上一会话同时满足「已装 Hook」「未重复上报」「未确认存活」「处于启动窗口内」才算启动期崩溃
            boolean prematureExit = prevStart > 0L
                && prevHooked
                && !prevReported
                && !prevHealthy
                && (now - prevStart) <= SESSION_MAX_MS;

            List<Long> times = prune(p, now);
            int total = p.getInt(KEY_TOTAL_CRASH, 0);
            List<String> log = readLog(p);

            if (prematureExit) {
                times.add(now);
                total++;
                log.add(stamp(now) + "  [启动期异常退出] Hook 安装后 SystemUI 未确认存活即崩溃"
                    + "（存活时长 " + ((now - prevStart) / 1000L) + " 秒）");
                Log.e(TAG, "检测到启动期异常退出，崩溃队列 = " + times.size() + " 次");
            }

            boolean safeMode = p.getBoolean(KEY_SAFE_MODE, false);
            boolean hookEnabled = p.getBoolean(KEY_HOOK_ENABLED, true);
            boolean justTriggered = false;
            if (times.size() >= CRASH_THRESHOLD && !safeMode) {
                safeMode = true;
                justTriggered = true;
                log.add(stamp(now) + "  → 连续崩溃达阈值 " + CRASH_THRESHOLD + " 次，自动进入安全模式，全部 Hook 已停用");
                Log.e(TAG, "!!! 连续崩溃 " + times.size() + " 次，自动进入安全模式，停用 Hook !!!");
            }

            p.edit()
                .putLong(KEY_SESSION_START, now)
                .putBoolean(KEY_SESSION_HEALTHY, false)
                .putBoolean(KEY_SESSION_REPORTED, false)
                .putBoolean(KEY_SESSION_HOOKED, false)
                .putString(KEY_CRASH_TIMES, join(times))
                .putInt(KEY_TOTAL_CRASH, total)
                .putBoolean(KEY_SAFE_MODE, safeMode)
                .putString(KEY_CRASH_LOG, joinLog(log))
                .commit();

            applyWorldReadable(ctx);

            Bundle b = buildState(p, times, safeMode, total, log);
            b.putBoolean("allowed", !safeMode && hookEnabled);
            b.putBoolean("just_triggered", justTriggered);
            b.putBoolean("premature_exit", prematureExit);
            return b;
        }
    }

    /** 在实际安装 Hook 前将当前会话登记为 Hook 会话，纳入崩溃归因。 */
    public static Bundle markSessionHooked(Context ctx) {
        synchronized (LOCK) {
            SharedPreferences p = prefs(ctx);
            p.edit()
                .putBoolean(KEY_SESSION_HOOKED, true)
                .putBoolean(KEY_SESSION_HEALTHY, false)
                .putBoolean(KEY_SESSION_REPORTED, false)
                .commit();
            applyWorldReadable(ctx);
            Log.i(TAG, "本次 SystemUI 会话已登记为 Hook 会话");
            return getStateLocked(p);
        }
    }

    /** 更新 SystemUI 实时 Hook 注入状态（PID、活跃态与方法数等）。 */
    public static Bundle reportHookInjected(Context ctx, int pid, boolean active, int hookCount, String version) {
        synchronized (LOCK) {
            SharedPreferences p = prefs(ctx);
            long now = System.currentTimeMillis();
            p.edit()
                .putLong(KEY_HOOK_INJECTED_TIME, now)
                .putInt(KEY_HOOK_INJECTED_PID, pid)
                .putBoolean(KEY_HOOK_ACTIVE, active)
                .putInt(KEY_HOOK_METHOD_COUNT, hookCount)
                .putString(KEY_HOOK_SYSUI_VERSION, version != null ? version : "")
                .putBoolean(KEY_SESSION_HOOKED, true)
                .commit();
            applyWorldReadable(ctx);
            Log.i(TAG, "已更新 SystemUI Hook 实时注入状态: pid=" + pid + ", hooks=" + hookCount + ", active=" + active);
            return getStateLocked(p);
        }
    }

    /** 记录运行期崩溃哨兵上报的 Hook 相关异常。 */
    public static Bundle reportCrash(Context ctx, String reason) {
        synchronized (LOCK) {
            SharedPreferences p = prefs(ctx);
            long now = System.currentTimeMillis();

            List<Long> times = prune(p, now);
            times.add(now);
            int total = p.getInt(KEY_TOTAL_CRASH, 0) + 1;

            boolean safeMode = p.getBoolean(KEY_SAFE_MODE, false);
            boolean justTriggered = false;
            if (times.size() >= CRASH_THRESHOLD && !safeMode) {
                safeMode = true;
                justTriggered = true;
            }

            List<String> log = readLog(p);
            log.add(stamp(now) + "  [Hook 相关未捕获异常] " + (reason == null ? "未知崩溃" : reason));
            if (justTriggered) {
                log.add(stamp(now) + "  → 连续崩溃达阈值 " + CRASH_THRESHOLD + " 次，自动进入安全模式，全部 Hook 已停用");
                Log.e(TAG, "!!! 连续崩溃 " + times.size() + " 次，自动进入安全模式，停用 Hook !!!");
            }

            p.edit()
                .putString(KEY_CRASH_TIMES, join(times))
                .putInt(KEY_TOTAL_CRASH, total)
                .putBoolean(KEY_SAFE_MODE, safeMode)
                .putBoolean(KEY_SESSION_REPORTED, true)
                .putString(KEY_CRASH_LOG, joinLog(log))
                .commit();

            applyWorldReadable(ctx);

            Bundle b = buildState(p, times, safeMode, total, log);
            b.putBoolean("allowed", !safeMode && p.getBoolean(KEY_HOOK_ENABLED, true));
            b.putBoolean("just_triggered", justTriggered);
            b.putBoolean("premature_exit", false);
            return b;
        }
    }

    /** 收到存活心跳，标记本次会话 Hook 安装成功。 */
    public static Bundle heartbeat(Context ctx) {
        synchronized (LOCK) {
            SharedPreferences p = prefs(ctx);
            p.edit().putBoolean(KEY_SESSION_HEALTHY, true).commit();
            applyWorldReadable(ctx);
            Log.i(TAG, "已收到 SystemUI 存活确认，本次 Hook 安装判定为成功");
            return getStateLocked(p);
        }
    }

    /** 只读查询当前状态。 */
    public static Bundle getState(Context ctx) {
        synchronized (LOCK) {
            return getStateLocked(prefs(ctx));
        }
    }

    /** 退出安全模式：清除连续崩溃计数并重新启用 Hook。 */
    public static Bundle exitSafeMode(Context ctx) {
        synchronized (LOCK) {
            SharedPreferences p = prefs(ctx);
            long now = System.currentTimeMillis();
            List<String> log = readLog(p);
            log.add(stamp(now) + "  [手动操作] 用户退出安全模式，连续崩溃计数已清空，Hook 重新启用");

            p.edit()
                .putBoolean(KEY_SAFE_MODE, false)
                .putBoolean(KEY_HOOK_ENABLED, true)
                .putString(KEY_CRASH_TIMES, "")
                .putLong(KEY_SESSION_START, 0L)
                .putBoolean(KEY_SESSION_HEALTHY, true)
                .putBoolean(KEY_SESSION_REPORTED, false)
                .putBoolean(KEY_SESSION_HOOKED, false)
                .putString(KEY_CRASH_LOG, joinLog(log))
                .commit();

            applyWorldReadable(ctx);
            Log.i(TAG, "已退出安全模式");
            return getStateLocked(p);
        }
    }

    /** 仅清空崩溃记录与崩溃计数，不改变安全模式开关。 */
    public static Bundle clearCrash(Context ctx) {
        synchronized (LOCK) {
            SharedPreferences p = prefs(ctx);

            p.edit()
                .putString(KEY_CRASH_TIMES, "")
                .putInt(KEY_TOTAL_CRASH, 0)
                .putString(KEY_CRASH_LOG, "")
                .putLong(KEY_SESSION_START, 0L)
                .putBoolean(KEY_SESSION_HEALTHY, true)
                .putBoolean(KEY_SESSION_REPORTED, false)
                .putBoolean(KEY_SESSION_HOOKED, false)
                .commit();

            applyWorldReadable(ctx);
            Log.i(TAG, "崩溃记录与计数已清空");
            return getStateLocked(p);
        }
    }

    /** 设置 Hook 总开关；关闭时不清空计数，开启时若处于安全模式则先退出安全模式。 */
    public static Bundle setHookEnabled(Context ctx, boolean enabled) {
        synchronized (LOCK) {
            SharedPreferences p = prefs(ctx);
            SharedPreferences.Editor e = p.edit().putBoolean(KEY_HOOK_ENABLED, enabled);
            if (enabled) {
                e.putBoolean(KEY_SAFE_MODE, false)
                 .putString(KEY_CRASH_TIMES, "")
                 .putLong(KEY_SESSION_START, 0L)
                 .putBoolean(KEY_SESSION_HEALTHY, true)
                 .putBoolean(KEY_SESSION_REPORTED, false)
                 .putBoolean(KEY_SESSION_HOOKED, false);
            }
            e.commit();
            applyWorldReadable(ctx);
            Log.i(TAG, "Hook 总开关已设置为: " + enabled);
            try {
                android.content.Intent notify = new android.content.Intent(HyperOpenConfig.ACTION_CONFIG_CHANGED);
                notify.setPackage("com.android.systemui");
                ctx.sendBroadcast(notify);
            } catch (Throwable ignored) {}
            return getStateLocked(p);
        }
    }

    // 内部实现

    private static SharedPreferences prefs(Context ctx) {
        // 存放在 DE（设备加密）存储中，保证 Direct Boot 锁定期也可读取
        return io.github.qmryqmm.hyperopen.util.DePrefs.get(ctx, HyperOpenConfig.PREF_NAME);
    }

    private static Bundle getStateLocked(SharedPreferences p) {
        long now = System.currentTimeMillis();
        List<Long> times = prune(p, now);
        boolean safeMode = p.getBoolean(KEY_SAFE_MODE, false);
        int total = p.getInt(KEY_TOTAL_CRASH, 0);
        List<String> log = readLog(p);

        Bundle b = buildState(p, times, safeMode, total, log);
        b.putBoolean("allowed", !safeMode && p.getBoolean(KEY_HOOK_ENABLED, true));
        b.putBoolean("just_triggered", false);
        b.putBoolean("premature_exit", false);
        return b;
    }

    private static Bundle buildState(SharedPreferences p, List<Long> times,
                                     boolean safeMode, int total, List<String> log) {
        Bundle b = new Bundle();
        b.putBoolean("safe_mode", safeMode);
        b.putBoolean("hook_enabled", p.getBoolean(KEY_HOOK_ENABLED, true));
        b.putInt("crash_count", times.size());
        b.putInt("total_crash", total);
        b.putInt("threshold", CRASH_THRESHOLD);
        b.putLong("window_ms", CRASH_WINDOW_MS);
        b.putLong("last_crash_ts", times.isEmpty() ? 0L : times.get(times.size() - 1));
        b.putString("crash_log", joinLog(log));
        b.putBoolean("session_healthy", p.getBoolean(KEY_SESSION_HEALTHY, true));
        b.putLong(KEY_HOOK_INJECTED_TIME, p.getLong(KEY_HOOK_INJECTED_TIME, 0L));
        b.putInt(KEY_HOOK_INJECTED_PID, p.getInt(KEY_HOOK_INJECTED_PID, 0));
        b.putBoolean(KEY_HOOK_ACTIVE, p.getBoolean(KEY_HOOK_ACTIVE, false));
        b.putInt(KEY_HOOK_METHOD_COUNT, p.getInt(KEY_HOOK_METHOD_COUNT, 0));
        b.putString(KEY_HOOK_SYSUI_VERSION, p.getString(KEY_HOOK_SYSUI_VERSION, ""));
        return b;
    }

    private static List<Long> prune(SharedPreferences p, long now) {
        List<Long> out = new ArrayList<>();
        for (Long t : parseLongs(p.getString(KEY_CRASH_TIMES, ""))) {
            if (now - t <= CRASH_WINDOW_MS) {
                out.add(t);
            }
        }
        return out;
    }

    private static List<Long> parseLongs(String s) {
        List<Long> out = new ArrayList<>();
        if (s == null || s.isEmpty()) {
            return out;
        }
        for (String part : s.split(",")) {
            String t = part.trim();
            if (t.isEmpty()) continue;
            try {
                out.add(Long.parseLong(t));
            } catch (Throwable ignored) {}
        }
        return out;
    }

    private static String join(List<Long> times) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < times.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(times.get(i));
        }
        return sb.toString();
    }

    private static List<String> readLog(SharedPreferences p) {
        List<String> out = new ArrayList<>();
        String raw = p.getString(KEY_CRASH_LOG, "");
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        for (String line : raw.split("\n")) {
            if (!line.trim().isEmpty()) {
                out.add(line);
            }
        }
        return out;
    }

    private static String joinLog(List<String> log) {
        while (log.size() > CRASH_LOG_MAX) {
            log.remove(0);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < log.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(log.get(i));
        }
        return sb.toString();
    }

    private static String stamp(long ts) {
        return new SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(new Date(ts));
    }

    /** 同步设置 DE prefs 目录与文件为全局可读，作为 XSharedPreferences 兜底前提。 */
    static void applyWorldReadable(Context ctx) {
        io.github.qmryqmm.hyperopen.util.DePrefs.applyWorldReadable(ctx, HyperOpenConfig.PREF_NAME);
    }
}
