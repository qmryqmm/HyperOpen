package io.github.qmryqmm.hyperopen.hook;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Animatable2;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.View;

import java.lang.ref.WeakReference;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;
import io.github.qmryqmm.hyperopen.util.FodIconStore;
import io.github.qmryqmm.hyperopen.util.GifFrameDecoder;

/**
 * SystemUI 自定义指纹图标 Hook（息屏 AOD 与亮屏锁屏独立槽位）：
 * - 在 MiuiGxzwAnimationView#onDraw 中接管绘制，保留原生 800ms 渐显与 mGxzwIconYOffset 布局计算；
 * - 独立单线程后台解码静态图/GIF/动态 WebP，绝不阻塞主线程或动画线程；
 * - 对息屏 AOD 动图严格管理有限超时 DRAW_WAKE_LOCK + PARTIAL_WAKE_LOCK，隐藏/按压/熄屏/卸载立即释放。
 */
public final class FodIconHook {
    private static final String TAG = "HyperOpen_FodIcon";

    private static final int SLOT_NONE = 0;
    private static final int SLOT_AOD = 1;
    private static final int SLOT_LOCK = 2;

    private static final int KIND_STATIC = 1;
    private static final int KIND_GIF = 2;
    private static final int KIND_ANIM_WEBP = 3;

    /** 与 PowerManager.DRAW_WAKE_LOCK (128) 及 PARTIAL_WAKE_LOCK (1) 保持一致 */
    private static final int DRAW_WAKE_LOCK_FLAG = 128;
    private static final int PARTIAL_WAKE_LOCK_FLAG = PowerManager.PARTIAL_WAKE_LOCK;
    private static final long LOOP_LEASE_MS = 6000L;
    private static final long LOOP_RENEW_INTERVAL_MS = 3000L;
    private static final long FINAL_FRAME_HOLD_MS = 300L;
    private static final long PLAY_ONCE_MIN_LOCK_MS = 3000L;
    private static final long PLAY_ONCE_MAX_LOCK_MS = 15000L;

    private static volatile boolean active = false;
    private static volatile ClassLoader hostClassLoader;
    private static volatile Class<?> gxzwUtilsClass;
    private static volatile Context appContext;

    private static volatile WeakReference<View> animInternalRef = new WeakReference<>(null);
    private static volatile WeakReference<View> animationViewRef = new WeakReference<>(null);
    private static volatile Handler animHandler;

    private static final ExecutorService DECODER_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "HyperOpen-FodIconDecoder");
        t.setDaemon(true);
        return t;
    });

    /** 防止异步解码结果乱序覆盖较新的配置 */
    private static final AtomicInteger aodLoadGen = new AtomicInteger(0);
    private static final AtomicInteger lockLoadGen = new AtomicInteger(0);

    private static volatile SlotMedia aodMedia;
    private static volatile SlotMedia lockMedia;
    private static volatile String aodRequestedSig = "";
    private static volatile String lockRequestedSig = "";

    // 播放状态（仅在 animHandler 线程读写）
    private static int playingSlot = SLOT_NONE;
    private static boolean playingActive = false;
    private static int currentFrameIndex = 0;
    private static boolean finishedOnce = false;
    private static boolean lastVisibleState = false;
    private static long lastLeaseRenewUptimeMs = 0L;
    private static AnimatedImageDrawable runningWebpDrawable;
    private static int currentDrawableSlot = SLOT_NONE;
    private static int lastBoundSlot = SLOT_NONE;

    // 绘图复用对象（仅在 MiuiGxzwAnimationView#onDraw 线程使用）
    private static final Paint DRAW_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final Paint CIRCLE_MASK_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint CIRCLE_SRC_IN_LAYER_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    static {
        CIRCLE_MASK_PAINT.setColor(Color.WHITE);
        CIRCLE_SRC_IN_LAYER_PAINT.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
    }
    private static final Rect SRC_RECT = new Rect();
    private static final RectF DST_RECT = new RectF();
    private static final Path CLIP_PATH = new Path();
    private static final Matrix OVERLAY_MATRIX = new Matrix();

    // 唤醒锁（通过 WAKELOCK_LOCK 保护，支持卸载时跨线程安全释放）
    private static final Object WAKELOCK_LOCK = new Object();
    private static PowerManager.WakeLock drawWakeLock;
    private static PowerManager.WakeLock partialWakeLock;
    private static volatile boolean wakeLocksHeld = false;

    private static final Runnable FRAME_TICK = new Runnable() {
        @Override
        public void run() {
            onFrameTick();
        }
    };

    private static final Runnable RELEASE_LOCK_TASK = new Runnable() {
        @Override
        public void run() {
            releaseWakeLocks();
        }
    };

    private static final class SlotMedia {
        final String signature;
        final int kind;
        final Bitmap staticBitmap;
        final GifFrameDecoder.DecodedGif gif;
        final AnimatedImageDrawable animatedWebp;
        final int intrinsicWidth;
        final int intrinsicHeight;

        SlotMedia(
                String signature,
                int kind,
                Bitmap staticBitmap,
                GifFrameDecoder.DecodedGif gif,
                AnimatedImageDrawable animatedWebp,
                int intrinsicWidth,
                int intrinsicHeight
        ) {
            this.signature = signature;
            this.kind = kind;
            this.staticBitmap = staticBitmap;
            this.gif = gif;
            this.animatedWebp = animatedWebp;
            this.intrinsicWidth = intrinsicWidth;
            this.intrinsicHeight = intrinsicHeight;
        }

        boolean isAnimated() {
            return (kind == KIND_GIF && gif != null && gif.frames != null && gif.frames.length > 1)
                    || (kind == KIND_ANIM_WEBP && animatedWebp != null);
        }

        void releaseResources() {
            if (staticBitmap != null && !staticBitmap.isRecycled()) {
                staticBitmap.recycle();
            }
            if (gif != null) {
                gif.recycleAll();
            }
            if (animatedWebp != null) {
                try {
                    animatedWebp.stop();
                    animatedWebp.setCallback(null);
                    animatedWebp.clearAnimationCallbacks();
                } catch (Throwable ignored) {}
            }
        }
    }

    private FodIconHook() {}

    /** 在 SystemUI 进程安装自定义指纹图标相关 Hook，所有句柄交由 HyperOpenHook 统一卸载管理。 */
    public static void hook(final ClassLoader cl) {
        if (cl == null) {
            return;
        }
        hostClassLoader = cl;
        gxzwUtilsClass = null;
        active = true;

        try {
            Class<?> animInternalClass = XposedHelpers.findClass(
                    "com.miui.keyguard.biometrics.fod.MiuiGxzwAnimView$MiuiGxzwAnimViewInternal", cl
            );

            // 构造函数：绑定实例与动画线程 Handler
            HyperOpenHook.record(XposedBridge.hookAllConstructors(animInternalClass, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!active || !(param.thisObject instanceof View)) return;
                    bindAnimInternal((View) param.thisObject);
                }
            }));

            // drawFingerprintIcon(boolean)：同步槽位状态与重绘/播放
            HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                    animInternalClass, "drawFingerprintIcon", boolean.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!active || !(param.thisObject instanceof View)) return;
                            View internal = (View) param.thisObject;
                            ensureBound(internal);
                            syncPlaybackState(internal, false, "drawFingerprintIcon");
                        }
                    }
            ));

            // updateDozingIconAnim()：息屏渐显时起播 AOD 动图
            HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                    animInternalClass, "updateDozingIconAnim", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!active || !(param.thisObject instanceof View)) return;
                            View internal = (View) param.thisObject;
                            ensureBound(internal);
                            syncPlaybackState(internal, true, "updateDozingIconAnim");
                        }
                    }
            ));

            // startAnim(MiuiGxzwAnimArgs)：按压识别/失败动画开始时立刻停播并释放唤醒锁，保留当前帧作底图
            try {
                Class<?> argsClass = XposedHelpers.findClass(
                        "com.miui.keyguard.biometrics.fod.MiuiGxzwAnimManager$MiuiGxzwAnimArgs", cl
                );
                HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                        animInternalClass, "startAnim", argsClass, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                if (!active) return;
                                stopPlaybackKeepFrame("startAnim");
                            }
                        }
                ));
            } catch (Throwable t) {
                Log.w(TAG, "Hook startAnim 失败: " + t.getMessage());
            }

            // setAlpha(float)：息屏 5 秒隐藏 / 口袋模式立即停播释锁，重新亮出时从第 0 帧起播
            HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                    animInternalClass, "setAlpha", float.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!active || !(param.thisObject instanceof View)) return;
                            View internal = (View) param.thisObject;
                            ensureBound(internal);
                            float alpha = param.args.length > 0 && param.args[0] instanceof Float
                                    ? (Float) param.args[0]
                                    : internal.getAlpha();
                            if (alpha <= 0.01f) {
                                lastVisibleState = false;
                                stopPlaybackAndRelease("setAlpha_hide");
                            } else if (alpha >= 0.99f) {
                                boolean wasHidden = !lastVisibleState;
                                lastVisibleState = true;
                                syncPlaybackState(internal, wasHidden, "setAlpha_show");
                            }
                        }
                    }
            ));

            // removeAnimView()：移除动画窗口前立即停播释锁
            HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                    animInternalClass, "removeAnimView", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!active) return;
                            lastVisibleState = false;
                            stopPlaybackAndRelease("removeAnimView");
                        }
                    }
            ));

            // onDisplayChanged(int)：熄屏状态 (STATE_OFF = 1) 立即停播释锁
            HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                    animInternalClass, "onDisplayChanged", int.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!active || !(param.thisObject instanceof View)) return;
                            View internal = (View) param.thisObject;
                            Integer state = SystemUiCompat.readIntFieldCompat(internal, "mDisplayState");
                            if (state != null && state == Display.STATE_OFF) {
                                lastVisibleState = false;
                                stopPlaybackAndRelease("display_off");
                            }
                        }
                    }
            ));

            Log.i(TAG, "已安装 MiuiGxzwAnimViewInternal 生命周期 Hook");
        } catch (Throwable t) {
            Log.e(TAG, "Hook MiuiGxzwAnimViewInternal 失败", t);
        }

        // dismissGxzwIconView(boolean)：精准监听隐藏/恢复，不全局 Hook View#setVisibility
        try {
            Class<?> iconViewClass = XposedHelpers.findClass(
                    "com.miui.keyguard.biometrics.fod.MiuiGxzwIconView", cl
            );
            HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                    iconViewClass, "dismissGxzwIconView", boolean.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!active) return;
                            final boolean dismiss = param.args.length > 0 && Boolean.TRUE.equals(param.args[0]);
                            postToAnimHandler(() -> {
                                if (!active) return;
                                if (dismiss) {
                                    lastVisibleState = false;
                                    stopPlaybackAndRelease("dismissGxzwIconView");
                                } else {
                                    View internal = animInternalRef.get();
                                    if (internal != null) {
                                        syncPlaybackState(internal, true, "restoreGxzwIconView");
                                    }
                                }
                            });
                        }
                    }
            ));
        } catch (Throwable t) {
            Log.w(TAG, "Hook MiuiGxzwIconView#dismissGxzwIconView 失败: " + t.getMessage());
        }

        // GxzwWindowFrameLayout#onDetachedFromWindow()：仅对已绑定的动画容器实例触发清理
        try {
            Class<?> winLayoutClass = XposedHelpers.findClass(
                    "com.miui.keyguard.biometrics.fod.GxzwWindowFrameLayout", cl
            );
            HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                    winLayoutClass, "onDetachedFromWindow", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!active) return;
                            View bound = animInternalRef.get();
                            if (bound != null && param.thisObject == bound) {
                                lastVisibleState = false;
                                stopPlaybackAndRelease("detached");
                            }
                        }
                    }
            ));
        } catch (Throwable t) {
            Log.w(TAG, "Hook GxzwWindowFrameLayout#onDetachedFromWindow 失败: " + t.getMessage());
        }

        // MiuiGxzwAnimationView：绘制接管与表面清空停播
        try {
            Class<?> animViewClass = XposedHelpers.findClass(
                    "com.miui.keyguard.biometrics.fod.MiuiGxzwAnimationView", cl
            );
            HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                    animViewClass, "clearAnimationSurface", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!active) return;
                            stopPlaybackAndRelease("clearAnimationSurface");
                        }
                    }
            ));
            HyperOpenHook.record(XposedHelpers.findAndHookMethod(
                    animViewClass, "onDraw", Canvas.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!active || param.args.length == 0 || !(param.args[0] instanceof Canvas)) {
                                return;
                            }
                            if (!(param.thisObject instanceof View)) {
                                return;
                            }
                            if (handleOnDraw((View) param.thisObject, (Canvas) param.args[0])) {
                                param.setResult(null);
                            }
                        }
                    }
            ));
            Log.i(TAG, "已安装 MiuiGxzwAnimationView 绘制接管 Hook");
        } catch (Throwable t) {
            Log.e(TAG, "Hook MiuiGxzwAnimationView 失败", t);
        }
    }

    /** Hook 安装后回溯绑定已创建的 MiuiGxzwAnimViewInternal 单例，并预加载自定义资产。 */
    public static void attachExistingAnimView(final ClassLoader cl) {
        if (!active || cl == null) return;
        try {
            Class<?> factoryClass = XposedHelpers.findClass(
                    "com.miui.keyguard.biometrics.fod.MiuiFingerPrintFactory", cl
            );
            Object mgr = XposedHelpers.callStaticMethod(factoryClass, "getFingerPrintManager");
            if (mgr == null) return;
            Object iconView = SystemUiCompat.tryGetField(mgr, "mMiuiGxzwIconView");
            if (iconView instanceof View) {
                ensureContext(((View) iconView).getContext());
            }
            Object animViewWrapper = iconView != null ? SystemUiCompat.tryGetField(iconView, "mMiuiGxzwAnimView") : null;
            Object animInternal = animViewWrapper != null
                    ? SystemUiCompat.tryGetField(animViewWrapper, "mMiuiGxzwAnimView")
                    : null;
            if (animInternal instanceof View) {
                bindAnimInternal((View) animInternal);
            }
            Context ctx = appContext;
            if (ctx != null) {
                onConfigUpdated(ctx, HyperOpenConfig.getCached());
            }
        } catch (Throwable t) {
            Log.d(TAG, "回溯绑定已有 MiuiGxzwAnimViewInternal 跳过或未就绪: " + t.getMessage());
        }
    }

    /** 配置热重载通知：仅在资产/裁切/帧率上限变更时后台重载，参数修改立即重绘。 */
    public static void onConfigUpdated(Context ctx, HyperOpenConfig cfg) {
        if (!active || cfg == null) return;
        if (ctx != null) {
            ensureContext(ctx);
        }
        Context resolved = appContext;
        if (resolved != null) {
            scheduleLoadIfNeeded(resolved, SLOT_AOD, cfg);
            scheduleLoadIfNeeded(resolved, SLOT_LOCK, cfg);
        }
        postToAnimHandler(() -> {
            if (!active) return;
            View internal = animInternalRef.get();
            if (internal != null) {
                syncPlaybackState(internal, true, "config_updated");
            }
            invalidateAnimationView();
        });
    }

    /** 安全模式停用与卸载清理：停止所有调度、释放双锁、回收缓存位图并还原原生绘制。 */
    public static void uninstall() {
        active = false;
        aodLoadGen.incrementAndGet();
        lockLoadGen.incrementAndGet();
        aodRequestedSig = "";
        lockRequestedSig = "";

        final Handler h = animHandler;
        if (h != null) {
            try {
                h.removeCallbacks(FRAME_TICK);
                h.removeCallbacks(RELEASE_LOCK_TASK);
                h.post(() -> {
                    stopWebpDrawableLocked();
                    playingActive = false;
                    playingSlot = SLOT_NONE;
                    currentFrameIndex = 0;
                    finishedOnce = false;
                    lastVisibleState = false;
                    releaseAndClearMedia();
                    releaseWakeLocks();
                    invalidateAnimationView();
                });
            } catch (Throwable ignored) {}
        } else {
            releaseAndClearMedia();
        }
        releaseWakeLocks();
        animInternalRef = new WeakReference<>(null);
        animationViewRef = new WeakReference<>(null);
        animHandler = null;
        gxzwUtilsClass = null;
        hostClassLoader = null;
        appContext = null;
    }

    private static void bindAnimInternal(View internal) {
        ensureContext(internal.getContext());
        animInternalRef = new WeakReference<>(internal);
        Object animViewObj = SystemUiCompat.tryGetField(internal, "mMiuiGxzwAnimationView");
        if (animViewObj instanceof View) {
            animationViewRef = new WeakReference<>((View) animViewObj);
        }
        Object handlerObj = SystemUiCompat.tryGetField(internal, "mMainHandler");
        if (handlerObj instanceof Handler) {
            animHandler = (Handler) handlerObj;
        }
        Context ctx = appContext;
        if (ctx != null) {
            HyperOpenConfig cfg = HyperOpenConfig.getCached();
            scheduleLoadIfNeeded(ctx, SLOT_AOD, cfg);
            scheduleLoadIfNeeded(ctx, SLOT_LOCK, cfg);
        }
    }

    private static void ensureBound(View internal) {
        if (animInternalRef.get() != internal || animHandler == null || animationViewRef.get() == null) {
            bindAnimInternal(internal);
        }
    }

    private static void ensureContext(Context ctx) {
        if (ctx == null) return;
        if (appContext == null) {
            Context app = null;
            try {
                app = ctx.getApplicationContext();
            } catch (Throwable ignored) {}
            appContext = app != null ? app : ctx;
        }
    }

    private static void postToAnimHandler(Runnable task) {
        Handler h = animHandler;
        if (h == null) {
            return;
        }
        if (Looper.myLooper() == h.getLooper()) {
            task.run();
        } else {
            h.post(task);
        }
    }

    private static void invalidateAnimationView() {
        View av = animationViewRef.get();
        if (av != null) {
            try {
                av.invalidate();
            } catch (Throwable ignored) {}
        }
    }

    private static int resolveActiveSlot(View internal) {
        if (internal == null) {
            return SLOT_NONE;
        }
        try {
            Object mgr = SystemUiCompat.tryGetField(internal, "mMiuiGxzwAnimManager");
            if (mgr != null) {
                Object enrolling = SystemUiCompat.tryGetField(mgr, "mEnrolling");
                if (Boolean.TRUE.equals(enrolling)) {
                    return SLOT_NONE;
                }
            }
            boolean keyguardAuthen = Boolean.TRUE.equals(SystemUiCompat.tryGetField(internal, "mKeyguardAuthen"));
            boolean bouncer = Boolean.TRUE.equals(SystemUiCompat.tryGetField(internal, "mBouncer"));
            if (!keyguardAuthen && !bouncer) {
                return SLOT_NONE;
            }
            boolean dozing = Boolean.TRUE.equals(SystemUiCompat.tryGetField(internal, "mDozing"));
            return dozing ? SLOT_AOD : SLOT_LOCK;
        } catch (Throwable t) {
            return SLOT_NONE;
        }
    }

    private static boolean isSlotEnabled(HyperOpenConfig cfg, int slot) {
        if (cfg == null) return false;
        if (slot == SLOT_AOD) {
            return cfg.fodIconAodEnabled && FodIconStore.isValidAssetId(cfg.fodIconAodAssetId);
        }
        if (slot == SLOT_LOCK) {
            return cfg.fodIconLockEnabled && FodIconStore.isValidAssetId(cfg.fodIconLockAssetId);
        }
        return false;
    }

    private static String buildSlotSignature(HyperOpenConfig cfg, int slot) {
        if (!isSlotEnabled(cfg, slot)) {
            return "";
        }
        if (slot == SLOT_AOD) {
            return cfg.fodIconAodAssetId + "|" + cfg.fodIconAodGifMaxFps + "|" + cfg.fodIconAodIsAnimated;
        }
        return cfg.fodIconLockAssetId + "|" + cfg.fodIconLockGifMaxFps + "|" + cfg.fodIconLockIsAnimated;
    }

    private static SlotMedia getSlotMedia(int slot) {
        if (slot == SLOT_AOD) return aodMedia;
        if (slot == SLOT_LOCK) return lockMedia;
        return null;
    }

    private static void scheduleLoadIfNeeded(final Context ctx, final int slot, final HyperOpenConfig cfg) {
        if (ctx == null || cfg == null || (slot != SLOT_AOD && slot != SLOT_LOCK)) {
            return;
        }
        final String sig = buildSlotSignature(cfg, slot);
        if (sig.isEmpty()) {
            // 关闭或清空槽位：立即丢弃请求并释放对应缓存
            if (slot == SLOT_AOD) {
                aodLoadGen.incrementAndGet();
                aodRequestedSig = "";
            } else {
                lockLoadGen.incrementAndGet();
                lockRequestedSig = "";
            }
            postToAnimHandler(() -> swapSlotMedia(slot, null));
            return;
        }

        String currentReq = slot == SLOT_AOD ? aodRequestedSig : lockRequestedSig;
        SlotMedia existing = getSlotMedia(slot);
        if (sig.equals(currentReq) && existing != null && sig.equals(existing.signature)) {
            return;
        }
        if (sig.equals(currentReq)) {
            return;
        }

        final int gen;
        if (slot == SLOT_AOD) {
            aodRequestedSig = sig;
            gen = aodLoadGen.incrementAndGet();
        } else {
            lockRequestedSig = sig;
            gen = lockLoadGen.incrementAndGet();
        }

        final String assetId = slot == SLOT_AOD ? cfg.fodIconAodAssetId : cfg.fodIconLockAssetId;
        final boolean circleCrop = (slot == SLOT_AOD ? cfg.fodIconAodCropShape : cfg.fodIconLockCropShape)
                == HyperOpenConfig.FOD_ICON_CROP_CIRCLE;
        final int maxFps = slot == SLOT_AOD ? cfg.fodIconAodGifMaxFps : cfg.fodIconLockGifMaxFps;
        final boolean isAnimatedHint = slot == SLOT_AOD ? cfg.fodIconAodIsAnimated : cfg.fodIconLockIsAnimated;

        DECODER_EXECUTOR.execute(() -> {
            if (!active) return;
            SlotMedia decoded = decodeMedia(ctx, assetId, sig, circleCrop, maxFps, isAnimatedHint);
            boolean stillLatest = active && (slot == SLOT_AOD
                    ? aodLoadGen.get() == gen
                    : lockLoadGen.get() == gen);
            if (!stillLatest) {
                if (decoded != null) {
                    decoded.releaseResources();
                }
                return;
            }
            Handler h = animHandler;
            if (h != null) {
                h.post(() -> {
                    boolean validNow = active && (slot == SLOT_AOD
                            ? aodLoadGen.get() == gen
                            : lockLoadGen.get() == gen);
                    if (!validNow) {
                        if (decoded != null) {
                            decoded.releaseResources();
                        }
                        return;
                    }
                    swapSlotMedia(slot, decoded);
                    View internal = animInternalRef.get();
                    if (internal != null) {
                        syncPlaybackState(internal, true, "media_loaded");
                    }
                    invalidateAnimationView();
                });
            } else {
                // 动画线程尚未创建时先暂存，待绑定时自动生效
                SlotMedia old = slot == SLOT_AOD ? aodMedia : lockMedia;
                if (slot == SLOT_AOD) {
                    aodMedia = decoded;
                } else {
                    lockMedia = decoded;
                }
                if (old != null && old != decoded) {
                    old.releaseResources();
                }
            }
        });
    }

    private static SlotMedia decodeMedia(
            Context ctx,
            String assetId,
            String sig,
            boolean circleCrop,
            int maxFps,
            boolean isAnimatedHint
    ) {
        byte[] bytes = FodIconStore.readAssetBytesForSystemUi(ctx, assetId);
        if (bytes == null || bytes.length == 0) {
            return null;
        }
        try {
            // 1. GIF 动图
            if (GifFrameDecoder.isGif(bytes)) {
                GifFrameDecoder.DecodedGif gif = GifFrameDecoder.decodeBitmaps(
                        bytes,
                        FodIconStore.MAX_ANIMATED_DIM,
                        FodIconStore.MAX_GIF_FRAMES,
                        maxFps,
                        false
                );
                if (gif != null && gif.frames != null && gif.frames.length > 0) {
                    return new SlotMedia(sig, KIND_GIF, null, gif, null, gif.width, gif.height);
                }
            }

            // 2. 动态 WebP（minSdk = 29，直接使用 ImageDecoder）
            if (isAnimatedHint && GifFrameDecoder.isAnimatedWebp(bytes)) {
                android.graphics.ImageDecoder.Source src = android.graphics.ImageDecoder.createSource(bytes);
                Drawable d = android.graphics.ImageDecoder.decodeDrawable(src, (decoder, info, source) -> {
                    int w = info.getSize().getWidth();
                    int h = info.getSize().getHeight();
                    int maxEdge = Math.max(w, h);
                    if (maxEdge > FodIconStore.MAX_ANIMATED_DIM && w > 0 && h > 0) {
                        float ratio = (float) FodIconStore.MAX_ANIMATED_DIM / (float) maxEdge;
                        decoder.setTargetSize(
                                Math.max(1, Math.round(w * ratio)),
                                Math.max(1, Math.round(h * ratio))
                        );
                    }
                });
                if (d instanceof AnimatedImageDrawable) {
                    AnimatedImageDrawable aid = (AnimatedImageDrawable) d;
                    int w = Math.max(1, aid.getIntrinsicWidth());
                    int h = Math.max(1, aid.getIntrinsicHeight());
                    return new SlotMedia(sig, KIND_ANIM_WEBP, null, null, aid, w, h);
                }
            }

            // 3. 静态图片兜底解码
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            if (bmp == null) {
                return null;
            }
            Bitmap processed = bmp;
            int maxEdge = Math.max(processed.getWidth(), processed.getHeight());
            if (maxEdge > FodIconStore.MAX_STATIC_DIM) {
                float ratio = (float) FodIconStore.MAX_STATIC_DIM / (float) maxEdge;
                Bitmap scaled = Bitmap.createScaledBitmap(
                        processed,
                        Math.max(1, Math.round(processed.getWidth() * ratio)),
                        Math.max(1, Math.round(processed.getHeight() * ratio)),
                        true
                );
                if (scaled != processed) {
                    processed.recycle();
                    processed = scaled;
                }
            }
            return new SlotMedia(
                    sig, KIND_STATIC, processed, null, null,
                    processed.getWidth(), processed.getHeight()
            );
        } catch (Throwable t) {
            Log.w(TAG, "解码自定义指纹图标失败: " + assetId, t);
            return null;
        }
    }

    /** 必须在 animHandler 线程调用：先切换引用，再安全回收旧位图资源。 */
    private static void swapSlotMedia(int slot, SlotMedia newMedia) {
        SlotMedia old = slot == SLOT_AOD ? aodMedia : lockMedia;
        if (slot == SLOT_AOD) {
            aodMedia = newMedia;
        } else {
            lockMedia = newMedia;
        }
        if (playingSlot == slot || currentDrawableSlot == slot) {
            stopWebpDrawableLocked();
            Handler h = animHandler;
            if (h != null) {
                h.removeCallbacks(FRAME_TICK);
                h.removeCallbacks(RELEASE_LOCK_TASK);
            }
            playingActive = false;
            currentFrameIndex = 0;
            finishedOnce = false;
            if (slot == SLOT_AOD) {
                releaseWakeLocks();
            }
        }
        if (old != null && old != newMedia) {
            old.releaseResources();
        }
    }

    private static void releaseAndClearMedia() {
        SlotMedia oldAod = aodMedia;
        SlotMedia oldLock = lockMedia;
        aodMedia = null;
        lockMedia = null;
        if (oldAod != null) {
            oldAod.releaseResources();
        }
        if (oldLock != null) {
            oldLock.releaseResources();
        }
    }

    private static boolean canRunAodAnimation(View internal) {
        if (!active || internal == null) {
            return false;
        }
        boolean dozing = Boolean.TRUE.equals(SystemUiCompat.tryGetField(internal, "mDozing"));
        boolean showing = Boolean.TRUE.equals(SystemUiCompat.tryGetField(internal, "mShowing"));
        boolean transparent = Boolean.TRUE.equals(SystemUiCompat.tryGetField(internal, "mGxzwTransparent"));
        Integer displayState = SystemUiCompat.readIntFieldCompat(internal, "mDisplayState");
        if (!dozing || !showing || transparent) {
            return false;
        }
        if (displayState != null && displayState == Display.STATE_OFF) {
            return false;
        }
        if (!internal.isAttachedToWindow() || internal.getVisibility() != View.VISIBLE || internal.getAlpha() <= 0.01f) {
            return false;
        }
        View av = animationViewRef.get();
        if (av != null && Boolean.TRUE.equals(SystemUiCompat.tryGetField(av, "mDrawGxzwAnimation"))) {
            return false;
        }
        return true;
    }

    private static boolean canRunLockAnimation(View internal) {
        if (!active || internal == null) {
            return false;
        }
        boolean dozing = Boolean.TRUE.equals(SystemUiCompat.tryGetField(internal, "mDozing"));
        boolean showing = Boolean.TRUE.equals(SystemUiCompat.tryGetField(internal, "mShowing"));
        boolean transparent = Boolean.TRUE.equals(SystemUiCompat.tryGetField(internal, "mGxzwTransparent"));
        if (dozing || !showing || transparent) {
            return false;
        }
        if (!internal.isAttachedToWindow() || internal.getVisibility() != View.VISIBLE || internal.getAlpha() <= 0.01f) {
            return false;
        }
        View av = animationViewRef.get();
        if (av != null && Boolean.TRUE.equals(SystemUiCompat.tryGetField(av, "mDrawGxzwAnimation"))) {
            return false;
        }
        return true;
    }

    private static void syncPlaybackState(View internal, boolean forceRestart, String reason) {
        if (!active || internal == null) {
            return;
        }
        Handler h = animHandler;
        if (h != null && Looper.myLooper() != h.getLooper()) {
            h.post(() -> syncPlaybackState(internal, forceRestart, reason));
            return;
        }

        HyperOpenConfig cfg = HyperOpenConfig.getCached();
        int slot = resolveActiveSlot(internal);
        if (slot == SLOT_NONE || !isSlotEnabled(cfg, slot)) {
            stopPlaybackAndRelease("slot_disabled_" + reason);
            lastBoundSlot = slot;
            invalidateAnimationView();
            return;
        }

        if (appContext != null) {
            scheduleLoadIfNeeded(appContext, slot, cfg);
        }

        SlotMedia media = getSlotMedia(slot);
        if (media == null) {
            stopPlaybackAndRelease("media_missing_" + reason);
            lastBoundSlot = slot;
            invalidateAnimationView();
            return;
        }

        // 切离 AOD 时无条件释放残留唤醒锁
        if (slot != SLOT_AOD) {
            releaseWakeLocks();
        }

        boolean slotChanged = (slot != lastBoundSlot);
        lastBoundSlot = slot;

        if (!media.isAnimated()) {
            stopPlaybackKeepFrame("static_" + reason);
            currentFrameIndex = 0;
            finishedOnce = false;
            playingSlot = slot;
            invalidateAnimationView();
            return;
        }

        boolean canPlay = slot == SLOT_AOD ? canRunAodAnimation(internal) : canRunLockAnimation(internal);
        if (!canPlay) {
            stopPlaybackAndRelease("not_visible_" + reason);
            return;
        }

        boolean restart = forceRestart || slotChanged || playingSlot != slot;
        if (!restart && (playingActive || finishedOnce)) {
            return;
        }

        startAnimatedPlayback(internal, slot, media, cfg);
    }

    private static void startAnimatedPlayback(View internal, int slot, SlotMedia media, HyperOpenConfig cfg) {
        Handler h = animHandler;
        if (h == null) {
            return;
        }
        h.removeCallbacks(FRAME_TICK);
        h.removeCallbacks(RELEASE_LOCK_TASK);
        stopWebpDrawableLocked();

        playingSlot = slot;
        finishedOnce = false;
        currentFrameIndex = 0;
        playingActive = true;

        int playMode = slot == SLOT_AOD ? cfg.fodIconAodGifPlayMode : cfg.fodIconLockGifPlayMode;
        float speed = slot == SLOT_AOD ? cfg.fodIconAodGifSpeed : cfg.fodIconLockGifSpeed;
        int maxFps = slot == SLOT_AOD ? cfg.fodIconAodGifMaxFps : cfg.fodIconLockGifMaxFps;

        if (media.kind == KIND_ANIM_WEBP && media.animatedWebp != null) {
            final AnimatedImageDrawable aid = media.animatedWebp;
            currentDrawableSlot = slot;
            runningWebpDrawable = aid;
            aid.clearAnimationCallbacks();
            aid.setRepeatCount(playMode == HyperOpenConfig.FOD_ICON_GIF_PLAY_LOOP
                    ? AnimatedImageDrawable.REPEAT_INFINITE : 0);
            aid.setCallback(new Drawable.Callback() {
                @Override
                public void invalidateDrawable(Drawable who) {
                    if (!active || runningWebpDrawable != who) return;
                    postToAnimHandler(() -> {
                        if (slot == SLOT_AOD && playingActive && runningWebpDrawable == who) {
                            maybeRenewLoopWakeLock(internal, cfg);
                        }
                        invalidateAnimationView();
                    });
                }

                @Override
                public void scheduleDrawable(Drawable who, Runnable what, long when) {
                    if (!active || runningWebpDrawable != who) return;
                    Handler handler = animHandler;
                    if (handler != null) {
                        handler.postAtTime(what, who, when);
                    }
                }

                @Override
                public void unscheduleDrawable(Drawable who, Runnable what) {
                    Handler handler = animHandler;
                    if (handler != null) {
                        handler.removeCallbacks(what, who);
                    }
                }
            });
            aid.registerAnimationCallback(new Animatable2.AnimationCallback() {
                @Override
                public void onAnimationEnd(Drawable drawable) {
                    postToAnimHandler(() -> {
                        if (runningWebpDrawable != drawable) return;
                        playingActive = false;
                        if (playMode == HyperOpenConfig.FOD_ICON_GIF_PLAY_ONCE) {
                            finishedOnce = true;
                        }
                        invalidateAnimationView();
                        if (slot == SLOT_AOD) {
                            scheduleDelayedWakeLockRelease();
                        }
                    });
                }
            });

            if (slot == SLOT_AOD) {
                if (playMode == HyperOpenConfig.FOD_ICON_GIF_PLAY_LOOP) {
                    acquireWakeLocks(internal.getContext(), LOOP_LEASE_MS);
                } else {
                    acquireWakeLocks(internal.getContext(), 8000L);
                }
            }
            aid.start();
            invalidateAnimationView();
            return;
        }

        if (media.kind == KIND_GIF && media.gif != null && media.gif.frames != null && media.gif.frames.length > 0) {
            if (slot == SLOT_AOD) {
                long lockMs;
                if (playMode == HyperOpenConfig.FOD_ICON_GIF_PLAY_LOOP) {
                    lockMs = LOOP_LEASE_MS;
                } else {
                    float clampedSpeed = Math.max(0.50f, Math.min(2.00f, speed));
                    long scaledTotal = Math.round(media.gif.totalDurationMs / clampedSpeed);
                    lockMs = Math.max(PLAY_ONCE_MIN_LOCK_MS,
                            Math.min(PLAY_ONCE_MAX_LOCK_MS, scaledTotal + 1500L));
                }
                acquireWakeLocks(internal.getContext(), lockMs);
            }
            invalidateAnimationView();
            int firstDelay = GifFrameDecoder.computeEffectiveDelayMs(media.gif.delaysMs[0], speed, maxFps);
            h.postDelayed(FRAME_TICK, firstDelay);
        }
    }

    private static void onFrameTick() {
        if (!active || !playingActive) {
            return;
        }
        View internal = animInternalRef.get();
        if (internal == null) {
            stopPlaybackAndRelease("no_internal");
            return;
        }
        HyperOpenConfig cfg = HyperOpenConfig.getCached();
        int slot = playingSlot;
        boolean canPlay = slot == SLOT_AOD ? canRunAodAnimation(internal) : canRunLockAnimation(internal);
        if (!canPlay) {
            stopPlaybackAndRelease("tick_invisible");
            return;
        }
        SlotMedia media = getSlotMedia(slot);
        if (media == null || media.kind != KIND_GIF || media.gif == null || media.gif.frames == null
                || media.gif.frames.length == 0) {
            stopPlaybackAndRelease("tick_no_media");
            return;
        }

        int playMode = slot == SLOT_AOD ? cfg.fodIconAodGifPlayMode : cfg.fodIconLockGifPlayMode;
        float speed = slot == SLOT_AOD ? cfg.fodIconAodGifSpeed : cfg.fodIconLockGifSpeed;
        int maxFps = slot == SLOT_AOD ? cfg.fodIconAodGifMaxFps : cfg.fodIconLockGifMaxFps;

        int next = currentFrameIndex + 1;
        if (next >= media.gif.frames.length) {
            if (playMode == HyperOpenConfig.FOD_ICON_GIF_PLAY_ONCE) {
                currentFrameIndex = media.gif.frames.length - 1;
                playingActive = false;
                finishedOnce = true;
                invalidateAnimationView();
                if (slot == SLOT_AOD) {
                    scheduleDelayedWakeLockRelease();
                }
                return;
            }
            next = 0;
        }

        currentFrameIndex = next;
        if (slot == SLOT_AOD && playMode == HyperOpenConfig.FOD_ICON_GIF_PLAY_LOOP) {
            maybeRenewLoopWakeLock(internal, cfg);
        }
        invalidateAnimationView();

        Handler h = animHandler;
        if (h != null && playingActive) {
            int delay = GifFrameDecoder.computeEffectiveDelayMs(media.gif.delaysMs[currentFrameIndex], speed, maxFps);
            h.postDelayed(FRAME_TICK, delay);
        }
    }

    private static void maybeRenewLoopWakeLock(View internal, HyperOpenConfig cfg) {
        if (!active || !playingActive || playingSlot != SLOT_AOD) {
            return;
        }
        if (cfg.fodIconAodGifPlayMode != HyperOpenConfig.FOD_ICON_GIF_PLAY_LOOP) {
            return;
        }
        if (!canRunAodAnimation(internal)) {
            stopPlaybackAndRelease("renew_invisible");
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (!wakeLocksHeld || now - lastLeaseRenewUptimeMs >= LOOP_RENEW_INTERVAL_MS) {
            acquireWakeLocks(internal.getContext(), LOOP_LEASE_MS);
        }
    }

    private static void stopPlaybackKeepFrame(String reason) {
        Handler h = animHandler;
        if (h != null) {
            h.removeCallbacks(FRAME_TICK);
            h.removeCallbacks(RELEASE_LOCK_TASK);
        }
        if (runningWebpDrawable != null) {
            try {
                runningWebpDrawable.stop();
            } catch (Throwable ignored) {}
        }
        playingActive = false;
        releaseWakeLocks();
    }

    private static void stopPlaybackAndRelease(String reason) {
        Handler h = animHandler;
        if (h != null) {
            h.removeCallbacks(FRAME_TICK);
            h.removeCallbacks(RELEASE_LOCK_TASK);
        }
        stopWebpDrawableLocked();
        playingActive = false;
        finishedOnce = false;
        releaseWakeLocks();
    }

    private static void stopWebpDrawableLocked() {
        AnimatedImageDrawable aid = runningWebpDrawable;
        runningWebpDrawable = null;
        currentDrawableSlot = SLOT_NONE;
        if (aid != null) {
            try {
                aid.stop();
                aid.setCallback(null);
                aid.clearAnimationCallbacks();
            } catch (Throwable ignored) {}
        }
    }

    private static void scheduleDelayedWakeLockRelease() {
        Handler h = animHandler;
        if (h != null) {
            h.removeCallbacks(RELEASE_LOCK_TASK);
            h.postDelayed(RELEASE_LOCK_TASK, FINAL_FRAME_HOLD_MS);
        } else {
            releaseWakeLocks();
        }
    }

    private static void acquireWakeLocks(Context ctx, long timeoutMs) {
        if (!active || ctx == null) {
            return;
        }
        long safeTimeout = Math.max(1000L, Math.min(PLAY_ONCE_MAX_LOCK_MS, timeoutMs));
        synchronized (WAKELOCK_LOCK) {
            try {
                if (drawWakeLock == null || partialWakeLock == null) {
                    PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
                    if (pm == null) {
                        return;
                    }
                    if (drawWakeLock == null) {
                        drawWakeLock = pm.newWakeLock(DRAW_WAKE_LOCK_FLAG, "HyperOpen:FodAodDraw");
                        drawWakeLock.setReferenceCounted(false);
                    }
                    if (partialWakeLock == null) {
                        partialWakeLock = pm.newWakeLock(PARTIAL_WAKE_LOCK_FLAG, "HyperOpen:FodAodCpu");
                        partialWakeLock.setReferenceCounted(false);
                    }
                }
                drawWakeLock.acquire(safeTimeout);
                partialWakeLock.acquire(safeTimeout);
                wakeLocksHeld = true;
                lastLeaseRenewUptimeMs = SystemClock.uptimeMillis();
            } catch (Throwable t) {
                Log.w(TAG, "申请 AOD 动图唤醒锁失败", t);
            }
        }
    }

    private static void releaseWakeLocks() {
        synchronized (WAKELOCK_LOCK) {
            wakeLocksHeld = false;
            try {
                if (drawWakeLock != null && drawWakeLock.isHeld()) {
                    drawWakeLock.release();
                }
            } catch (Throwable ignored) {}
            try {
                if (partialWakeLock != null && partialWakeLock.isHeld()) {
                    partialWakeLock.release();
                }
            } catch (Throwable ignored) {}
        }
    }

    /**
     * 核心绘制接管：返回 true 表示已自行完成本帧绘制（阻止原生 onDraw 执行）。
     */
    private static boolean handleOnDraw(View animView, Canvas canvas) {
        Object stockBitmapObj = SystemUiCompat.tryGetField(animView, "mBitmap");
        if (!(stockBitmapObj instanceof Bitmap)) {
            // 原生清空画布时放行
            return false;
        }
        View internal = animInternalRef.get();
        if (internal == null) {
            return false;
        }
        int slot = resolveActiveSlot(internal);
        if (slot == SLOT_NONE) {
            return false;
        }
        HyperOpenConfig cfg = HyperOpenConfig.getCached();
        if (!isSlotEnabled(cfg, slot)) {
            return false;
        }
        SlotMedia media = getSlotMedia(slot);
        if (media == null) {
            if (appContext != null) {
                scheduleLoadIfNeeded(appContext, slot, cfg);
            }
            return false;
        }

        boolean drawGxzwAnim = Boolean.TRUE.equals(SystemUiCompat.tryGetField(animView, "mDrawGxzwAnimation"));
        Object bgObj = SystemUiCompat.tryGetField(animView, "mBackgroundBitmap");
        Bitmap bgBitmap = bgObj instanceof Bitmap ? (Bitmap) bgObj : null;

        // 情况 C：按压识别后半段无底图，直接放行原生识别动画
        if (drawGxzwAnim && bgBitmap == null) {
            return false;
        }

        int viewW = animView.getWidth();
        int viewH = animView.getHeight();
        if (viewW <= 0 || viewH <= 0) {
            return false;
        }

        float slotScale = slot == SLOT_AOD ? cfg.fodIconAodScale : cfg.fodIconLockScale;
        float slotAlpha = slot == SLOT_AOD ? cfg.fodIconAodAlpha : cfg.fodIconLockAlpha;
        float slotOffsetX = Math.max(-1.0f, Math.min(1.0f,
                slot == SLOT_AOD ? cfg.fodIconAodOffsetX : cfg.fodIconLockOffsetX));
        float slotOffsetY = Math.max(-1.0f, Math.min(1.0f,
                slot == SLOT_AOD ? cfg.fodIconAodOffsetY : cfg.fodIconLockOffsetY));
        float slotCropZoom = Math.max(0.50f, Math.min(4.00f,
                slot == SLOT_AOD ? cfg.fodIconAodCropZoom : cfg.fodIconLockCropZoom));
        boolean circleCrop = (slot == SLOT_AOD ? cfg.fodIconAodCropShape : cfg.fodIconLockCropShape)
                == HyperOpenConfig.FOD_ICON_CROP_CIRCLE;

        int basePx = resolveIconBaseSizePx(animView.getContext());
        int maxAllowed = Math.max(32, Math.min(viewW, viewH));
        int targetMaxEdge = Math.max(32, Math.min(maxAllowed, Math.round(basePx * slotScale)));

        Integer txObj = SystemUiCompat.readIntFieldCompat(animView, "mTranslateX");
        Integer tyObj = SystemUiCompat.readIntFieldCompat(animView, "mTranslateY");
        int tx = txObj != null ? txObj : 0;
        int ty = tyObj != null ? tyObj : 0;

        float cx = viewW * 0.5f + tx;
        float cy = viewH * 0.5f + ty;
        float mediaW = Math.max(1, media.intrinsicWidth);
        float mediaH = Math.max(1, media.intrinsicHeight);
        float dstW;
        float dstH;
        float left;
        float top;
        if (circleCrop) {
            float coverRatio = (targetMaxEdge / Math.min(mediaW, mediaH)) * slotCropZoom;
            dstW = mediaW * coverRatio;
            dstH = mediaH * coverRatio;
            left = cx - dstW * 0.5f + slotOffsetX * targetMaxEdge;
            top = cy - dstH * 0.5f + slotOffsetY * targetMaxEdge;
        } else {
            float fitRatio = targetMaxEdge / Math.max(mediaW, mediaH);
            dstW = mediaW * fitRatio;
            dstH = mediaH * fitRatio;
            left = cx - dstW * 0.5f + slotOffsetX * basePx;
            top = cy - dstH * 0.5f + slotOffsetY * basePx;
        }

        int paintAlpha = Math.max(0, Math.min(255, Math.round(slotAlpha * 255f)));
        DRAW_PAINT.setAlpha(paintAlpha);

        canvas.drawColor(0, PorterDuff.Mode.CLEAR);
        boolean drawn = drawCustomMedia(
                canvas, media, left, top, dstW, dstH, paintAlpha,
                circleCrop, cx, cy, targetMaxEdge * 0.5f
        );
        if (!drawn) {
            return false;
        }

        // 情况 B：按压识别前 6 帧，在自定义图标之上叠加原生识别动画帧
        if (drawGxzwAnim && bgBitmap != null) {
            Bitmap stockFrame = (Bitmap) stockBitmapObj;
            Float scaleObj = null;
            Object sRaw = SystemUiCompat.tryGetField(animView, "mScale");
            if (sRaw instanceof Float) {
                scaleObj = (Float) sRaw;
            }
            float animScale = scaleObj != null ? scaleObj : 1.0f;
            try {
                Object matrixObj = XposedHelpers.callMethod(animView, "configureDrawMatrix", stockFrame, animScale);
                if (matrixObj instanceof Matrix) {
                    OVERLAY_MATRIX.set((Matrix) matrixObj);
                } else {
                    OVERLAY_MATRIX.reset();
                }
            } catch (Throwable t) {
                float r7 = Math.round((viewW - stockFrame.getWidth() * animScale) * 0.5f);
                float r8 = Math.round((viewH - stockFrame.getHeight() * animScale) * 0.5f);
                OVERLAY_MATRIX.setScale(animScale, animScale);
                OVERLAY_MATRIX.postTranslate(r7, r8);
            }
            OVERLAY_MATRIX.postTranslate(tx, ty);
            canvas.drawBitmap(stockFrame, OVERLAY_MATRIX, null);
        }
        return true;
    }

    private static boolean drawCustomMedia(
            Canvas canvas,
            SlotMedia media,
            float left,
            float top,
            float dstW,
            float dstH,
            int paintAlpha,
            boolean circleCrop,
            float clipCx,
            float clipCy,
            float clipRadius
    ) {
        int outerSaved = -1;
        int innerSaved = -1;
        if (circleCrop) {
            float l = clipCx - clipRadius;
            float t = clipCy - clipRadius;
            float r = clipCx + clipRadius;
            float b = clipCy + clipRadius;
            outerSaved = canvas.saveLayer(l, t, r, b, null);
            canvas.drawCircle(clipCx, clipCy, clipRadius, CIRCLE_MASK_PAINT);
            innerSaved = canvas.saveLayer(l, t, r, b, CIRCLE_SRC_IN_LAYER_PAINT);
        }
        try {
            boolean drew;
            if (media.kind == KIND_ANIM_WEBP && media.animatedWebp != null) {
                AnimatedImageDrawable aid = media.animatedWebp;
                aid.setBounds(
                        Math.round(left),
                        Math.round(top),
                        Math.round(left + dstW),
                        Math.round(top + dstH)
                );
                aid.setAlpha(paintAlpha);
                aid.draw(canvas);
                drew = true;
            } else {
                Bitmap bmp = null;
                if (media.kind == KIND_STATIC) {
                    bmp = media.staticBitmap;
                } else if (media.kind == KIND_GIF && media.gif != null && media.gif.frames != null
                        && media.gif.frames.length > 0) {
                    int idx = Math.max(0, Math.min(media.gif.frames.length - 1, currentFrameIndex));
                    bmp = media.gif.frames[idx];
                }
                if (bmp == null || bmp.isRecycled()) {
                    drew = false;
                } else {
                    SRC_RECT.set(0, 0, bmp.getWidth(), bmp.getHeight());
                    DST_RECT.set(left, top, left + dstW, top + dstH);
                    canvas.drawBitmap(bmp, SRC_RECT, DST_RECT, DRAW_PAINT);
                    drew = true;
                }
            }
            return drew;
        } finally {
            if (innerSaved >= 0) {
                canvas.restoreToCount(innerSaved);
            }
            if (outerSaved >= 0) {
                canvas.restoreToCount(outerSaved);
            }
        }
    }

    private static int resolveIconBaseSizePx(Context ctx) {
        try {
            Class<?> utils = gxzwUtilsClass;
            if (utils == null && hostClassLoader != null) {
                utils = XposedHelpers.findClassIfExists(
                        "com.miui.keyguard.biometrics.fod.MiuiGxzwUtils", hostClassLoader
                );
                gxzwUtilsClass = utils;
            }
            if (utils != null) {
                int w = XposedHelpers.getStaticIntField(utils, "GXZW_ICON_WIDTH");
                int h = XposedHelpers.getStaticIntField(utils, "GXZW_ICON_HEIGHT");
                int max = Math.max(w, h);
                if (max > 0) {
                    return max;
                }
            }
        } catch (Throwable ignored) {}
        float density = ctx != null ? ctx.getResources().getDisplayMetrics().density : 2.75f;
        return Math.round(64f * density);
    }
}
