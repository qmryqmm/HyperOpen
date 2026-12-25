package io.github.qmryqmm.hyperopen.view;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PointF;
import android.os.Build;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;
import io.github.qmryqmm.hyperopen.factory.HyperOSMaterialFactory;
import io.github.qmryqmm.hyperopen.layout.CircularHoneycombPacking;
import io.github.qmryqmm.hyperopen.layout.ArcFanPacking;
import io.github.qmryqmm.hyperopen.layout.FolderChildPacking;
import io.github.qmryqmm.hyperopen.layout.FolderKeepAliveZone;
import io.github.qmryqmm.hyperopen.layout.HollowRingPacking;
import io.github.qmryqmm.hyperopen.layout.HoneycombWatchLens;
import io.github.qmryqmm.hyperopen.layout.RingSectorPacking;
import io.github.qmryqmm.hyperopen.layout.StockFanPacking;
import io.github.qmryqmm.hyperopen.model.ShortcutItem;
import io.github.qmryqmm.hyperopen.util.BubblePanelAnimator;
import io.github.qmryqmm.hyperopen.util.FisheyeScale;
import io.github.qmryqmm.hyperopen.util.FolderChildAnimator;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 锁屏快捷面板主容器：负责布局计算（蜂窝/圆环/扇形/弧形）、240Hz 触摸采样折叠、
 * 鱼眼交互、二级文件夹展开收拢、震动反馈与两阶段退场生命周期管理。
 */
public class CustomHyperOpenContainer extends FrameLayout {

    private HyperOpenConfig config;
    private final ClassLoader systemuiClassLoader;
    private int resolvedStyle;
    private int lastBuiltIconSizePx = -1;
    /** 窗口级全屏模糊半径（px），由 SystemUI Hook 在展开前注入；-1 表示未知 */
    private float fullscreenBlurRadiusPx = -1f;

    private float fodCenterX = 540f;
    private float fodCenterY = 1920f;

    private LinearLayout headerPill;
    private TextView headerTitle;
    private TextView headerSubtitle;
    /** 顶部提示胶囊背景控制器（光学层 + blur 生命周期，与气泡 / 底衬共用同一套材质参数） */
    private HeaderPillBackdrop headerPillBackdrop;

    private CircularRegionBackdropView regionBackdrop;
    /** 全屏扇区分隔虚线覆盖层（独立于圆形底衬，虚线可延伸出屏幕） */
    private SectorOverlayView sectorOverlay;
    private FrameLayout bubblesContainer;
    /** Apple Watch 平移模式顶层选中外高光环覆盖层（位于气泡容器上方，避免改根裁切引发闪烁） */
    private WatchSelectionRingView watchSelectionRing;
    private final List<CircularBubbleView> bubbles = new ArrayList<>();
    /** 图标幻影层：气泡互相压盖时在玻璃内显示邻居的磨砂虚影（除自身录制，见 IconGhostLayer） */
    private IconGhostLayer ghostLayer;
    private final List<StockFanPacking.StockItemSpec> stockSpecs = new ArrayList<>();
    /** 空心圆环扇区触发模式的几何规格（非扇区模式时为 null） */
    private RingSectorPacking.Result ringSectorSpec = null;
    // Apple Watch 蜂窝平移模式状态
    private final HoneycombWatchLens.BubblePose watchPoseTmp = new HoneycombWatchLens.BubblePose();
    private HoneycombWatchLens.PanBounds rootPanBounds = null;
    private float rootPanX = 0f;
    private float rootPanY = 0f;
    private boolean hasPanAnchor = false;
    private float panAnchorTouchX = 0f;
    private float panAnchorTouchY = 0f;
    private boolean panSelectionActivated = false;
    private HoneycombWatchLens.PanBounds folderPanBounds = null;
    private float folderPanX = 0f;
    private float folderPanY = 0f;
    private float folderPanAnchorTouchX = 0f;
    private float folderPanAnchorTouchY = 0f;
    // Apple Watch 文件夹两阶段动画状态（吸入 -> 弹出；收拢 -> 弹出）
    private int watchFolderTransitionGen = 0;
    private boolean watchFolderAbsorbing = false;
    private float watchAbsorbStartTouchX = 0f;
    private float watchAbsorbStartTouchY = 0f;
    private boolean watchFolderChildExpanding = false;
    private boolean watchFolderCollapsing = false;
    private android.animation.ValueAnimator rootEmergeAnimator = null;
    private float rootEmergeProgress = 1f;
    private float rootEmergeOriginX = 0f;
    private float rootEmergeOriginY = 0f;
    private CircularBubbleView rootEmergeAnchorBubble = null;
    private float rootEmergeAnchorStartScale = 1f;
    private CircularBubbleView currentSelectedBubble = null;
    private CircularBubbleView pendingFolderBubble = null;
    private CircularBubbleView activeFolderBubble = null;
    private boolean activeFolderSelected = false;
    private CircularBubbleView suppressReexpandFolderBubble = null;
    private FolderKeepAliveZone activeFolderKeepAlive = null;
    private final List<CircularBubbleView> folderSubBubbles = new ArrayList<>();
    private final List<CircularBubbleView> collapsingSubBubbles = new ArrayList<>();
    private CircularBubbleView currentSelectedSubBubble = null;
    private boolean hasLastTouch = false;
    private float lastTouchX = 0f;
    private float lastTouchY = 0f;
    private volatile boolean isDismissing = false;
    private int dismissGeneration = 0;
    private Runnable pendingDismissAction = null;
    private Runnable pendingHostDismissCallback = null;

    private final Runnable folderHoverRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isDismissing && pendingFolderBubble != null && pendingFolderBubble == currentSelectedBubble) {
                expandFolder(pendingFolderBubble);
            }
        }
    };

    private final Runnable folderCollapseRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isDismissing && activeFolderBubble != null && activeFolderSelected && !folderSubBubbles.isEmpty()) {
                collapseActiveFolderByHover();
            }
        }
    };

    private Vibrator vibrator;

    // 240Hz 触摸采样折叠（Coalescing）：每帧最多向主线程投递一次 onFingerMove，实现零 Runnable 分配
    private volatile float pendingTouchX;
    private volatile float pendingTouchY;
    private final AtomicBoolean movePending = new AtomicBoolean(false);
    private final Runnable coalescedMoveTask = new Runnable() {
        @Override
        public void run() {
            movePending.set(false);
            if (getVisibility() == View.VISIBLE && !isDismissing) {
                onFingerMove(pendingTouchX, pendingTouchY);
            }
        }
    };

    public CustomHyperOpenContainer(Context context, HyperOpenConfig config, ClassLoader classLoader) {
        super(context);
        this.config = config;
        this.systemuiClassLoader = classLoader;
        init();
    }

    private void init() {
        resolvedStyle = HyperOSMaterialFactory.resolveActiveStyle(getContext(), config.materialStyle);
        initVibrator();
        buildHeader();

        // 圆形区域底衬
        regionBackdrop = new CircularRegionBackdropView(getContext(), systemuiClassLoader);
        regionBackdrop.setStyle(resolvedStyle);
        if (config != null) {
            regionBackdrop.setGlassParams(config.glassParamsFor(HyperOpenConfig.COMPONENT_REGION));
            regionBackdrop.setBlurRadius(componentBlurRadiusDp(HyperOpenConfig.COMPONENT_REGION));
            regionBackdrop.setDimAlpha(config.effectiveDimAlpha(HyperOpenConfig.COMPONENT_REGION));
        }
        addView(regionBackdrop);

        // 扇区分隔虚线覆盖层：全屏铺设，虚线一直延伸到屏幕外；关闭底衬后只剩虚线与图标
        sectorOverlay = new SectorOverlayView(getContext());
        addView(sectorOverlay);

        // 图标容器 (允许子 View 放大溢出，不被矩形容器拦截)
        bubblesContainer = new FrameLayout(getContext());
        bubblesContainer.setClipChildren(false);
        bubblesContainer.setClipToPadding(false);
        setClipChildren(false);
        setClipToPadding(false);
        addView(bubblesContainer, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        watchSelectionRing = new WatchSelectionRingView(getContext());
        addView(watchSelectionRing, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 图标幻影层（持有 bubbles / folderSubBubbles 活引用，内容变化自动可见）
        ghostLayer = new IconGhostLayer(bubbles, folderSubBubbles,
                config != null ? Math.max(1f, config.maxScale) : 1.5f);
        refreshGhostLayerParams();
    }

    /** 同步幻影层的模糊半径与最大倍率（配置热更新时调用） */
    private void refreshGhostLayerParams() {
        if (ghostLayer == null || config == null) return;
        ghostLayer.setMaxScale(Math.max(1f, config.maxScale));
        int blurDp = config.effectiveBlurRadiusDp(HyperOpenConfig.COMPONENT_BUBBLE);
        ghostLayer.setBlurRadiusPx(blurDp > 0 ? dpToPx(blurDp) : 0);
    }

    /**
     * 注入展开前的全屏模糊半径（px），并与组件半径按 sqrt(fs² + component²) 组合，
     * 防止组件 BackgroundBlurDrawable 覆盖后比全屏背景更清晰。
     */
    public void setFullscreenBlurRadiusPx(float radiusPx) {
        float next = Math.max(-1f, radiusPx);
        if (Math.abs(this.fullscreenBlurRadiusPx - next) < 0.01f) return;
        this.fullscreenBlurRadiusPx = next;
        applyStackedBlurRadii();
    }

    /** 组件组合模糊半径 (dp)：组件自身模糊 + 当前全屏模糊的高斯近似叠加。 */
    private float componentBlurRadiusDp(int component) {
        if (config == null) return 0f;
        float density = getResources().getDisplayMetrics().density;
        return config.stackedBlurRadiusDp(component, density, fullscreenBlurRadiusPx);
    }

    /** 全量刷新所有组件的组合模糊半径（窗口级模糊变化 / 配置热更新时调用）。 */
    private void applyStackedBlurRadii() {
        if (config == null) return;
        boolean showRegion = config.showRegionBg && config.layoutStyle != HyperOpenConfig.LAYOUT_SYSTEM_STOCK;
        if (regionBackdrop != null) {
            regionBackdrop.setBlurRadius(showRegion
                ? componentBlurRadiusDp(HyperOpenConfig.COMPONENT_REGION) : 0f);
        }
        for (CircularBubbleView b : bubbles) {
            b.setBlurRadius(componentBlurRadiusDp(HyperOpenConfig.COMPONENT_BUBBLE));
        }
        for (CircularBubbleView sub : folderSubBubbles) {
            sub.setBlurRadius(componentBlurRadiusDp(HyperOpenConfig.COMPONENT_BUBBLE));
        }
        applyHeaderPillStyleAndLayout();
    }

    private boolean isHoneycombWatchMode() {
        return config != null
                && config.layoutStyle == HyperOpenConfig.LAYOUT_HONEYCOMB
                && config.honeycombPanMode;
    }

    private boolean isSelectionRingEnabled() {
        return config != null && config.selectedIconRingEnabled;
    }

    private String defaultHeaderTitle() {
        return isHoneycombWatchMode() ? "拖动面板选择快捷方式" : "滑动选择快捷方式";
    }

    private String defaultHeaderSubtitle() {
        return isHoneycombWatchMode() ? "将目标移至中心后松手直接打开" : "移至目标图标后松手直接打开";
    }

    private void cancelWatchFolderTransitions() {
        watchFolderTransitionGen++;
        watchFolderAbsorbing = false;
        watchFolderChildExpanding = false;
        watchFolderCollapsing = false;
        android.animation.ValueAnimator anim = rootEmergeAnimator;
        rootEmergeAnimator = null;
        if (anim != null) {
            anim.cancel();
        }
        rootEmergeProgress = 1f;
        rootEmergeAnchorBubble = null;
        rootEmergeAnchorStartScale = 1f;
    }

    private void resetWatchPanState() {
        cancelWatchFolderTransitions();
        rootPanX = 0f;
        rootPanY = 0f;
        hasPanAnchor = false;
        panAnchorTouchX = 0f;
        panAnchorTouchY = 0f;
        panSelectionActivated = false;
        folderPanX = 0f;
        folderPanY = 0f;
        folderPanAnchorTouchX = 0f;
        folderPanAnchorTouchY = 0f;
        folderPanBounds = null;
    }

    private void recomputeRootPanBounds(float regionCenterY, float iconSizePx, float spacingPx) {
        List<PointF> pts = new ArrayList<>(bubbles.size());
        for (int i = 0, n = bubbles.size(); i < n; i++) {
            CircularBubbleView b = bubbles.get(i);
            pts.add(new PointF(b.targetX, b.targetY));
        }
        float cancelMargin = Math.max(iconSizePx * 1.10f, spacingPx * 0.95f);
        rootPanBounds = HoneycombWatchLens.computePanBounds(pts, fodCenterX, regionCenterY, cancelMargin);
    }

    public void updateConfig(HyperOpenConfig newConfig) {
        if (newConfig != null) {
            this.config = newConfig;
            if (config.layoutStyle != HyperOpenConfig.LAYOUT_SYSTEM_STOCK) {
                stockSpecs.clear();
            }
            if (config.layoutStyle != HyperOpenConfig.LAYOUT_RING || !config.ringSectorMode) {
                ringSectorSpec = null;
            }
            if (!isHoneycombWatchMode()) {
                resetWatchPanState();
                rootPanBounds = null;
            }
            if (!isSelectionRingEnabled() && watchSelectionRing != null) {
                watchSelectionRing.clear();
            }
            this.resolvedStyle = HyperOSMaterialFactory.resolveActiveStyle(getContext(), config.materialStyle);
            if (regionBackdrop != null) {
                boolean showRegion = config.showRegionBg && config.layoutStyle != HyperOpenConfig.LAYOUT_SYSTEM_STOCK;
                regionBackdrop.setStyle(resolvedStyle);
                regionBackdrop.setGlassParams(config.glassParamsFor(HyperOpenConfig.COMPONENT_REGION));
                if (showRegion) {
                    regionBackdrop.setBlurRadius(componentBlurRadiusDp(HyperOpenConfig.COMPONENT_REGION));
                    regionBackdrop.setDimAlpha(config.effectiveDimAlpha(HyperOpenConfig.COMPONENT_REGION));
                } else {
                    regionBackdrop.reset();
                    regionBackdrop.setVisibility(View.GONE);
                }
                // 扇区分隔线样式（颜色/透明度/虚线规格）热生效
                if (ringSectorSpec != null) {
                    float liveCenterY = fodCenterY - dpToPx(config.offsetY);
                    sectorOverlay.update(true, ringSectorSpec.count,
                            fodCenterX, liveCenterY,
                            ringSectorSpec.cancelRadius, ringSectorSpec.startAngleDeg,
                            config.sectorLineColor, config.sectorLineAlpha,
                            config.sectorDashLength, config.sectorDashGap, config.sectorLineWidth);
                } else {
                    sectorOverlay.clear();
                }
            }
            // 顶部提示参数（位置、文字大小、居中、模糊与背景）热生效
            applyHeaderPillStyleAndLayout();
            // 气泡材质、模糊半径、留白比例、圆角比例与透明度热生效（合并为单次刷新）
            float bubbleBlurDp = componentBlurRadiusDp(HyperOpenConfig.COMPONENT_BUBBLE);
            for (CircularBubbleView b : bubbles) {
                b.setGhostLayer(ghostLayer);
                b.updateConfig(config, bubbleBlurDp, false);
            }
            // 幻影层模糊半径 / 最大倍率热生效
            refreshGhostLayerParams();
        }
    }

    private void initVibrator() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                VibratorManager vm = (VibratorManager) getContext().getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                if (vm != null) vibrator = vm.getDefaultVibrator();
            } else {
                vibrator = (Vibrator) getContext().getSystemService(Context.VIBRATOR_SERVICE);
            }
        } catch (Throwable ignored) {}
    }

    /** 执行震动反馈（支持线性马达波形与自定义参数，展开与滑动独立控制） */
    public static void performConfiguredHaptic(Vibrator vibrator, HyperOpenConfig cfg) {
        performConfiguredHaptic(null, vibrator, cfg, false);
    }

    public static void performConfiguredHaptic(Context context, Vibrator vibrator, HyperOpenConfig cfg) {
        performConfiguredHaptic(context, vibrator, cfg, false);
    }

    /** 执行震动反馈；isSlideAction=true 表示滑动吸附震动，false 表示展开或确认震动 */
    public static void performConfiguredHaptic(Context context, Vibrator vibrator, HyperOpenConfig cfg, boolean isSlideAction) {
        if (cfg == null) return;
        if (!isSlideAction && !cfg.hapticEnabled) return;
        if (isSlideAction && !cfg.hapticSlideEnabled) return;

        int mode = isSlideAction ? cfg.hapticSlideMode : cfg.hapticMode;

        // 模式 5：优先尝试调用小米官方线性马达系统级触感 (IHapticFeedBack)
        if (mode == HyperOpenConfig.HAPTIC_MODE_STOCK) {
            String patternName = isSlideAction ? resolveStockWaveName(cfg.hapticStockWaveSlide) : resolveStockWaveName(cfg.hapticStockWaveExpand);
            int baseStrength = isSlideAction ? cfg.hapticSlideStrength : cfg.hapticStrength;
            double intensityRatio = Math.max(0.1, Math.min(2.0, baseStrength / 140.0));
            if (tryMiuiExtHaptic(context, patternName, intensityRatio)) {
                return;
            }
        }

        if (vibrator == null || !vibrator.hasVibrator()) return;

        int baseStrength = isSlideAction ? cfg.hapticSlideStrength : cfg.hapticStrength;
        int strength = Math.max(1, Math.min(255, baseStrength));
        int customDur = isSlideAction ? Math.max(4, Math.min(80, cfg.hapticSlideDurationMs)) : Math.max(4, Math.min(80, cfg.hapticDurationMs));
        int doubleGap = isSlideAction ? Math.max(10, Math.min(60, cfg.hapticSlideDoubleGapMs)) : Math.max(10, Math.min(60, cfg.hapticDoubleGapMs));
        boolean brakePulse = isSlideAction ? cfg.hapticSlideBrakePulse : cfg.hapticBrakePulse;

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                VibrationEffect effect;
                switch (mode) {
                    case HyperOpenConfig.HAPTIC_MODE_STOCK:
                        // 非线性马达机型降级参数（展开 24ms，滑动 12ms）
                        int stockDur = isSlideAction ? 12 : 24;
                        effect = VibrationEffect.createOneShot(stockDur, Math.min(255, (int) (strength * 1.1f)));
                        break;
                    case HyperOpenConfig.HAPTIC_MODE_TICK:
                        if (brakePulse) {
                            effect = VibrationEffect.createWaveform(
                                new long[]{0, 8, 3, 7},
                                new int[]{0, strength, 0, Math.max(30, (int) (strength * 0.70f))},
                                -1
                            );
                        } else {
                            effect = VibrationEffect.createOneShot(7, Math.max(1, (int) (strength * 0.75f)));
                        }
                        break;
                    case HyperOpenConfig.HAPTIC_MODE_HEAVY:
                        if (brakePulse) {
                            effect = VibrationEffect.createWaveform(
                                new long[]{0, 24, 4, 14},
                                new int[]{0, Math.min(255, (int) (strength * 1.25f)), 0, Math.max(40, (int) (strength * 0.75f))},
                                -1
                            );
                        } else {
                            effect = VibrationEffect.createOneShot(22, Math.min(255, (int) (strength * 1.25f)));
                        }
                        break;
                    case HyperOpenConfig.HAPTIC_MODE_DOUBLE:
                        effect = VibrationEffect.createWaveform(
                            new long[]{0, 9, doubleGap, 11},
                            new int[]{0, Math.max(1, (int) (strength * 0.8f)), 0, strength},
                            -1
                        );
                        break;
                    case HyperOpenConfig.HAPTIC_MODE_CUSTOM:
                        if (brakePulse && customDur >= 12) {
                            int mainDur = Math.max(6, (int) (customDur * 0.60f));
                            int brakeDur = Math.max(4, (int) (customDur * 0.35f));
                            effect = VibrationEffect.createWaveform(
                                new long[]{0, mainDur, 3, brakeDur},
                                new int[]{0, strength, 0, Math.max(25, (int) (strength * 0.65f))},
                                -1
                            );
                        } else {
                            effect = VibrationEffect.createOneShot(customDur, strength);
                        }
                        break;
                    case HyperOpenConfig.HAPTIC_MODE_CLICK:
                    default:
                        if (brakePulse) {
                            effect = VibrationEffect.createWaveform(
                                new long[]{0, 14, 3, 9},
                                new int[]{0, strength, 0, Math.max(30, (int) (strength * 0.70f))},
                                -1
                            );
                        } else {
                            effect = VibrationEffect.createOneShot(12, strength);
                        }
                        break;
                }
                vibrator.vibrate(effect);
            } else {
                int dur = mode == HyperOpenConfig.HAPTIC_MODE_STOCK ? (isSlideAction ? 12 : 24) : customDur;
                vibrator.vibrate(dur);
            }
        } catch (Throwable ignored) {}
    }

    private static String resolveStockWaveName(int waveId) {
        switch (waveId) {
            case HyperOpenConfig.HAPTIC_STOCK_WAVE_MESH_NORMAL:
                return "mesh_normal";
            case HyperOpenConfig.HAPTIC_STOCK_WAVE_FLICK:
                return "flick";
            case HyperOpenConfig.HAPTIC_STOCK_WAVE_POP:
                return "pop";
            case HyperOpenConfig.HAPTIC_STOCK_WAVE_LONG_PRESS:
            default:
                return "long_press";
        }
    }

    @Override
    protected void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        IconGlyphFactory.clearCache();
    }

    /** 尝试调用 MIUI/HyperOS 线性马达触觉引擎，失败返回 false */
    public static boolean tryMiuiExtHaptic(Context context, String pattern, double intensityRatio) {
        if (context == null) return false;

        // 1. SystemUI 进程优先通过 InterfacesImplManager / MiuiDependency 获取 IHapticFeedBack
        try {
            ClassLoader cl = context.getClassLoader();
            Class<?> ifaceClass = Class.forName("com.miui.interfaces.IHapticFeedBack", false, cl);
            Object impl = resolveHapticFeedBackImpl(cl, ifaceClass);
            if (impl != null && invokeExtHapticFeedback(impl, pattern)) {
                return true;
            }
        } catch (Throwable ignored) {}

        // 2. App 进程回退到 miui.util.HapticFeedbackUtil（always=true 以免受窗口焦点衰减）
        try {
            Class<?> utilClass = Class.forName("miui.util.HapticFeedbackUtil");
            java.lang.reflect.Constructor<?> ctor = utilClass.getConstructor(Context.class, boolean.class);
            Object util = ctor.newInstance(context, true);

            java.lang.reflect.Method perf = utilClass.getMethod("performHapticFeedback", String.class, boolean.class);
            Object ok = perf.invoke(util, pattern, false);
            if (Boolean.TRUE.equals(ok)) {
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static Object resolveHapticFeedBackImpl(ClassLoader cl, Class<?> ifaceClass) {
        try {
            Class<?> mgrClass = Class.forName("com.miui.systemui.interfacesmanager.InterfacesImplManager", false, cl);
            java.lang.reflect.Method getImpl = mgrClass.getMethod("getImpl", Class.class);
            Object impl = getImpl.invoke(null, ifaceClass);
            if (impl != null) {
                return impl;
            }
        } catch (Throwable ignored) {}
        try {
            Class<?> depClass = Class.forName("com.miui.systemui.MiuiDependency", false, cl);
            java.lang.reflect.Method getMethod = depClass.getMethod("get", Class.class);
            return getMethod.invoke(null, ifaceClass);
        } catch (Throwable ignored) {}
        return null;
    }

    private static boolean invokeExtHapticFeedback(Object impl, String pattern) {
        java.lang.reflect.Method m4 = null;
        java.lang.reflect.Method m5 = null;
        for (java.lang.reflect.Method m : impl.getClass().getMethods()) {
            if (!"extExtHapticFeedback".equals(m.getName())) continue;
            Class<?>[] pts = m.getParameterTypes();
            if (pts.length == 4
                    && pts[0] == int.class
                    && pts[1] == String.class
                    && pts[2] == int.class
                    && pts[3] == int.class) {
                m4 = m;
            } else if (pts.length == 5
                    && pts[0] == int.class
                    && pts[1] == int.class
                    && pts[2] == String.class
                    && pts[3] == int.class
                    && "android.os.Handler".equals(pts[4].getName())) {
                m5 = m;
            }
        }
        try {
            if (m4 != null) {
                m4.invoke(impl, 1, pattern, -1, 0);
                return true;
            }
            if (m5 != null) {
                m5.invoke(impl, 1, -1, pattern, 0, null);
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static boolean tryMiuiExtHaptic(Context context, String pattern) {
        return tryMiuiExtHaptic(context, pattern, 1.0);
    }

    private void triggerHaptic() {
        performConfiguredHaptic(getContext(), vibrator, config, false);
    }

    private void triggerSlideHaptic() {
        performConfiguredHaptic(getContext(), vibrator, config, true);
    }

    private void buildHeader() {
        headerPill = new LinearLayout(getContext());
        headerPill.setOrientation(LinearLayout.VERTICAL);
        headerPill.setGravity(Gravity.CENTER);
        int padH = dpToPx(24);
        int padV = dpToPx(10);
        headerPill.setPadding(padH, padV, padH, padV);

        // 胶囊轮廓裁切：确保模糊/底衬都沿胶囊形渲染，alpha=0 禁用 3D 阴影多边形本影
        headerPill.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(android.view.View view, android.graphics.Outline outline) {
                int w = view.getWidth();
                int h = view.getHeight();
                if (w <= 0 || h <= 0) return;
                float r = Math.min(w, h) / 2f;
                outline.setRoundRect(0, 0, w, h, r);
                outline.setAlpha(0.0f);
            }
        });
        headerPill.setClipToOutline(headerPill.getBackground() != null);

        // 尺寸/样式变化时同步刷新背景与硬件模糊圆角
        headerPill.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int w = r - l;
            int h = b - t;
            if (w > 0 && h > 0 && (w != (or - ol) || h != (ob - ot))) {
                applyHeaderPillBackground();
            }
        });

        headerTitle = new StrokeTextView(getContext());
        headerTitle.setText("滑动选择快捷方式");
        headerTitle.setTextColor(Color.WHITE);
        headerTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        headerTitle.getPaint().setFakeBoldText(true);
        headerPill.addView(headerTitle);

        headerSubtitle = new StrokeTextView(getContext());
        headerSubtitle.setText("移至目标图标后松手直接打开");
        headerSubtitle.setTextColor(0xAAFFFFFF);
        headerSubtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        headerPill.addView(headerSubtitle);

        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
        lp.topMargin = dpToPx(100);
        addView(headerPill, lp);

        applyHeaderPillStyleAndLayout();
    }

    /**
     * 统一应用顶部提示的显隐、位置高度、字号大小、是否水平居中及胶囊毛玻璃背景
     */
    private void applyHeaderPillStyleAndLayout() {
        if (headerPill == null) return;
        boolean showHeader = config == null || config.showHeaderPill;
        headerPill.setVisibility(showHeader ? View.VISIBLE : View.GONE);

        int titleSp = config != null ? Math.max(12, Math.min(26, config.headerTitleSize)) : 17;
        int subtitleSp = config != null ? Math.max(9, Math.min(18, config.headerSubtitleSize)) : 11;
        boolean centered = config == null || config.headerTextCentered;
        int topMarginDp = config != null ? Math.max(24, Math.min(360, config.headerTopMargin)) : 100;

        if (headerTitle != null) {
            headerTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, titleSp);
            headerTitle.setGravity(centered ? Gravity.CENTER : Gravity.START);
        }
        if (headerSubtitle != null) {
            headerSubtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, subtitleSp);
            headerSubtitle.setGravity(centered ? Gravity.CENTER : Gravity.START);
        }
        headerPill.setGravity(centered ? Gravity.CENTER : (Gravity.START | Gravity.CENTER_VERTICAL));

        ViewGroup.LayoutParams rawLp = headerPill.getLayoutParams();
        LayoutParams lp = (rawLp instanceof LayoutParams)
            ? (LayoutParams) rawLp
            : new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.gravity = (centered ? Gravity.CENTER_HORIZONTAL : Gravity.START) | Gravity.TOP;
        lp.topMargin = dpToPx(topMarginDp);
        lp.leftMargin = centered ? 0 : dpToPx(24);
        lp.rightMargin = centered ? 0 : dpToPx(24);
        headerPill.setLayoutParams(lp);

        applyHeaderPillBackground();
    }

    /** 根据 showHeaderPillBg 开关应用或移除顶部提示胶囊的玻璃背景与轮廓裁切 */
    private void applyHeaderPillBackground() {
        if (headerPill == null) return;
        boolean show = config == null || config.showHeaderPillBg;
        if (show) {
            if (config != null) {
                int blurDp = Math.round(componentBlurRadiusDp(HyperOpenConfig.COMPONENT_HEADER));
                int blurPx = blurDp > 0 ? dpToPx(blurDp) : 0;
                HyperOSMaterialFactory.GlassParams params = config.glassParamsFor(HyperOpenConfig.COMPONENT_HEADER);
                float dim = config.effectiveDimAlpha(HyperOpenConfig.COMPONENT_HEADER);
                if (headerPillBackdrop == null) {
                    headerPillBackdrop = new HeaderPillBackdrop(resolvedStyle, params, blurPx, dim);
                } else {
                    headerPillBackdrop.update(resolvedStyle, params, blurPx, dim);
                }
                headerPillBackdrop.applyTo(headerPill);
            } else if (headerPillBackdrop != null) {
                headerPillBackdrop.applyTo(headerPill);
            }
            headerPill.setClipToOutline(true);
        } else {
            if (headerPillBackdrop != null) {
                headerPillBackdrop.removeFrom(headerPill);
            } else if (headerPill.getBackground() != null) {
                headerPill.setBackground(null);
            }
            // 关键：必须先关掉裁切再清背景，否则空 outline 会把整个 View 内容裁没
            headerPill.setClipToOutline(false);
        }
        headerPill.invalidateOutline();
        headerPill.invalidate();
    }

    /** 展开前刷新胶囊头部的布局、背景与 Z 序，防止热更新或原生注入覆盖形状 */
    public void ensureHeaderPillIntact() {
        if (headerPill == null) return;
        applyHeaderPillStyleAndLayout();
        if (headerPill.getParent() == this) {
            headerPill.bringToFront();
        }
        headerPill.invalidate();
    }

    /**
     * 判断当前已构建的气泡集合是否与最新启用项完全一致，一致则直接复用 View 实例避免重复 inflation 与 GC
     */
    private boolean canReuseExistingBubbles(List<ShortcutItem> activeItems, int iconSizePx) {
        if (lastBuiltIconSizePx != iconSizePx || bubbles.size() != activeItems.size() || bubbles.isEmpty()) {
            return false;
        }
        for (int i = 0; i < activeItems.size(); i++) {
            ShortcutItem a = bubbles.get(i).item;
            ShortcutItem b = activeItems.get(i);
            if (a == null || b == null) return false;
            if (!Objects.equals(a.id, b.id)
                    || !Objects.equals(a.title, b.title)
                    || !Objects.equals(a.subtitle, b.subtitle)
                    || !Objects.equals(a.actionType, b.actionType)
                    || !Objects.equals(a.actionPayload, b.actionPayload)
                    || !Objects.equals(a.iconPackage, b.iconPackage)
                    || !Objects.equals(a.iconGlyph, b.iconGlyph)
                    || a.tintColor != b.tintColor
                    || a.glyphPadEnabled != b.glyphPadEnabled
                    || a.glyphPadColor != b.glyphPadColor
                    || Float.compare(a.glyphPadAlpha, b.glyphPadAlpha) != 0
                    || a.appIconCropMode != b.appIconCropMode
                    || a.userId != b.userId
                    || a.shellUseRoot != b.shellUseRoot
                    || a.followGlobalHintStyle != b.followGlobalHintStyle
                    || a.hintTextColor != b.hintTextColor
                    || Float.compare(a.hintTextAlpha, b.hintTextAlpha) != 0
                    || a.hintTextColorSub != b.hintTextColorSub
                    || Float.compare(a.hintTextAlphaSub, b.hintTextAlphaSub) != 0
                    || a.hintTextShadow != b.hintTextShadow
                    || a.hintTextStroke != b.hintTextStroke
                    || a.hintTextWeight != b.hintTextWeight
                    || Float.compare(a.hintTextLetterSpacing, b.hintTextLetterSpacing) != 0
                    || a.showHintTitle != b.showHintTitle
                    || a.showHintSubtitle != b.showHintSubtitle) {
                return false;
            }
        }
        return true;
    }

    /**
     * 设置指纹中心并根据最新配置构建网格与散开动画
     */
    public void setupAndExpand(float fodX, float fodY) {
        // 强制终止残留退场动画并推进 generation；若有未执行的选中动作则先抢救执行
        Runnable interruptedAction = pendingDismissAction;
        pendingDismissAction = null;
        pendingHostDismissCallback = null;
        isDismissing = false;
        dismissGeneration++;
        hasLastTouch = false;
        lastTouchX = fodX;
        lastTouchY = fodY;
        resetWatchPanState();
        removeCallbacks(folderHoverRunnable);
        cancelFolderCollapseHover();
        pendingFolderBubble = null;
        suppressReexpandFolderBubble = null;
        dismissFolderSubBubbles(false);
        movePending.set(false);
        removeCallbacks(coalescedMoveTask);
        for (int i = 0, n = bubbles.size(); i < n; i++) {
            CircularBubbleView b = bubbles.get(i);
            b.animate().setListener(null).setUpdateListener(null).cancel();
            b.endExternalScaleAnimation();
            b.clearFisheyeTakeover();
            b.setVisibility(View.VISIBLE);
            b.setTranslationX(0f);
            b.setTranslationY(0f);
            b.setAlpha(1.0f);
            b.setSelectedState(false);
            b.setActiveFolderLayer(false);
            b.applyScale(1.0f);
            b.resetFolderDim();
            b.setIconAlpha(config != null ? config.iconAlpha : 1.0f);
        }
        if (interruptedAction != null) {
            interruptedAction.run();
        }

        if (watchSelectionRing != null) {
            watchSelectionRing.clear();
        }
        this.fodCenterX = fodX;
        this.fodCenterY = fodY;
        this.currentSelectedBubble = null;

        // 重置顶部提示文字为初始状态（含 hint* 自定义样式清空：颜色/投影/描边/字重/字距/显隐）
        if (headerTitle != null && headerSubtitle != null) {
            HintTextStyler.reset(headerTitle, true, config);
            HintTextStyler.reset(headerSubtitle, false, config);
            headerTitle.setText(defaultHeaderTitle());
            headerSubtitle.setText(defaultHeaderSubtitle());
        }

        // 胶囊头部自愈：确保每次展开时胶囊背景都是胶囊形且在最上层
        ensureHeaderPillIntact();

        float regionDiameterPx = dpToPx(config.regionDiameter);
        float regionRadiusPx = regionDiameterPx / 2f;
        float regionCenterY = fodCenterY - dpToPx(config.offsetY);
        float iconSizePx = dpToPx(config.iconSize);
        int iconSizeInt = (int) iconSizePx;

        // 筛选启用的快捷项（提前计算：扇区触发模式需要按数量决定底衬与命中策略）
        List<ShortcutItem> activeItems = new ArrayList<>(config.shortcuts.size());
        for (ShortcutItem item : config.shortcuts) {
            if (item.enabled) activeItems.add(item);
        }
        // 按「图标数量」上限截取排序最前的 N 个启用项（0 = 显示全部）
        if (config.maxIconCount > 0 && activeItems.size() > config.maxIconCount) {
            activeItems = new ArrayList<>(activeItems.subList(0, config.maxIconCount));
        }

        // 空心圆环扇区触发模式：圆环布局 + 开关开启 + 快捷方式少于 6 个时生效
        boolean sectorMode = config.layoutStyle == HyperOpenConfig.LAYOUT_RING
                && config.ringSectorMode
                && !activeItems.isEmpty()
                && activeItems.size() < RingSectorPacking.MAX_SECTOR_COUNT_EXCLUSIVE;

        // 更新底衬大小与位置：完全跟随「显示圆形区域底衬」开关（系统经典扇形固定以指纹为中心，强制隐藏底衬避免圆心错位）
        boolean showRegion = config.showRegionBg && config.layoutStyle != HyperOpenConfig.LAYOUT_SYSTEM_STOCK;
        if (showRegion) {
            regionBackdrop.setVisibility(View.VISIBLE);
            regionBackdrop.prepareForUse();
            regionBackdrop.setStyle(resolvedStyle);
            regionBackdrop.setGlassParams(config.glassParamsFor(HyperOpenConfig.COMPONENT_REGION));
            regionBackdrop.setBlurRadius(componentBlurRadiusDp(HyperOpenConfig.COMPONENT_REGION));
            regionBackdrop.setDimAlpha(config.effectiveDimAlpha(HyperOpenConfig.COMPONENT_REGION));
            regionBackdrop.updateGeometry(regionRadiusPx);
        } else {
            regionBackdrop.reset();
            regionBackdrop.setVisibility(View.GONE);
        }

        ViewGroup.LayoutParams existingRLp = regionBackdrop.getLayoutParams();
        LayoutParams rLp = (existingRLp instanceof LayoutParams)
            ? (LayoutParams) existingRLp
            : new LayoutParams((int) regionDiameterPx, (int) regionDiameterPx);
        rLp.width = (int) regionDiameterPx;
        rLp.height = (int) regionDiameterPx;
        rLp.leftMargin = (int) (fodCenterX - regionRadiusPx);
        rLp.topMargin = (int) (regionCenterY - regionRadiusPx);
        regionBackdrop.setLayoutParams(rLp);

        // 计算布局坐标（紧凑度偏移量对蜂窝、空心圆环与弧形扇面通用）
        float density = getResources().getDisplayMetrics().density;
        float spacingOffsetPx = dpToPx((float) config.iconSpacingOffset);
        List<PointF> points;
        stockSpecs.clear();
        // 每次重建先清空扇区几何，仅扇区模式分支重新赋值（防止切换布局后残留旧判定）
        ringSectorSpec = null;

        if (config.layoutStyle == HyperOpenConfig.LAYOUT_SYSTEM_STOCK) {
            // 系统经典扇形布局：直接调用 StockFanPacking（对齐小米系统 45°/60° 扇面与 Region 扇区多边形判定）
            // 扇面扩散半径对齐系统原生（约 140dp 视界尺度）
            float stockRadius = Math.max(regionRadiusPx * 0.95f, iconSizePx * 1.8f);
            List<StockFanPacking.StockItemSpec> specs = StockFanPacking.calculate(
                activeItems.size(),
                fodCenterX,
                fodCenterY,
                stockRadius,
                iconSizePx
            );
            stockSpecs.addAll(specs);
            points = new ArrayList<>(specs.size());
            for (StockFanPacking.StockItemSpec spec : specs) {
                points.add(spec.center);
            }
        } else if (config.layoutStyle == HyperOpenConfig.LAYOUT_RING) {
            if (sectorMode) {
                // 扇区触发：图标沿圆周均分排布，圆内取消、圆外按数量均分为扇形
                ringSectorSpec = RingSectorPacking.calculate(
                    activeItems.size(),
                    fodCenterX,
                    regionCenterY,
                    regionRadiusPx,
                    iconSizePx,
                    spacingOffsetPx,
                    density
                );
                points = ringSectorSpec != null ? ringSectorSpec.points : new ArrayList<PointF>();
            } else {
                // 单圈空心圆环布局：中心留空，图标沿一圈均匀排布
                ringSectorSpec = null;
                points = HollowRingPacking.calculatePoints(
                    activeItems.size(),
                    fodCenterX,
                    regionCenterY,
                    regionRadiusPx,
                    iconSizePx,
                    spacingOffsetPx,
                    density
                );
            }
        } else if (config.layoutStyle == HyperOpenConfig.LAYOUT_ARC) {
            // 弧形扇面布局：图标沿 150° 弧带排布，单弧放不下自动转双弧
            points = ArcFanPacking.calculatePoints(
                activeItems.size(),
                fodCenterX,
                regionCenterY,
                regionRadiusPx,
                iconSizePx,
                spacingOffsetPx,
                density
            );
        } else if (isHoneycombWatchMode()) {
            points = CircularHoneycombPacking.calculateUnboundedPoints(
                activeItems.size(),
                fodCenterX,
                regionCenterY,
                iconSizePx,
                spacingOffsetPx,
                density
            );
        } else {
            points = CircularHoneycombPacking.calculatePoints(
                activeItems.size(),
                fodCenterX,
                regionCenterY,
                regionRadiusPx,
                iconSizePx,
                spacingOffsetPx,
                density
            );
        }

        // 布局容量不足时截断（如空心圆环放不下的启用项、圆盘过小），保证启用项与点集一一对应
        if (activeItems.size() > points.size()) {
            activeItems = new ArrayList<>(activeItems.subList(0, points.size()));
        }

        // 扇区分隔虚线：全屏覆盖层绘制取消区小圆 + N 条射出屏幕的径向虚线（与底衬解耦）
        if (sectorMode && ringSectorSpec != null && ringSectorSpec.count == activeItems.size()) {
            sectorOverlay.update(true, ringSectorSpec.count,
                    fodCenterX, regionCenterY,
                    ringSectorSpec.cancelRadius, ringSectorSpec.startAngleDeg,
                    config.sectorLineColor, config.sectorLineAlpha,
                    config.sectorDashLength, config.sectorDashGap, config.sectorLineWidth);
            int hlIdx = (currentSelectedBubble != null) ? bubbles.indexOf(currentSelectedBubble) : -1;
            int hlCol = (currentSelectedBubble != null) ? currentSelectedBubble.item.resolveIconPrimaryColor() : 0;
            sectorOverlay.setHighlight(hlIdx, hlCol, config.sectorHighlightEnabled);
        } else {
            sectorOverlay.clear();
        }

        int targetCount = Math.min(points.size(), activeItems.size());
        float bubbleBlurDp = componentBlurRadiusDp(HyperOpenConfig.COMPONENT_BUBBLE);
        if (canReuseExistingBubbles(activeItems, iconSizeInt)) {
            // 复用已有气泡实例：仅更新目标坐标、Margin 与模糊通道，合并中间刷新，消除展开时的 View 树重建与重复重绘开销
            int reuseCount = Math.min(targetCount, bubbles.size());
            for (int i = 0; i < reuseCount; i++) {
                CircularBubbleView bubble = bubbles.get(i);
                PointF pt = points.get(i);
                ShortcutItem item = activeItems.get(i);
                float finalX = pt.x + dpToPx(item.customOffsetX);
                float finalY = pt.y + dpToPx(item.customOffsetY);
                bubble.targetX = finalX;
                bubble.targetY = finalY;
                bubble.setGhostLayer(ghostLayer);

                LayoutParams bLp = (LayoutParams) bubble.getLayoutParams();
                int newLeft = (int) (finalX - iconSizePx / 2f);
                int newTop = (int) (finalY - iconSizePx / 2f);
                if (bLp.leftMargin != newLeft || bLp.topMargin != newTop || bLp.width != iconSizeInt || bLp.height != iconSizeInt) {
                    bLp.width = iconSizeInt;
                    bLp.height = iconSizeInt;
                    bLp.leftMargin = newLeft;
                    bLp.topMargin = newTop;
                    bubble.setLayoutParams(bLp);
                }
                bubble.updateConfig(config, bubbleBlurDp, true);
            }
        } else {
            suppressReexpandFolderBubble = null;
            dismissFolderSubBubbles(false);
            bubblesContainer.removeAllViews();
            bubbles.clear();
            lastBuiltIconSizePx = iconSizeInt;

            // 实例化圆形气泡
            for (int i = 0; i < targetCount; i++) {
                ShortcutItem item = activeItems.get(i);
                PointF pt = points.get(i);
                float finalX = pt.x + dpToPx(item.customOffsetX);
                float finalY = pt.y + dpToPx(item.customOffsetY);

                CircularBubbleView bubble = new CircularBubbleView(
                    getContext(), item, resolvedStyle, iconSizeInt, systemuiClassLoader, config
                );
                bubble.setGhostLayer(ghostLayer);
                bubble.setBlurRadius(componentBlurRadiusDp(HyperOpenConfig.COMPONENT_BUBBLE));
                bubble.targetX = finalX;
                bubble.targetY = finalY;

                LayoutParams bLp = new LayoutParams(iconSizeInt, iconSizeInt);
                bLp.leftMargin = (int) (finalX - iconSizePx / 2f);
                bLp.topMargin = (int) (finalY - iconSizePx / 2f);
                bubble.setLayoutParams(bLp);

                bubblesContainer.addView(bubble);
                bubbles.add(bubble);
                bubble.ensureBlurAndRefreshBackground();
            }
        }

        if (isHoneycombWatchMode()) {
            float spacingPx = CircularHoneycombPacking.spacingPx(iconSizePx, spacingOffsetPx, density);
            recomputeRootPanBounds(regionCenterY, iconSizePx, spacingPx);
        } else {
            rootPanBounds = null;
        }

        setAlpha(1.0f);
        playExpandAnimation();

        // 唤出面板触发震动反馈
        triggerHaptic();
    }

    private void playExpandAnimation() {
        // 与应用内整体预览同源（BubblePanelAnimator 单一数据源）
        if (isHoneycombWatchMode()) {
            float regionCenterY = fodCenterY - dpToPx(config.offsetY);
            float regionRadiusPx = dpToPx(config.regionDiameter) / 2f;
            float iconSizePx = dpToPx(config.iconSize);
            float influenceRadiusPx = dpToPx(config.influenceRadius);
            BubblePanelAnimator.playWatchExpand(
                bubbles, fodCenterX, fodCenterY,
                fodCenterX, regionCenterY, regionRadiusPx, iconSizePx, influenceRadiusPx, config
            );
        } else {
            BubblePanelAnimator.playExpand(bubbles, fodCenterX, fodCenterY, config);
        }
    }

    /** 当前是否正处于退场动画收尾阶段（供 SystemUI Hook 在退场期放行 ACTION_DOWN 并吞掉残余事件）。 */
    public boolean isDismissing() {
        return isDismissing;
    }

    /** 当前选中的一级气泡视图。 */
    public CircularBubbleView getCurrentSelectedBubble() {
        return currentSelectedBubble;
    }

    /** 当前实际选中的可执行快捷方式（子气泡优先；屏蔽折叠/空区里的文件夹本身）。 */
    public ShortcutItem resolveSelectedShortcut() {
        if (currentSelectedSubBubble != null && currentSelectedSubBubble.item != null) {
            return currentSelectedSubBubble.item;
        }
        if (currentSelectedBubble != null && currentSelectedBubble.item != null) {
            if (ShortcutItem.ACTION_FOLDER.equals(currentSelectedBubble.item.actionType)) {
                return null;
            }
            return currentSelectedBubble.item;
        }
        return null;
    }

    /** 两阶段退场第一阶段：取消悬停与移动任务并清理子气泡，保留主气泡选中态与模糊 */
    public void prepareForDismiss() {
        cancelWatchFolderTransitions();
        removeCallbacks(folderHoverRunnable);
        cancelFolderCollapseHover();
        pendingFolderBubble = null;
        suppressReexpandFolderBubble = null;
        movePending.set(false);
        removeCallbacks(coalescedMoveTask);
        dismissFolderSubBubbles(false);
        for (int i = 0, n = bubbles.size(); i < n; i++) {
            bubbles.get(i).setActiveFolderLayer(false);
        }
    }

    /** 两阶段退场（无解锁认证快照时传入 0，不触发应用锁联动） */
    public void startDismiss(boolean isUp, final Runnable onHostDismissComplete) {
        startDismiss(isUp, 0, io.github.qmryqmm.hyperopen.util.AppLockLinkageHelper.AUTH_SOURCE_NONE, onHostDismissComplete);
    }

    /** 两阶段退场（仅传入指纹 ID 的兼容重载） */
    public void startDismiss(boolean isUp, int authFingerId, final Runnable onHostDismissComplete) {
        startDismiss(isUp, authFingerId, io.github.qmryqmm.hyperopen.util.AppLockLinkageHelper.AUTH_SOURCE_NONE, onHostDismissComplete);
    }

    /** 两阶段退场：快照选中动作与解锁来源（指纹 / 人脸 / 蓝牙）后清理子气泡并播放退场动画，通过 generation 与 AtomicBoolean 确保最多执行一次 */
    public void startDismiss(boolean isUp, int authFingerId, int stayScreenUnlockSource, final Runnable onHostDismissComplete) {
        if (isDismissing) {
            return;
        }
        final ShortcutItem selectedItem = isUp ? resolveSelectedShortcut() : null;
        final CircularBubbleView selectedBubble = (isUp && selectedItem != null) ? currentSelectedBubble : null;
        if (isUp && selectedItem != null) {
            triggerHaptic();
        }

        prepareForDismiss();

        isDismissing = true;
        if (watchSelectionRing != null) {
            watchSelectionRing.clear();
        }
        final int gen = ++dismissGeneration;
        final boolean masterEnabled = (config == null || config.fingerprintUnlockAppLock);
        final boolean faceEnabled = (config == null || config.faceUnlockAppLock);
        final boolean bleEnabled = (config == null || config.bleUnlockAppLock);
        final int effectiveAuthSource = isUp
                ? io.github.qmryqmm.hyperopen.util.AppLockLinkageHelper.resolveEffectiveAuthSource(
                        authFingerId, stayScreenUnlockSource, masterEnabled, faceEnabled, bleEnabled)
                : io.github.qmryqmm.hyperopen.util.AppLockLinkageHelper.AUTH_SOURCE_NONE;
        final int effectiveFingerId = io.github.qmryqmm.hyperopen.util.AppLockLinkageHelper.resolveEffectiveFingerId(
                authFingerId, effectiveAuthSource);
        final AtomicBoolean executed = new AtomicBoolean(false);
        final Context ctx = getContext();
        final Context appCtx = ctx != null && ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        final Runnable executeOnce = () -> {
            if (selectedItem != null && executed.compareAndSet(false, true) && appCtx != null) {
                selectedItem.executeAsync(
                        appCtx,
                        io.github.qmryqmm.hyperopen.log.ShortcutLaunchLogStore.SOURCE_LOCKSCREEN,
                        effectiveFingerId,
                        effectiveAuthSource
                );
            }
        };
        this.pendingDismissAction = executeOnce;
        this.pendingHostDismissCallback = onHostDismissComplete;

        Runnable finishCallback = () -> finishDismissInternal(gen);
        if (config != null && config.dismissAnimEnabled && !bubbles.isEmpty() && getVisibility() == View.VISIBLE) {
            BubblePanelAnimator.playDismiss(bubbles, selectedBubble, fodCenterX, fodCenterY, config, finishCallback);
        } else {
            finishCallback.run();
        }
    }

    /** 收到新 ACTION_DOWN 时立即终止旧退场动画并幂等完成旧收尾（执行未完成动作 + 关闭旧窗口）。 */
    public void forceFinishPendingDismiss() {
        if (!isDismissing && pendingDismissAction == null && pendingHostDismissCallback == null) {
            return;
        }
        finishDismissInternal(dismissGeneration);
    }

    /** 安全模式卸载 Hook 时丢弃待执行快捷动作，避免在异常恢复路径误启动应用。 */
    public void discardPendingDismissOnUninstall() {
        pendingDismissAction = null;
        pendingHostDismissCallback = null;
        isDismissing = false;
        dismissGeneration++;
    }

    private void finishDismissInternal(int expectedGen) {
        if (expectedGen != dismissGeneration) {
            return;
        }
        Runnable action = pendingDismissAction;
        Runnable hostDismiss = pendingHostDismissCallback;
        pendingDismissAction = null;
        pendingHostDismissCallback = null;
        isDismissing = false;
        dismissGeneration++;
        resetBubbles();
        if (action != null) {
            action.run();
        }
        if (hostDismiss != null) {
            hostDismiss.run();
        }
    }

    /**
     * 播放松手时的向心收拢与选中弹跳退场动画（120ms）：
     * 选中项放大微弹淡出，其余项向中心回缩飞散，结束后回调 onComplete
     */
    public void playDismissAnimation(final Runnable onComplete) {
        if (config == null || !config.dismissAnimEnabled || bubbles.isEmpty() || getVisibility() != View.VISIBLE) {
            if (onComplete != null) onComplete.run();
            return;
        }
        // 与应用内整体预览同源（BubblePanelAnimator 单一数据源）
        BubblePanelAnimator.playDismiss(bubbles, currentSelectedBubble, fodCenterX, fodCenterY, config, onComplete);
    }

    /** 供手势线程高频调用：折叠帧内多次 ACTION_MOVE 采样，每帧最多投递一次到主线程 */
    public void scheduleFingerMove(float rawX, float rawY) {
        if (isDismissing) {
            return;
        }
        this.pendingTouchX = rawX;
        this.pendingTouchY = rawY;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            movePending.set(false);
            onFingerMove(rawX, rawY);
        } else if (movePending.compareAndSet(false, true)) {
            post(coalescedMoveTask);
        }
    }

    /**
     * 手指滑动时调用：计算实时鱼眼动力学与命中目标
     */
    public void onFingerMove(float touchX, float touchY) {
        if (isDismissing) {
            return;
        }
        this.lastTouchX = touchX;
        this.lastTouchY = touchY;
        this.hasLastTouch = true;

        // 如果当前处于文件夹子气泡展开状态，优先处理子菜单选中判定
        if (activeFolderBubble != null && !folderSubBubbles.isEmpty()) {
            if (isHoneycombWatchMode()) {
                handleWatchFolderSubBubbleMove(touchX, touchY);
            } else {
                handleFolderSubBubbleMove(touchX, touchY);
            }
            return;
        }

        float influenceRadiusPx = dpToPx(config.influenceRadius);
        float iconSizePx = dpToPx(config.iconSize);
        float hitDistanceThreshold = iconSizePx * 0.95f;
        float regionCenterY = fodCenterY - dpToPx(config.offsetY);

        if (isHoneycombWatchMode()) {
            if (watchFolderAbsorbing) {
                if (Math.hypot(touchX - watchAbsorbStartTouchX, touchY - watchAbsorbStartTouchY) > iconSizePx * 1.2f) {
                    cancelWatchFolderTransitions();
                } else {
                    return;
                }
            }
            if (watchFolderCollapsing) {
                return;
            }
            CircularBubbleView selected = applyLiveRootWatchPan(touchX, touchY);
            applyRootSelectionChange(selected);
            return;
        }

        CircularBubbleView selected = BubbleInteractionHelper.evaluateRootHover(
            bubbles, touchX, touchY,
            fodCenterX, fodCenterY, regionCenterY,
            influenceRadiusPx, hitDistanceThreshold,
            config, ringSectorSpec, stockSpecs, sectorOverlay
        );
        applyRootSelectionChange(selected);
    }

    private CircularBubbleView applyLiveRootWatchPan(float touchX, float touchY) {
        float influenceRadiusPx = dpToPx(config.influenceRadius);
        float iconSizePx = dpToPx(config.iconSize);
        float regionCenterY = fodCenterY - dpToPx(config.offsetY);
        if (!hasPanAnchor) {
            panAnchorTouchX = touchX;
            panAnchorTouchY = touchY;
            hasPanAnchor = true;
        }
        float rawFingerDx = touchX - panAnchorTouchX;
        float rawFingerDy = touchY - panAnchorTouchY;
        if (!panSelectionActivated
                && Math.hypot(rawFingerDx, rawFingerDy) >= dpToPx(HoneycombWatchLens.ACTIVATION_SLOP_DP)) {
            panSelectionActivated = true;
        }
        float regionRadiusPx = dpToPx(config.regionDiameter) / 2f;
        float density = getResources().getDisplayMetrics().density;
        float spacingPx = CircularHoneycombPacking.spacingPx(iconSizePx, dpToPx((float) config.iconSpacingOffset), density);
        if (rootPanBounds == null) {
            recomputeRootPanBounds(regionCenterY, iconSizePx, spacingPx);
        }
        float dampSpan = Math.max(iconSizePx * 0.75f, regionRadiusPx) * HoneycombWatchLens.DAMPING_SPAN_RATIO;
        rootPanX = HoneycombWatchLens.softClamp(
            rawFingerDx * HoneycombWatchLens.PAN_GAIN,
            rootPanBounds.minPanX, rootPanBounds.maxPanX, dampSpan
        );
        rootPanY = HoneycombWatchLens.softClamp(
            rawFingerDy * HoneycombWatchLens.PAN_GAIN,
            rootPanBounds.minPanY, rootPanBounds.maxPanY, dampSpan
        );
        if (sectorOverlay != null) {
            sectorOverlay.setHighlight(-1, 0, false);
        }
        CircularBubbleView selected = BubbleInteractionHelper.applyWatchLens(
            bubbles, rootPanX, rootPanY,
            fodCenterX, regionCenterY,
            regionRadiusPx, iconSizePx, spacingPx, influenceRadiusPx,
            config, panSelectionActivated, watchPoseTmp,
            rootEmergeProgress, rootEmergeOriginX, rootEmergeOriginY,
            rootEmergeAnchorBubble, rootEmergeAnchorStartScale
        );
        if (watchSelectionRing != null) {
            watchSelectionRing.syncPosition();
        }
        return selected;
    }

    private void applyRootSelectionChange(CircularBubbleView selected) {
        if (selected != suppressReexpandFolderBubble) {
            suppressReexpandFolderBubble = null;
        }
        if (watchSelectionRing != null) {
            if (isSelectionRingEnabled()) {
                watchSelectionRing.setTarget(selected);
            } else {
                watchSelectionRing.clear();
            }
        }
        // 判定选中项
        if (selected != null) {
            if (currentSelectedBubble != selected) {
                if (currentSelectedBubble != null) {
                    currentSelectedBubble.setSelectedState(false);
                }
                selected.setSelectedState(true);
                // 将被选中的气泡置于最顶层，避免放大时被相邻气泡遮挡
                selected.bringToFront();
                currentSelectedBubble = selected;

                boolean suppressedReexpand = (selected == suppressReexpandFolderBubble);
                // 文件夹二级菜单检测：若当前选中项是文件夹气泡，启动悬停展开计时器
                removeCallbacks(folderHoverRunnable);
                if (ShortcutItem.ACTION_FOLDER.equals(selected.item.actionType) && !suppressedReexpand) {
                    pendingFolderBubble = selected;
                    long delay = FolderKeepAliveZone.resolveHoverDelayMs(config != null ? config.folderHoverDelayMs : 250);
                    postDelayed(folderHoverRunnable, delay);
                } else {
                    pendingFolderBubble = null;
                }

                // 更新顶部标题（含 hint* 自定义样式：颜色/透明度/投影/描边/字重/字距/显隐）
                HintTextStyler.apply(headerTitle, selected.item, true, config);
                HintTextStyler.apply(headerSubtitle, selected.item, false, config);

                if (!suppressedReexpand) {
                    triggerSlideHaptic();
                }
            }
        } else {
            removeCallbacks(folderHoverRunnable);
            pendingFolderBubble = null;
            if (currentSelectedBubble != null) {
                currentSelectedBubble.setSelectedState(false);
                currentSelectedBubble = null;
                HintTextStyler.reset(headerTitle, true, config);
                HintTextStyler.reset(headerSubtitle, false, config);
                headerTitle.setText(defaultHeaderTitle());
                headerSubtitle.setText(defaultHeaderSubtitle());
            }
        }
    }

    /**
     * 提取当前选中的快捷方式（支持二级文件夹子项选中、屏蔽文件夹自身）、触发触觉反馈并立即复位气泡状态
     */
    public ShortcutItem consumeSelectedAndReset() {
        ShortcutItem selected = resolveSelectedShortcut();
        if (selected != null) {
            triggerHaptic();
        }
        resetBubbles();
        return selected;
    }

    /**
     * 手指松开时调用：执行目标动作或取消
     */
    public void onFingerUp() {
        ShortcutItem selected = consumeSelectedAndReset();
        if (selected != null) {
            selected.execute(getContext());
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        resetBubbles();
        super.onDetachedFromWindow();
    }

    public void resetBubbles() {
        Runnable interruptedAction = pendingDismissAction;
        pendingDismissAction = null;
        pendingHostDismissCallback = null;
        isDismissing = false;
        dismissGeneration++;
        hasLastTouch = false;
        resetWatchPanState();

        removeCallbacks(folderHoverRunnable);
        cancelFolderCollapseHover();
        pendingFolderBubble = null;
        suppressReexpandFolderBubble = null;
        dismissFolderSubBubbles(false);
        movePending.set(false);
        removeCallbacks(coalescedMoveTask);
        setAlpha(1.0f);
        for (int i = 0, n = bubbles.size(); i < n; i++) {
            CircularBubbleView b = bubbles.get(i);
            b.animate().setListener(null).setUpdateListener(null).cancel();
            b.endExternalScaleAnimation();
            b.clearFisheyeTakeover();
            b.setVisibility(View.VISIBLE);
            b.setTranslationX(0f);
            b.setTranslationY(0f);
            b.setAlpha(1.0f);
            b.setSelectedState(false);
            b.setActiveFolderLayer(false);
            b.applyScale(1.0f);
            b.resetFolderDim();
            b.setIconAlpha(config != null ? config.iconAlpha : 1.0f);
            b.resetBlur();
        }
        currentSelectedBubble = null;
        currentSelectedSubBubble = null;
        if (regionBackdrop != null) {
            regionBackdrop.reset();
        }
        if (headerPillBackdrop != null) {
            if (headerPill != null) {
                headerPillBackdrop.removeFrom(headerPill);
            } else {
                headerPillBackdrop.release();
            }
            headerPillBackdrop = null;
        }
        if (sectorOverlay != null) {
            sectorOverlay.setHighlight(-1, 0, false);
        }
        if (watchSelectionRing != null) {
            watchSelectionRing.clear();
        }
        if (interruptedAction != null) {
            interruptedAction.run();
        }
    }

    private boolean isSectorModeActive() {
        if (config == null) return false;
        if (config.layoutStyle == HyperOpenConfig.LAYOUT_RING
                && config.ringSectorMode && ringSectorSpec != null) {
            return true;
        }
        return config.layoutStyle == HyperOpenConfig.LAYOUT_SYSTEM_STOCK
                && config.stockSystemRegion && !stockSpecs.isEmpty();
    }

    private void showFolderEmptyHeader(CircularBubbleView folderBubble) {
        if (headerTitle == null || headerSubtitle == null) return;
        HintTextStyler.reset(headerTitle, true, config);
        HintTextStyler.reset(headerSubtitle, false, config);
        String folderTitle = (folderBubble != null && folderBubble.item != null
                && folderBubble.item.title != null && !folderBubble.item.title.isEmpty())
                ? folderBubble.item.title
                : "文件夹";
        headerTitle.setText(folderTitle);
        headerSubtitle.setText(isHoneycombWatchMode() ? "拖动图标至中心选择，回到文件夹或拖远关闭" : "移出或停留文件夹关闭");
    }

    private void showFolderCollapseHeader(CircularBubbleView folderBubble) {
        if (headerTitle == null || headerSubtitle == null) return;
        if (folderBubble != null && folderBubble.item != null) {
            HintTextStyler.apply(headerTitle, folderBubble.item, true, config);
            HintTextStyler.apply(headerSubtitle, folderBubble.item, false, config);
            if (folderBubble.item.title == null || folderBubble.item.title.isEmpty()) {
                headerTitle.setText("文件夹");
            }
        } else {
            HintTextStyler.reset(headerTitle, true, config);
            HintTextStyler.reset(headerSubtitle, false, config);
            headerTitle.setText("文件夹");
        }
        headerSubtitle.setText("继续停留收起文件夹");
    }

    private void cancelFolderCollapseHover() {
        removeCallbacks(folderCollapseRunnable);
        if (activeFolderSelected) {
            activeFolderSelected = false;
            if (activeFolderBubble != null) {
                activeFolderBubble.setSelectedState(false);
            }
        }
    }

    private void collapseActiveFolderByHover() {
        if (isDismissing || activeFolderBubble == null || folderSubBubbles.isEmpty()) {
            return;
        }
        CircularBubbleView folder = activeFolderBubble;
        cancelFolderCollapseHover();
        suppressReexpandFolderBubble = folder;
        if (watchSelectionRing != null) {
            watchSelectionRing.clear();
        }
        triggerSlideHaptic();
        boolean watchMode = isHoneycombWatchMode();
        dismissFolderSubBubbles(true);
        if (currentSelectedBubble != null) {
            currentSelectedBubble.setSelectedState(false);
            currentSelectedBubble = null;
        }
        HintTextStyler.reset(headerTitle, true, config);
        HintTextStyler.reset(headerSubtitle, false, config);
        headerTitle.setText(defaultHeaderTitle());
        headerSubtitle.setText(defaultHeaderSubtitle());
        if (!watchMode && hasLastTouch) {
            onFingerMove(lastTouchX, lastTouchY);
        }
    }

    /**
     * 悬停达到阈值时就地展开文件夹二级气泡
     */
    private void expandFolder(final CircularBubbleView folderBubble) {
        if (folderBubble == null || folderBubble.item == null || isDismissing) return;
        List<ShortcutItem> rawChildren = folderBubble.item.parseFolderChildren();
        final List<ShortcutItem> children = new ArrayList<>(rawChildren.size());
        for (ShortcutItem child : rawChildren) {
            if (child != null && child.enabled) {
                children.add(child);
            }
        }
        if (children.isEmpty()) return;

        pendingFolderBubble = null;
        if (watchSelectionRing != null) {
            watchSelectionRing.setTarget(null);
        }
        final float targetZoom = config != null ? FisheyeScale.peakScale(config.maxScale) : 1.5f;
        final boolean watchMode = isHoneycombWatchMode();

        if (watchMode) {
            // 平移模式阶段一：其余根气泡吸入归中的文件夹并隐藏，完成后再弹出子项
            if (rootEmergeAnimator != null) {
                rootEmergeAnimator.cancel();
                rootEmergeAnimator = null;
            }
            rootEmergeProgress = 1f;
            rootEmergeAnchorBubble = null;
            watchFolderCollapsing = false;
            watchFolderChildExpanding = false;
            final int gen = ++watchFolderTransitionGen;
            watchFolderAbsorbing = true;
            watchAbsorbStartTouchX = lastTouchX;
            watchAbsorbStartTouchY = lastTouchY;
            float regionCenterY = fodCenterY - dpToPx(config.offsetY);
            FolderChildAnimator.playWatchRootsAbsorbIntoFolder(
                bubbles, folderBubble, fodCenterX, regionCenterY, targetZoom, config,
                () -> {
                    if (gen != watchFolderTransitionGen
                            || isDismissing
                            || currentSelectedBubble != folderBubble
                            || activeFolderBubble != null) {
                        if (gen == watchFolderTransitionGen) {
                            watchFolderAbsorbing = false;
                        }
                        return;
                    }
                    watchFolderAbsorbing = false;
                    performFolderExpansion(folderBubble, children);
                }
            );
            return;
        }

        // 先将文件夹图标放大到 maxScale 峰值后再展开子项，避免展开起点错位
        folderBubble.animate().setListener(null).setUpdateListener(null).cancel();
        folderBubble.animateFolderDim(false, 120L);
        folderBubble.animate()
            .scaleX(targetZoom)
            .scaleY(targetZoom)
            .setDuration(120)
            .setInterpolator(new android.view.animation.DecelerateInterpolator())
            .setUpdateListener(a -> {
                folderBubble.syncBlurCornerRadiusWithViewScale();
                folderBubble.syncGhost();
            })
            .setListener(new AnimatorListenerAdapter() {
                private boolean canceled = false;
                private boolean done = false;

                @Override
                public void onAnimationCancel(Animator animation) {
                    canceled = true;
                }

                @Override
                public void onAnimationEnd(Animator animation) {
                    if (done) return;
                    done = true;
                    folderBubble.animate().setListener(null);
                    // 松手 / 选中已复位后不再展开（防竞态：放大动画期间用户抬手或滑离）
                    if (canceled || isDismissing || currentSelectedBubble != folderBubble || activeFolderBubble != null) {
                        return;
                    }
                    // 同步 fisheyeScale 字段，保证后续 applyScale 判定基准正确
                    folderBubble.applyScale(targetZoom);
                    performFolderExpansion(folderBubble, children);
                }
            })
            .start();
    }

    /** 文件夹图标完全放大后的实际展开：其余普通图标线性恢复原大小（保持变暗），子项从文件夹中心扇形展开 */
    private void performFolderExpansion(CircularBubbleView folderBubble, List<ShortcutItem> children) {
        dismissFolderSubBubbles(false);
        suppressReexpandFolderBubble = null;
        cancelFolderCollapseHover();
        folderBubble.setSelectedState(false);
        folderBubble.setActiveFolderLayer(true);
        if (watchSelectionRing != null) {
            watchSelectionRing.clear();
        }
        activeFolderBubble = folderBubble;
        ghostLayer.setExcludedSource(folderBubble);
        showFolderEmptyHeader(folderBubble);
        triggerSlideHaptic();

        long dimDuration = Math.max(0L, config != null ? config.folderChildExpandDurationMs : 180L);
        HyperOpenConfig cfg = config != null ? config : new HyperOpenConfig();
        int count = children.size();
        float childIconSizePx = dpToPx(cfg.iconSize * cfg.folderChildSizeScale);
        int iconSizeInt = Math.max(1, (int) childIconSizePx);
        float density = getResources().getDisplayMetrics().density;

        if (isHoneycombWatchMode()) {
            float regionCenterY = fodCenterY - dpToPx(cfg.offsetY);
            float regionRadiusPx = dpToPx(cfg.regionDiameter) / 2f;
            float influenceRadiusPx = dpToPx(cfg.influenceRadius);
            float parentIconSizePx = dpToPx((float) cfg.iconSize);

            // 阶段二：其他根气泡已吸入隐藏；文件夹图标不压暗，从阶段一蓄力收缩态弹性回弹至正常球面透镜中心放大倍率
            for (final CircularBubbleView b : bubbles) {
                if (b != folderBubble) {
                    b.setAlpha(0f);
                    b.setVisibility(View.INVISIBLE);
                }
            }
            HoneycombWatchLens.computePose(
                fodCenterX, regionCenterY, 0f, 0f,
                fodCenterX, regionCenterY,
                regionRadiusPx, parentIconSizePx, influenceRadiusPx, cfg.maxScale,
                watchPoseTmp
            );
            final float folderTargetScale = watchPoseTmp.scale;
            folderBubble.cancelExternalAnimationForDirectTransform();
            folderBubble.setSelectedState(false);
            folderBubble.resetFolderDim();
            folderBubble.setVisibility(View.VISIBLE);
            folderBubble.setTranslationX(watchPoseTmp.visualX - folderBubble.targetX);
            folderBubble.setTranslationY(watchPoseTmp.visualY - folderBubble.targetY);
            folderBubble.setAlpha(watchPoseTmp.edgeAlpha);
            folderBubble.setIconAlpha(cfg.fisheyeZoomAlpha);

            List<PointF> packPoints = CircularHoneycombPacking.calculateFolderHoneycombPoints(
                count, fodCenterX, regionCenterY, childIconSizePx, dpToPx((float) cfg.folderChildMinGapDp), density
            );
            List<Integer> animOrder = FolderChildPacking.buildOrder(
                packPoints, fodCenterX, regionCenterY, -90f, cfg.folderChildOrderMode
            );
            activeFolderKeepAlive = new FolderKeepAliveZone(
                fodCenterX, regionCenterY, packPoints,
                parentIconSizePx, childIconSizePx,
                false, false, 0f, 0f
            );
            float extraMargin = Math.max(childIconSizePx * 2.2f, parentIconSizePx * 2.0f);
            List<PointF> boundsPts = new ArrayList<>(packPoints.size() + 1);
            boundsPts.add(new PointF(fodCenterX, regionCenterY));
            boundsPts.addAll(packPoints);
            folderPanBounds = HoneycombWatchLens.computePanBounds(boundsPts, fodCenterX, regionCenterY, extraMargin);
            folderPanAnchorTouchX = lastTouchX;
            folderPanAnchorTouchY = lastTouchY;
            folderPanX = 0f;
            folderPanY = 0f;

            int take = Math.min(count, packPoints.size());
            List<CircularBubbleView> createdSubs = new ArrayList<>(take);
            for (int i = 0; i < take; i++) {
                ShortcutItem childItem = children.get(i);
                PointF target = packPoints.get(i);
                CircularBubbleView sub = new CircularBubbleView(
                    getContext(), childItem, resolvedStyle, iconSizeInt, systemuiClassLoader, config
                );
                sub.setIsSubBubble(true);
                sub.setGhostLayer(ghostLayer);
                sub.setBlurRadius(componentBlurRadiusDp(HyperOpenConfig.COMPONENT_BUBBLE));
                sub.targetX = target.x;
                sub.targetY = target.y;

                LayoutParams lp = new LayoutParams(iconSizeInt, iconSizeInt);
                lp.leftMargin = (int) (target.x - childIconSizePx / 2f);
                lp.topMargin = (int) (target.y - childIconSizePx / 2f);
                sub.setLayoutParams(lp);
                sub.setTranslationX(fodCenterX - target.x);
                sub.setTranslationY(regionCenterY - target.y);
                sub.setScaleX(Math.max(0.05f, cfg.folderChildStartScale));
                sub.setScaleY(Math.max(0.05f, cfg.folderChildStartScale));
                sub.setAlpha(0f);

                bubblesContainer.addView(sub);
                folderSubBubbles.add(sub);
                createdSubs.add(sub);
                sub.ensureBlurAndRefreshBackground();
            }
            folderBubble.bringToFront();
            watchFolderChildExpanding = true;
            final int expandGen = watchFolderTransitionGen;
            final AtomicInteger stage2Remaining = new AtomicInteger(2);
            final Runnable finishStage2Part = () -> {
                if (stage2Remaining.decrementAndGet() <= 0 && expandGen == watchFolderTransitionGen) {
                    watchFolderChildExpanding = false;
                }
            };
            FolderChildAnimator.playWatchFolderBounceToScale(
                folderBubble, folderTargetScale, cfg, finishStage2Part
            );
            FolderChildAnimator.playWatchExpand(
                createdSubs, fodCenterX, regionCenterY,
                regionRadiusPx, childIconSizePx, influenceRadiusPx,
                cfg, animOrder, finishStage2Part
            );
            return;
        }

        // 其余一级气泡：线性恢复原本大小（鱼眼放大收回 1.0），并在子项展开时长内同步渐变弱化
        for (final CircularBubbleView b : bubbles) {
            if (b != folderBubble) {
                b.animate().setListener(null).setUpdateListener(null).cancel();
                b.prepareExternalScaleTarget(1.0f, false);
                b.animate()
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .setDuration(140)
                    .setInterpolator(new android.view.animation.LinearInterpolator())
                    .setUpdateListener(anim -> b.syncBlurCornerRadiusWithViewScale())
                    .setListener(new AnimatorListenerAdapter() {
                        private boolean canceled = false;
                        private boolean done = false;

                        @Override
                        public void onAnimationCancel(Animator animation) {
                            canceled = true;
                        }

                        @Override
                        public void onAnimationEnd(Animator animation) {
                            if (done) return;
                            done = true;
                            b.animate().setListener(null);
                            b.endExternalScaleAnimation();
                            if (!canceled && !b.isFisheyeScaleActive()) {
                                b.ensureBlurAndRefreshBackground();
                            }
                        }
                    })
                    .start();
                b.animateFolderDim(true, dimDuration, folderBubble::syncGhost);
            } else {
                b.animateFolderDim(false, dimDuration);
            }
        }

        float[] safeBounds = folderSafeBounds();
        FolderChildPacking.Result pack = FolderChildPacking.calculate(
            count,
            folderBubble.targetX,
            folderBubble.targetY,
            fodCenterX,
            fodCenterY,
            safeBounds[0],
            safeBounds[1],
            safeBounds[2],
            safeBounds[3],
            childIconSizePx,
            dpToPx((float) cfg.folderChildMinGapDp),
            density,
            cfg.folderChildDisplayRangeScale,
            cfg.folderChildDirectionMode,
            cfg.folderChildDirectionOffsetDeg,
            cfg.folderChildOrderMode
        );
        float parentIconSizePx = dpToPx((float) cfg.iconSize);
        activeFolderKeepAlive = new FolderKeepAliveZone(
            folderBubble.targetX,
            folderBubble.targetY,
            pack.points,
            parentIconSizePx,
            childIconSizePx,
            isSectorModeActive(),
            hasLastTouch,
            lastTouchX,
            lastTouchY
        );
        List<CircularBubbleView> createdSubs = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {
            ShortcutItem childItem = children.get(i);
            PointF target = pack.points.get(i);
            float targetX = target.x;
            float targetY = target.y;

            CircularBubbleView sub = new CircularBubbleView(
                getContext(), childItem, resolvedStyle, iconSizeInt, systemuiClassLoader, config
            );
            sub.setIsSubBubble(true);
            sub.setGhostLayer(ghostLayer);
            sub.setBlurRadius(componentBlurRadiusDp(HyperOpenConfig.COMPONENT_BUBBLE));
            sub.targetX = targetX;
            sub.targetY = targetY;

            LayoutParams lp = new LayoutParams(iconSizeInt, iconSizeInt);
            lp.leftMargin = (int) (targetX - childIconSizePx / 2f);
            lp.topMargin = (int) (targetY - childIconSizePx / 2f);
            sub.setLayoutParams(lp);

            sub.setTranslationX(folderBubble.targetX - targetX);
            sub.setTranslationY(folderBubble.targetY - targetY);
            sub.setScaleX(Math.max(0.05f, cfg.folderChildStartScale));
            sub.setScaleY(Math.max(0.05f, cfg.folderChildStartScale));
            sub.setAlpha(0f);

            bubblesContainer.addView(sub);
            folderSubBubbles.add(sub);
            createdSubs.add(sub);
            sub.ensureBlurAndRefreshBackground();
        }
        folderBubble.bringToFront();
        FolderChildAnimator.playExpand(createdSubs, folderBubble, cfg, pack.animationOrder);
    }

    /** Apple Watch 平移模式下的文件夹子气泡球面透镜平移与关闭判定 */
    private void handleWatchFolderSubBubbleMove(float touchX, float touchY) {
        if (watchFolderChildExpanding) {
            if (Math.hypot(touchX - folderPanAnchorTouchX, touchY - folderPanAnchorTouchY) < dpToPx(8f)) {
                return;
            }
            watchFolderChildExpanding = false;
        }
        HyperOpenConfig cfg = config != null ? config : new HyperOpenConfig();
        float regionCenterY = fodCenterY - dpToPx(cfg.offsetY);
        float regionRadiusPx = dpToPx(cfg.regionDiameter) / 2f;
        float parentIconSizePx = dpToPx((float) cfg.iconSize);
        float childIconSizePx = dpToPx(cfg.iconSize * cfg.folderChildSizeScale);
        float influenceRadiusPx = dpToPx(cfg.influenceRadius);
        float density = getResources().getDisplayMetrics().density;
        float childSpacingPx = CircularHoneycombPacking.spacingPx(
            childIconSizePx, dpToPx((float) cfg.folderChildMinGapDp), density
        );
        float dampSpan = Math.max(childIconSizePx * 0.75f, regionRadiusPx) * HoneycombWatchLens.DAMPING_SPAN_RATIO;
        if (folderPanBounds == null) {
            List<PointF> subPts = new ArrayList<>(folderSubBubbles.size() + 1);
            subPts.add(new PointF(fodCenterX, regionCenterY));
            for (CircularBubbleView sub : folderSubBubbles) {
                subPts.add(new PointF(sub.targetX, sub.targetY));
            }
            float extraMargin = Math.max(childIconSizePx * 2.2f, parentIconSizePx * 2.0f);
            folderPanBounds = HoneycombWatchLens.computePanBounds(subPts, fodCenterX, regionCenterY, extraMargin);
        }
        folderPanX = HoneycombWatchLens.softClamp(
            (touchX - folderPanAnchorTouchX) * HoneycombWatchLens.PAN_GAIN,
            folderPanBounds.minPanX, folderPanBounds.maxPanX, dampSpan
        );
        folderPanY = HoneycombWatchLens.softClamp(
            (touchY - folderPanAnchorTouchY) * HoneycombWatchLens.PAN_GAIN,
            folderPanBounds.minPanY, folderPanBounds.maxPanY, dampSpan
        );

        CircularBubbleView folder = activeFolderBubble;
        float probeX = fodCenterX - folderPanX;
        float probeY = regionCenterY - folderPanY;
        float[] minSubDistOut = new float[1];
        BubbleInteractionHelper.findNearestBubble(folderSubBubbles, probeX, probeY, minSubDistOut);
        float minSubDist = minSubDistOut[0];
        float folderDist = (float) Math.hypot(folderPanX, folderPanY);
        float folderHitThreshold = HoneycombWatchLens.hitThresholdPx(parentIconSizePx, childSpacingPx);
        boolean hitFolder = (folder != null)
            && FolderKeepAliveZone.isParentFolderHit(folderDist, folderHitThreshold, minSubDist);

        CircularBubbleView hitSub = BubbleInteractionHelper.applyWatchLens(
            folderSubBubbles, folderPanX, folderPanY,
            fodCenterX, regionCenterY,
            regionRadiusPx, childIconSizePx, childSpacingPx, influenceRadiusPx,
            cfg, !hitFolder, watchPoseTmp
        );

        if (folder != null) {
            HoneycombWatchLens.computePose(
                fodCenterX, regionCenterY,
                folderPanX, folderPanY,
                fodCenterX, regionCenterY,
                regionRadiusPx, parentIconSizePx, influenceRadiusPx, cfg.maxScale,
                watchPoseTmp
            );
            folder.cancelExternalAnimationForDirectTransform();
            folder.resetFolderDim();
            folder.setTranslationX(watchPoseTmp.visualX - folder.targetX);
            folder.setTranslationY(watchPoseTmp.visualY - folder.targetY);
            folder.applyScale(watchPoseTmp.scale);
            float folderFocus = FisheyeScale.cosineFactor(folderDist, Math.max(influenceRadiusPx, parentIconSizePx * 0.85f));
            folder.setIconAlpha(cfg.iconAlpha + (cfg.fisheyeZoomAlpha - cfg.iconAlpha) * folderFocus);
            folder.setAlpha(watchPoseTmp.edgeAlpha);
            folder.setVisibility(watchPoseTmp.visible ? View.VISIBLE : View.INVISIBLE);
        }

        if (hitSub != null) {
            cancelFolderCollapseHover();
            if (activeFolderKeepAlive != null) {
                activeFolderKeepAlive.onSubBubbleHit();
            }
            if (watchSelectionRing != null) {
                if (isSelectionRingEnabled()) {
                    watchSelectionRing.setTarget(hitSub);
                    watchSelectionRing.syncPosition();
                } else {
                    watchSelectionRing.clear();
                }
            }
            if (currentSelectedSubBubble != hitSub) {
                if (currentSelectedSubBubble != null) {
                    currentSelectedSubBubble.setSelectedState(false);
                }
                hitSub.setSelectedState(true);
                hitSub.bringToFront();
                currentSelectedSubBubble = hitSub;
                HintTextStyler.apply(headerTitle, hitSub.item, true, config);
                HintTextStyler.apply(headerSubtitle, hitSub.item, false, config);
                triggerSlideHaptic();
            }
        } else if (hitFolder) {
            if (currentSelectedSubBubble != null) {
                currentSelectedSubBubble.setSelectedState(false);
                currentSelectedSubBubble = null;
            }
            if (activeFolderKeepAlive != null && activeFolderKeepAlive.isCollapseArmed()) {
                if (watchSelectionRing != null) {
                    if (isSelectionRingEnabled()) {
                        watchSelectionRing.setTarget(folder);
                        watchSelectionRing.syncPosition();
                    } else {
                        watchSelectionRing.clear();
                    }
                }
                if (!activeFolderSelected) {
                    activeFolderSelected = true;
                    folder.setSelectedState(true);
                    folder.bringToFront();
                    showFolderCollapseHeader(folder);
                    triggerSlideHaptic();
                    removeCallbacks(folderCollapseRunnable);
                    postDelayed(folderCollapseRunnable, FolderKeepAliveZone.resolveHoverDelayMs(cfg.folderHoverDelayMs));
                }
            } else if (watchSelectionRing != null) {
                watchSelectionRing.setTarget(null);
            }
        } else {
            if (activeFolderKeepAlive != null) {
                activeFolderKeepAlive.armCollapse();
            }
            boolean hadSelected = (currentSelectedSubBubble != null) || activeFolderSelected;
            cancelFolderCollapseHover();
            if (currentSelectedSubBubble != null) {
                currentSelectedSubBubble.setSelectedState(false);
                currentSelectedSubBubble = null;
            }
            boolean shouldDismiss = activeFolderKeepAlive != null
                ? activeFolderKeepAlive.shouldDismiss(probeX, probeY)
                : folderDist > Math.max(childIconSizePx * 2.0f, parentIconSizePx * 1.8f);
            if (shouldDismiss) {
                if (watchSelectionRing != null) {
                    watchSelectionRing.clear();
                }
                dismissFolderSubBubbles(true);
                if (currentSelectedBubble != null) {
                    currentSelectedBubble.setSelectedState(false);
                    currentSelectedBubble = null;
                }
                HintTextStyler.reset(headerTitle, true, config);
                HintTextStyler.reset(headerSubtitle, false, config);
                headerTitle.setText(defaultHeaderTitle());
                headerSubtitle.setText(defaultHeaderSubtitle());
                return;
            }
            if (watchSelectionRing != null) {
                watchSelectionRing.setTarget(null);
            }
            if (hadSelected) {
                showFolderEmptyHeader(folder);
            }
        }
    }

    /** 文件夹展开时的子气泡滑动命中与保活区裁决 */
    private void handleFolderSubBubbleMove(float touchX, float touchY) {
        HyperOpenConfig cfg = config != null ? config : new HyperOpenConfig();
        float iconSizePx = dpToPx(cfg.iconSize);
        float influenceRadiusPx = dpToPx(cfg.influenceRadius);
        // 与一级气泡一致的命中阈值
        float threshold = iconSizePx * 0.95f;
        float[] minDistOut = new float[1];
        CircularBubbleView closestSub = BubbleInteractionHelper.findNearestBubble(
                folderSubBubbles, touchX, touchY, minDistOut);
        float minDist = minDistOut[0];

        CircularBubbleView folder = activeFolderBubble;
        float folderDist = (folder != null)
            ? (float) Math.hypot(touchX - folder.targetX, touchY - folder.targetY)
            : Float.MAX_VALUE;
        boolean hitFolder = (folder != null)
            && FolderKeepAliveZone.isParentFolderHit(folderDist, threshold, minDist);
        boolean hitSub = (!hitFolder && closestSub != null && minDist < threshold);

        // 子气泡与一级气泡共用同一份距离型鱼眼缩放与透明度插值
        BubbleInteractionHelper.applyDistanceFisheye(
            folderSubBubbles, touchX, touchY,
            hitFolder ? null : closestSub,
            hitFolder ? Float.MAX_VALUE : minDist,
            influenceRadiusPx, threshold, cfg
        );

        if (hitSub) {
            cancelFolderCollapseHover();
            if (activeFolderKeepAlive != null) {
                activeFolderKeepAlive.onSubBubbleHit();
            }
            if (watchSelectionRing != null) {
                if (isSelectionRingEnabled()) {
                    watchSelectionRing.setTarget(closestSub);
                    watchSelectionRing.syncPosition();
                } else {
                    watchSelectionRing.clear();
                }
            }
            if (currentSelectedSubBubble != closestSub) {
                if (currentSelectedSubBubble != null) {
                    currentSelectedSubBubble.setSelectedState(false);
                }
                closestSub.setSelectedState(true);
                closestSub.bringToFront();
                currentSelectedSubBubble = closestSub;

                HintTextStyler.apply(headerTitle, closestSub.item, true, config);
                HintTextStyler.apply(headerSubtitle, closestSub.item, false, config);
                triggerSlideHaptic();
            }
        } else if (hitFolder) {
            if (currentSelectedSubBubble != null) {
                currentSelectedSubBubble.setSelectedState(false);
                currentSelectedSubBubble = null;
            }
            if (activeFolderKeepAlive != null && activeFolderKeepAlive.isCollapseArmed()) {
                if (watchSelectionRing != null) {
                    if (isSelectionRingEnabled()) {
                        watchSelectionRing.setTarget(folder);
                        watchSelectionRing.syncPosition();
                    } else {
                        watchSelectionRing.clear();
                    }
                }
                if (!activeFolderSelected) {
                    activeFolderSelected = true;
                    folder.setSelectedState(true);
                    folder.bringToFront();
                    showFolderCollapseHeader(folder);
                    triggerSlideHaptic();
                    removeCallbacks(folderCollapseRunnable);
                    postDelayed(folderCollapseRunnable, FolderKeepAliveZone.resolveHoverDelayMs(cfg.folderHoverDelayMs));
                }
            } else if (watchSelectionRing != null) {
                watchSelectionRing.setTarget(null);
            }
        } else {
            if (activeFolderKeepAlive != null) {
                activeFolderKeepAlive.armCollapse();
            }
            boolean hadSelected = (currentSelectedSubBubble != null) || activeFolderSelected;
            cancelFolderCollapseHover();
            if (currentSelectedSubBubble != null) {
                currentSelectedSubBubble.setSelectedState(false);
                currentSelectedSubBubble = null;
            }
            // 检查手指是否仍位于文件夹核心保活区（父图标 + 子项包络 + 连线走廊）或扇区远程护航走廊内
            boolean shouldDismiss;
            if (activeFolderKeepAlive != null) {
                shouldDismiss = activeFolderKeepAlive.shouldDismiss(touchX, touchY);
            } else {
                shouldDismiss = folderDist > iconSizePx * 1.55f;
            }
            if (shouldDismiss) {
                if (watchSelectionRing != null) {
                    watchSelectionRing.clear();
                }
                dismissFolderSubBubbles(true);
                if (currentSelectedBubble != null) {
                    currentSelectedBubble.setSelectedState(false);
                    currentSelectedBubble = null;
                }
                HintTextStyler.reset(headerTitle, true, config);
                HintTextStyler.reset(headerSubtitle, false, config);
                headerTitle.setText("滑动选择快捷方式");
                headerSubtitle.setText("移至目标图标后松手直接打开");
                onFingerMove(touchX, touchY);
                return;
            }
            if (watchSelectionRing != null) {
                watchSelectionRing.setTarget(null);
            }
            if (hadSelected) {
                showFolderEmptyHeader(folder);
            }
        }
    }

    /** 关闭并移除文件夹子气泡；animated=true 时播放向心收拢动画，false 时立即移除 */
    private void dismissFolderSubBubbles(boolean animated) {
        cancelFolderCollapseHover();
        if (!animated && !collapsingSubBubbles.isEmpty()) {
            List<CircularBubbleView> collapsing = new ArrayList<>(collapsingSubBubbles);
            collapsingSubBubbles.clear();
            for (CircularBubbleView sub : collapsing) {
                sub.animate().setListener(null).setUpdateListener(null).cancel();
                sub.endExternalScaleAnimation();
                sub.resetBlur();
                bubblesContainer.removeView(sub);
            }
        }
        if (folderSubBubbles.isEmpty()) return;
        if (watchSelectionRing != null) {
            watchSelectionRing.clear();
        }
        CircularBubbleView folder = activeFolderBubble;
        final java.util.List<CircularBubbleView> subs = new java.util.ArrayList<>(folderSubBubbles);
        folderSubBubbles.clear();
        currentSelectedSubBubble = null;
        activeFolderBubble = null;
        activeFolderKeepAlive = null;
        folderPanBounds = null;
        folderPanX = 0f;
        folderPanY = 0f;
        ghostLayer.setExcludedSource(null);
        boolean watchMode = isHoneycombWatchMode();
        float regionCenterY = config != null ? (fodCenterY - dpToPx(config.offsetY)) : fodCenterY;

        if (watchMode) {
            watchFolderChildExpanding = false;
            final int gen = ++watchFolderTransitionGen;
            if (!animated) {
                for (CircularBubbleView sub : subs) {
                    sub.animate().setListener(null).setUpdateListener(null).cancel();
                    sub.endExternalScaleAnimation();
                    sub.resetBlur();
                    bubblesContainer.removeView(sub);
                }
                android.animation.ValueAnimator anim = rootEmergeAnimator;
                rootEmergeAnimator = null;
                if (anim != null) {
                    anim.cancel();
                }
                rootEmergeProgress = 1f;
                rootEmergeAnchorBubble = null;
                watchFolderCollapsing = false;
                if (folder != null) {
                    folder.setActiveFolderLayer(false);
                    folder.resetFolderDim();
                }
                return;
            }
            collapsingSubBubbles.addAll(subs);
            final float collapseX = folder != null
                ? (folder.getX() + folder.getWidth() / 2f)
                : fodCenterX;
            final float collapseY = folder != null
                ? (folder.getY() + folder.getHeight() / 2f)
                : regionCenterY;
            watchFolderCollapsing = true;
            FolderChildAnimator.playWatchFolderSqueezeOnCollapse(folder, config);
            FolderChildAnimator.playCollapse(subs, collapseX, collapseY, config, () -> {
                for (CircularBubbleView sub : subs) {
                    sub.animate().setListener(null).setUpdateListener(null).cancel();
                    sub.endExternalScaleAnimation();
                    sub.resetBlur();
                    bubblesContainer.removeView(sub);
                    collapsingSubBubbles.remove(sub);
                }
                if (folder != null) {
                    folder.setActiveFolderLayer(false);
                }
                if (gen != watchFolderTransitionGen || isDismissing) {
                    return;
                }
                watchFolderCollapsing = false;
                startWatchRootEmerge(collapseX, collapseY, folder, gen);
            });
            return;
        }

        if (folder != null) {
            folder.setActiveFolderLayer(false);
        }
        if (!animated) {
            for (CircularBubbleView sub : subs) {
                sub.animate().setListener(null).setUpdateListener(null).cancel();
                sub.endExternalScaleAnimation();
                sub.resetBlur();
                bubblesContainer.removeView(sub);
            }
        } else {
            collapsingSubBubbles.addAll(subs);
            float collapseX = folder != null ? folder.targetX : subs.get(0).targetX;
            float collapseY = folder != null ? folder.targetY : subs.get(0).targetY;
            FolderChildAnimator.playCollapse(subs, collapseX, collapseY, config, () -> {
                for (CircularBubbleView sub : subs) {
                    sub.animate().setListener(null).setUpdateListener(null).cancel();
                    sub.endExternalScaleAnimation();
                    sub.resetBlur();
                    bubblesContainer.removeView(sub);
                    collapsingSubBubbles.remove(sub);
                }
            });
        }

        // 恢复一级气泡大小与透明度（含文件夹图标）
        long collapseDuration = Math.max(0L, config != null ? config.folderChildCollapseDurationMs : 140L);
        float targetAlpha = config != null ? config.iconAlpha : 1.0f;
        for (final CircularBubbleView b : bubbles) {
            b.animate().setListener(null).setUpdateListener(null).cancel();
            if (animated) {
                b.prepareExternalScaleTarget(1.0f, false);
                b.animate()
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .setDuration(collapseDuration)
                    .setInterpolator(new android.view.animation.LinearInterpolator())
                    .setUpdateListener(anim -> {
                        b.syncBlurCornerRadiusWithViewScale();
                        b.clearGhost();
                    })
                    .setListener(new AnimatorListenerAdapter() {
                        private boolean canceled = false;
                        private boolean done = false;

                        @Override
                        public void onAnimationCancel(Animator animation) {
                            canceled = true;
                        }

                        @Override
                        public void onAnimationEnd(Animator animation) {
                            if (done) return;
                            done = true;
                            b.animate().setListener(null);
                            b.endExternalScaleAnimation();
                            if (!canceled && !b.isFisheyeScaleActive()) {
                                b.ensureBlurAndRefreshBackground();
                                b.clearGhost();
                            }
                        }
                    })
                    .start();
                b.animateFolderRestore(targetAlpha, collapseDuration);
            } else {
                b.endExternalScaleAnimation();
                b.clearFisheyeTakeover();
                b.applyScale(1.0f);
                b.ensureBlurAndRefreshBackground();
                b.clearGhost();
                b.resetFolderDim();
                b.setIconAlpha(targetAlpha);
            }
        }
    }

    /** 反向阶段二：子项收拢完成后，将根气泡从文件夹位置平滑弹出至实时平移的球面透镜位姿。 */
    private void startWatchRootEmerge(float originX, float originY, CircularBubbleView folder, final int gen) {
        float targetAlpha = config != null ? config.iconAlpha : 1.0f;
        for (CircularBubbleView b : bubbles) {
            b.setActiveFolderLayer(false);
            if (b == folder) {
                b.animateFolderRestore(targetAlpha, 160L);
            } else {
                b.resetFolderDim();
                b.setIconAlpha(targetAlpha);
            }
        }
        android.animation.ValueAnimator oldAnim = rootEmergeAnimator;
        rootEmergeAnimator = null;
        if (oldAnim != null) {
            oldAnim.cancel();
        }
        rootEmergeOriginX = originX;
        rootEmergeOriginY = originY;
        rootEmergeAnchorBubble = folder;
        rootEmergeAnchorStartScale = folder != null ? Math.max(0.1f, folder.getScaleX()) : 1f;
        rootEmergeProgress = 0f;

        final android.animation.ValueAnimator emergeAnim = android.animation.ValueAnimator.ofFloat(0f, 1f);
        emergeAnim.setDuration(260L);
        emergeAnim.setInterpolator(FolderChildAnimator.createWatchSpringInterpolator(0.60f, 1.15f));
        emergeAnim.addUpdateListener(anim -> {
            if (gen != watchFolderTransitionGen || isDismissing) {
                anim.cancel();
                return;
            }
            rootEmergeProgress = (Float) anim.getAnimatedValue();
            applyLiveRootWatchPan(lastTouchX, lastTouchY);
        });
        emergeAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (rootEmergeAnimator == emergeAnim) {
                    rootEmergeAnimator = null;
                    rootEmergeProgress = 1f;
                    rootEmergeAnchorBubble = null;
                    rootEmergeAnchorStartScale = 1f;
                    if (gen == watchFolderTransitionGen && !isDismissing) {
                        CircularBubbleView selected = applyLiveRootWatchPan(lastTouchX, lastTouchY);
                        applyRootSelectionChange(selected);
                    }
                }
            }
        });
        rootEmergeAnimator = emergeAnim;
        emergeAnim.start();
    }

    private int dpToPx(int dp) {
        return (int) TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, dp, getResources().getDisplayMetrics()
        );
    }

    private float[] folderSafeBounds() {
        return BubbleInteractionHelper.computeFolderSafeBounds(this, dpToPx(8));
    }

    private float dpToPx(float dp) {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, dp, getResources().getDisplayMetrics()
        );
    }
}
