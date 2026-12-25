package io.github.qmryqmm.hyperopen.view;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;
import io.github.qmryqmm.hyperopen.factory.HyperOSMaterialFactory;
import io.github.qmryqmm.hyperopen.model.ShortcutItem;
import io.github.qmryqmm.hyperopen.util.BlurRegionSession;
import io.github.qmryqmm.hyperopen.util.BubbleBlurSpec;

/**
 * 单个快捷方式气泡视图，组合玻璃模糊层、光学层、邻居虚影层与中心图标，
 * 支持实时鱼眼缩放、材质热更新与文件夹展开压暗动画。
 */
public class CircularBubbleView extends FrameLayout {

    private static final float FOLDER_DIM_RATIO = 0.25f;

    public final ShortcutItem item;
    public float targetX;
    public float targetY;
    public float currentScale = 1.0f;
    private float fisheyeScale = 1.0f;
    private float baseIconAlpha = 1.0f;
    private float folderDimProgress = 0f;
    @Nullable
    private ValueAnimator folderDimAnimator;
    private boolean isSelected = false;
    /** 外部 ViewPropertyAnimator 是否正在驱动缩放（防止与实时鱼眼互搏） */
    private boolean externalScaleAnimating = false;
    /** 外部缩放动画是否包含入场位移/透明度（被打断时需同步归位） */
    private boolean externalScaleIncludesExpandTransform = false;
    /** 外部动画期间实时鱼眼是否已接管缩放（避免结束回调弹回 1.0x） */
    private boolean fisheyeTookOverScale = false;

    private int activeStyle;
    private final int sizePx;
    private float blurRadiusDp;
    private boolean bubbleBgEnabled;
    private int paddingPercent;
    /** 气泡区域压暗原始值（气泡材质关闭时实际应用为 0） */
    private float dimAlpha;
    private int cornerRadiusPercent;
    /** 内部配置快照，热更新时经 updateConfig 整体替换 */
    private HyperOpenConfig config;
    /** 上次应用的配置签名 */
    private long lastConfigSignature;
    /** 上次应用的图标配置签名（裁切/圆角/底垫变更时才重建图标） */
    private long lastIconConfigSignature;
    private final ImageView iconView;
    /** 玻璃背景底层承载视图（高斯回退绘制 BackgroundBlurDrawable） */
    private final BlurCarrierView blurCarrierView;
    /** 光学层承载视图（背景为 CircularBubbleDrawable，柔光模式承载原生 MiGlass） */
    private final View opticView;
    /** 幻影视图：采样除自身外邻居气泡的磨砂虚影 */
    private final GhostView ghostView;
    IconGhostLayer ghostLayer;
    RenderNode ghostNode;
    float ghostSizePx;
    long ghostRecordSignature;
    boolean ghostRecordValid;
    private int iconLoadGeneration = 0;
    private final Path ghostClipPath = new Path();
    private final Rect ghostDrawableBounds = new Rect();
    /** 是否为文件夹展开后的二级子气泡（子气泡基准 Z 轴高于未激活一级图标） */
    private boolean isSubBubble = false;
    /** 是否为当前已展开的父文件夹图标（与二级子气泡共享文件夹基准 Z 轴，支持选中置顶） */
    private boolean isActiveFolderLayer = false;

    @NonNull
    private final HyperOSMaterialFactory.CircularBubbleDrawable opticDrawable;
    /** 系统级背景模糊统一会话（与圆形视界底衬 / 顶部提示胶囊共用同一生命周期实现） */
    @NonNull
    private final BlurRegionSession blurSession = new BlurRegionSession();
    /** 上次同步到 blur region 的缩放；平移动画不重复重绘模糊载体 */
    private float lastBlurGeometryScale = -1f;
    private boolean systemBlurEnabled = true;
    /** 记录 opticView 当前是否实际挂载了系统原生玻璃，避免未挂载时反复反射 clearGlass */
    private boolean opticGlassApplied = false;

    public CircularBubbleView(@NonNull Context context, ShortcutItem item, int style, int sizePx, ClassLoader classLoader, HyperOpenConfig config) {
        this(context, item, style, sizePx, classLoader, config, true);
    }

    public CircularBubbleView(@NonNull Context context, ShortcutItem item, int style, int sizePx, ClassLoader classLoader, HyperOpenConfig config, boolean systemBlurEnabled) {
        super(context);
        this.systemBlurEnabled = systemBlurEnabled;
        this.item = item;
        this.activeStyle = style;
        this.sizePx = sizePx;
        this.config = config;
        // 材质参数统一走 HyperOpenConfig 组件级解析（柔光磨砂浓度驱动模糊半径、跟随全局等）
        this.blurRadiusDp = config != null ? config.effectiveBlurRadiusDp(HyperOpenConfig.COMPONENT_BUBBLE) : 25f;
        this.bubbleBgEnabled = config != null ? config.showBubbleBg : true;
        this.paddingPercent = config != null ? config.bubblePaddingPercent : 18;
        this.cornerRadiusPercent = config != null ? Math.max(0, Math.min(50, config.iconCornerRadius)) : 50;

        this.opticDrawable = new HyperOSMaterialFactory.CircularBubbleDrawable(
            activeStyle, item.tintColor, isSelected
        );
        this.opticDrawable.setGlassParams(glassParams());
        this.dimAlpha = config != null ? config.effectiveDimAlpha(HyperOpenConfig.COMPONENT_BUBBLE) : 0f;
        this.opticDrawable.setDimAlpha(this.dimAlpha);
        this.opticDrawable.setCornerRadiusPercent(this.cornerRadiusPercent);

        setLayoutParams(new LayoutParams(sizePx, sizePx));
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                int w = view.getWidth() > 0 ? view.getWidth() : sizePx;
                int h = view.getHeight() > 0 ? view.getHeight() : sizePx;
                float corner = BubbleBlurSpec.cornerRadiusPx(Math.min(w, h), cornerRadiusPercent);
                outline.setRoundRect(0, 0, w, h, corner);
            }
        });
        setClipToOutline(true);
        setClipChildren(false);
        setClipToPadding(false);

        // 0. 玻璃背景底层承载视图（仅高斯回退使用；原生 MiGlass 仍挂在 opticView）
        blurCarrierView = new BlurCarrierView(context);
        LayoutParams blurLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        blurLp.gravity = Gravity.CENTER;
        addView(blurCarrierView, blurLp);

        // 1. 幻影视图：采样邻居气泡的磨砂虚影，最终输出由根层圆角 Outline 裁切
        ghostView = new GhostView(context);
        ghostView.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                int w = view.getWidth() > 0 ? view.getWidth() : sizePx;
                int h = view.getHeight() > 0 ? view.getHeight() : sizePx;
                float corner = BubbleBlurSpec.cornerRadiusPx(Math.min(w, h), cornerRadiusPercent);
                outline.setRoundRect(0, 0, w, h, corner);
            }
        });
        ghostView.setClipToOutline(true);
        LayoutParams ghostLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        ghostLp.gravity = Gravity.CENTER;
        addView(ghostView, ghostLp);

        // 2. 光学层承载 View：背景挂 CircularBubbleDrawable，并设置圆角 Outline 供系统原生柔光玻璃 SDF 读取
        opticView = new View(context);
        opticView.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                int w = view.getWidth() > 0 ? view.getWidth() : sizePx;
                int h = view.getHeight() > 0 ? view.getHeight() : sizePx;
                float corner = BubbleBlurSpec.cornerRadiusPx(Math.min(w, h), cornerRadiusPercent);
                outline.setRoundRect(0, 0, w, h, corner);
            }
        });
        opticView.setClipToOutline(true);
        opticView.setBackground(opticDrawable);
        LayoutParams opticLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        opticLp.gravity = Gravity.CENTER;
        addView(opticView, opticLp);

        // 应用与圆形视界底衬统一的光学材质与背景模糊
        refreshBackground();

        // 中心图标
        iconView = new ImageView(context);
        iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        applyIconPadding();

        LayoutParams iconLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        iconLp.gravity = Gravity.CENTER;
        addView(iconView, iconLp);

        // 应用图标透明度
        float initAlpha = Math.max(0f, Math.min(1f, config != null ? config.iconAlpha : 1.0f));
        this.baseIconAlpha = initAlpha;
        this.folderDimProgress = 0f;
        iconView.setAlpha(initAlpha);
        opticDrawable.setAlpha(Math.round(initAlpha * 255f));

        // 绑定图标 (优先从包名解析应用图标，或使用默认彩色矢量图形)
        loadItemIcon();

        this.lastConfigSignature = config != null ? configSignature(config, this.blurRadiusDp) : 0L;
        this.lastIconConfigSignature = config != null ? iconConfigSignature(config) : 0L;
    }

    public CircularBubbleView(@NonNull Context context, ShortcutItem item, int style, int sizePx, ClassLoader classLoader) {
        this(context, item, style, sizePx, classLoader, null);
    }

    /**
     * 替换内部配置并热刷新渲染参数，通过 configSignature 短路未变更的重组调用。
     */
    public void updateConfig(@NonNull HyperOpenConfig newConfig) {
        updateConfig(newConfig, newConfig.effectiveBlurRadiusDp(HyperOpenConfig.COMPONENT_BUBBLE), false);
    }

    /** 批量配置热更新；forceRefreshBackground=true 时即使签名未变也强制刷新模糊背景 */
    public void updateConfig(@NonNull HyperOpenConfig newConfig, float resolvedBlurRadiusDp, boolean forceRefreshBackground) {
        float clampedBlurDp = Math.max(0f, resolvedBlurRadiusDp);
        long sig = configSignature(newConfig, clampedBlurDp);
        long iconSig = iconConfigSignature(newConfig);
        this.config = newConfig;
        boolean sigChanged = (sig != lastConfigSignature);
        boolean iconChanged = (iconSig != lastIconConfigSignature);
        if (!sigChanged && !iconChanged) {
            setIconAlpha(newConfig.iconAlpha);
            if (forceRefreshBackground) {
                ensureBlurAndRefreshBackground();
            }
            return;
        }
        lastConfigSignature = sig;
        this.activeStyle = HyperOSMaterialFactory.resolveActiveStyle(getContext(), newConfig.materialStyle);
        this.blurRadiusDp = clampedBlurDp;
        this.bubbleBgEnabled = newConfig.showBubbleBg;
        this.paddingPercent = newConfig.bubblePaddingPercent;
        this.dimAlpha = newConfig.effectiveDimAlpha(HyperOpenConfig.COMPONENT_BUBBLE);
        int newCorner = Math.max(0, Math.min(50, newConfig.iconCornerRadius));
        boolean cornerChanged = (this.cornerRadiusPercent != newCorner);
        this.cornerRadiusPercent = newCorner;
        opticDrawable.setStyle(activeStyle);
        opticDrawable.setCornerRadiusPercent(this.cornerRadiusPercent);
        if (cornerChanged || sigChanged) {
            invalidateOutline();
            if (opticView != null) {
                opticView.invalidateOutline();
            }
            if (ghostView != null) {
                ghostView.invalidateOutline();
            }
        }
        applyIconPadding();
        if (iconChanged) {
            lastIconConfigSignature = iconSig;
            loadItemIcon();
        }
        setIconAlpha(newConfig.iconAlpha);
        ensureBlurAndRefreshBackground();
    }

    /** 影响本气泡渲染的配置字段签名（模糊/压暗/磨砂/玻璃/留白/圆角/透明度/图标裁切与底垫） */
    private static long configSignature(@NonNull HyperOpenConfig c, float effectiveBlurDp) {
        long h = 17;
        h = h * 31 + c.materialStyle;
        h = h * 31 + Float.floatToIntBits(effectiveBlurDp);
        h = h * 31 + c.bubbleBlurRadius;
        h = h * 31 + Float.floatToIntBits(c.bubbleDimAlpha);
        h = h * 31 + (c.bubbleMaterialFollowGlobal ? 1 : 0);
        h = h * 31 + c.globalBlurRadius;
        h = h * 31 + Float.floatToIntBits(c.globalDimAlpha);
        h = h * 31 + Float.floatToIntBits(c.bubbleGlassMatteAlpha);
        h = h * 31 + c.glassPreset;
        h = h * 31 + Float.floatToIntBits(c.glassRefractIor);
        h = h * 31 + Float.floatToIntBits(c.glassThickness);
        h = h * 31 + Float.floatToIntBits(c.glassSpecular);
        h = h * 31 + Float.floatToIntBits(c.glassMatteAlpha);
        h = h * 31 + Float.floatToIntBits(c.glassBorderLight);
        h = h * 31 + Float.floatToIntBits(c.glassBackgroundSaturation);
        h = h * 31 + Float.floatToIntBits(c.glassBackgroundBrightness);
        h = h * 31 + Float.floatToIntBits(c.glassBackgroundBurn);
        h = h * 31 + Float.floatToIntBits(c.glassMatteWhiteMix);
        h = h * 31 + Float.floatToIntBits(c.glassMatteColorMix);
        h = h * 31 + Float.floatToIntBits(c.glassMatteColorPower);
        h = h * 31 + Float.floatToIntBits(c.glassEdgeRange);
        h = h * 31 + Float.floatToIntBits(c.glassEdgePower);
        h = h * 31 + Float.floatToIntBits(c.glassReflectOffset);
        h = h * 31 + (c.showBubbleBg ? 1 : 0);
        h = h * 31 + c.bubblePaddingPercent;
        h = h * 31 + c.iconCornerRadius;
        h = h * 31 + Float.floatToIntBits(c.iconAlpha);
        h = h * 31 + c.appIconCropMode;
        h = h * 31 + (c.glyphPadEnabled ? 1 : 0);
        h = h * 31 + c.glyphPadColor;
        h = h * 31 + c.glyphPadMode;
        return h;
    }

    /** 仅影响图标位图裁切与矢量底垫的配置字段签名 */
    private static long iconConfigSignature(@NonNull HyperOpenConfig c) {
        long h = 17;
        h = h * 31 + Math.max(0, Math.min(50, c.iconCornerRadius));
        h = h * 31 + c.appIconCropMode;
        h = h * 31 + (c.glyphPadEnabled ? 1 : 0);
        h = h * 31 + c.glyphPadColor;
        h = h * 31 + c.glyphPadMode;
        return h;
    }

    /** 控制是否启用窗口级 BackgroundBlurDrawable（列表卡片关闭以防逐项触发全屏模糊） */
    public void setSystemBlurEnabled(boolean enabled) {
        if (this.systemBlurEnabled != enabled) {
            this.systemBlurEnabled = enabled;
            if (!enabled) {
                blurSession.release();
            }
            ensureBlurAndRefreshBackground();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (systemBlurEnabled) {
            post(this::ensureBlurAndRefreshBackground);
        }
    }

    private void clearOpticGlassIfApplied() {
        if (opticGlassApplied && opticView != null) {
            HyperOSMaterialFactory.SystemNativeGlassAdapter.clearGlass(opticView);
            opticGlassApplied = false;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelFolderDimAnimator();
        releaseGhostNode();
        if (ghostView != null) {
            ghostView.clearBlurEffect();
            ghostView.hasDrawnGhost = false;
        }
        clearOpticGlassIfApplied();
        blurSession.release();
        if (blurCarrierView != null) {
            blurCarrierView.setVisibility(GONE);
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0 && systemBlurEnabled && (w != oldw || h != oldh)) {
            ensureBlurAndRefreshBackground();
        }
    }

    private void applyIconPadding() {
        int effectivePadding = bubbleBgEnabled ? Math.max(0, Math.min(40, paddingPercent)) : 0;
        int iconPadding = (int) (sizePx * (effectivePadding / 100f));
        iconView.setPadding(iconPadding, iconPadding, iconPadding, iconPadding);
    }

    /** 组件级统一材质参数（玻璃光学 + 磨砂浓度，与圆形视界底衬 / 顶部提示胶囊同源） */
    private HyperOSMaterialFactory.GlassParams glassParams() {
        if (config != null) {
            return config.glassParamsFor(HyperOpenConfig.COMPONENT_BUBBLE);
        }
        return HyperOSMaterialFactory.GlassParams.fromConfig(null);
    }

    private int getBlurRadiusPx() {
        if (!systemBlurEnabled || !BubbleBlurSpec.isEnabled(blurRadiusDp, bubbleBgEnabled)) return 0;
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, blurRadiusDp, getResources().getDisplayMetrics()
        ));
    }

    /** 确保硬件背景模糊已挂载并与光学层合成为圆形气泡背景 */
    public void ensureBlurAndRefreshBackground() {
        refreshBackground();
    }

    private void refreshBackground() {
        int resolved = HyperOSMaterialFactory.resolveActiveStyle(getContext(), activeStyle);
        this.activeStyle = resolved;
        HyperOSMaterialFactory.GlassParams glassParams = glassParams();
        opticDrawable.setStyle(activeStyle);
        opticDrawable.setGlassParams(glassParams);
        opticDrawable.setSelected(isSelected);
        opticDrawable.setCornerRadiusPercent(cornerRadiusPercent);
        applyEffectiveDim();

        if (getBackground() != null) {
            setBackground(null);
        }

        if (!bubbleBgEnabled) {
            // 气泡材质已关闭：不绘制气泡底衬，模糊与压暗一并停用，仅保留图标
            blurSession.release();
            if (blurCarrierView != null) {
                blurCarrierView.setVisibility(GONE);
            }
            clearOpticGlassIfApplied();
            if (opticView != null) {
                opticDrawable.setNativeGlassActive(false);
                opticView.setVisibility(GONE);
            }
            return;
        }
        if (opticView != null) {
            opticView.setVisibility(VISIBLE);
            opticView.invalidateOutline();
        }

        int blurPx = getBlurRadiusPx();
        int w = getWidth() > 0 ? getWidth() : sizePx;
        int h = getHeight() > 0 ? getHeight() : sizePx;

        // 模式 A：系统原生柔光玻璃
        if (activeStyle == HyperOSMaterialFactory.STYLE_SOFT_GLASS
                && HyperOSMaterialFactory.isSoftGlassSupported()
                && opticView != null && blurCarrierView != null) {
            blurSession.release();
            boolean applied = false;
            if (systemBlurEnabled) {
                applied = HyperOSMaterialFactory.SystemNativeGlassAdapter.applyGlass(
                    opticView, glassParams, Math.max(15, blurPx), w, h
                );
                if (applied) {
                    opticGlassApplied = true;
                } else {
                    clearOpticGlassIfApplied();
                }
            } else {
                clearOpticGlassIfApplied();
            }
            opticDrawable.setNativeGlassActive(applied);
            blurCarrierView.setVisibility(GONE);
            if (applied) {
                if (opticView.getBackground() != null) {
                    opticView.setBackground(null);
                }
                if (opticView.getForeground() != opticDrawable) {
                    opticView.setForeground(opticDrawable);
                }
            } else {
                restoreOpticDrawableLayer();
            }
            opticView.invalidate();
            return;
        }

        // 模式 B：高斯模糊回退（BlurCarrierView 逆缩放至 1.0 物理坐标系）
        clearOpticGlassIfApplied();
        if (opticView != null) {
            restoreOpticDrawableLayer();
        }
        opticDrawable.setNativeGlassActive(false);

        if (!isAttachedToWindow() || !isShown()) {
            blurSession.release();
            if (blurCarrierView != null) {
                blurCarrierView.setVisibility(GONE);
            }
        } else if (blurPx > 0 && blurCarrierView != null) {
            int tint = HyperOSMaterialFactory.getUnifiedBlurTint(activeStyle, glassParams);
            float s = Math.max(0.01f, getScaleX());
            int halfW = Math.round(w * s / 2f);
            int halfH = Math.round(h * s / 2f);
            Rect initBounds = new Rect(-halfW, -halfH, halfW, halfH);
            float initCorner = BubbleBlurSpec.scaledCornerRadiusPx(Math.min(w, h), cornerRadiusPercent, s);
            Drawable blur = blurSession.ensureFor(blurCarrierView, initBounds, initCorner, blurPx, tint);
            if (blur != null) {
                blur.setCallback(blurCarrierView);
                blurCarrierView.setVisibility(VISIBLE);
                blurCarrierView.invalidate();
            } else {
                blurCarrierView.setVisibility(GONE);
            }
        } else {
            blurSession.release();
            if (blurCarrierView != null) {
                blurCarrierView.setVisibility(GONE);
            }
        }
    }

    private void restoreOpticDrawableLayer() {
        if (opticView == null) return;
        if (opticView.getForeground() != null) {
            opticView.setForeground(null);
        }
        if (opticView.getBackground() != opticDrawable) {
            opticView.setBackground(opticDrawable);
        }
    }

    public void setMaterialStyle(int style) {
        int resolved = HyperOSMaterialFactory.resolveActiveStyle(getContext(), style);
        if (this.activeStyle != resolved) {
            this.activeStyle = resolved;
            opticDrawable.setStyle(resolved);
            ensureBlurAndRefreshBackground();
        }
    }

    /** 气泡留白区域背景压暗 (0.0 ~ 1.0)；留白 0%（气泡关闭）时实际应用为 0 */
    public void setDimAlpha(float alpha) {
        if (Math.abs(this.dimAlpha - alpha) > 0.001f) {
            this.dimAlpha = alpha;
            applyEffectiveDim();
        }
    }

    /** 按气泡开关应用压暗：气泡材质关闭时压暗跟随停用 */
    private void applyEffectiveDim() {
        opticDrawable.setDimAlpha(bubbleBgEnabled ? dimAlpha : 0f);
    }

    public void setBlurRadius(float radiusDp) {
        float clamped = Math.max(0f, radiusDp);
        if (Math.abs(this.blurRadiusDp - clamped) > 0.01f) {
            this.blurRadiusDp = clamped;
            if (this.config != null) {
                this.lastConfigSignature = configSignature(this.config, this.blurRadiusDp);
            }
            ensureBlurAndRefreshBackground();
        }
    }

    public void setBubbleBgEnabled(boolean enabled) {
        if (this.bubbleBgEnabled != enabled) {
            this.bubbleBgEnabled = enabled;
            applyIconPadding();
            invalidate();
            ensureBlurAndRefreshBackground();
        }
    }

    public void setBubblePaddingPercent(int percent) {
        if (this.paddingPercent != percent) {
            this.paddingPercent = percent;
            applyIconPadding();
            invalidate();
        }
    }

    public void setCornerRadiusPercent(int percent) {
        int clamped = Math.max(0, Math.min(50, percent));
        if (this.cornerRadiusPercent != clamped) {
            this.cornerRadiusPercent = clamped;
            opticDrawable.setCornerRadiusPercent(clamped);
            invalidateOutline();
            if (opticView != null) {
                opticView.invalidateOutline();
            }
            if (ghostView != null) {
                ghostView.invalidateOutline();
            }
            loadItemIcon();
            ensureBlurAndRefreshBackground();
        }
    }

    public int getCornerRadiusPercent() {
        return cornerRadiusPercent;
    }

    public void resetBlur() {
        animate().setListener(null).setUpdateListener(null).cancel();
        endExternalScaleAnimation();
        this.fisheyeTookOverScale = false;
        resetFolderDim();
        this.isActiveFolderLayer = false;
        this.isSelected = false;
        this.fisheyeScale = 1.0f;
        this.currentScale = 1.0f;
        setScaleX(1.0f);
        setScaleY(1.0f);
        updateTranslationZ();
        opticDrawable.setSelected(false);
        blurSession.release();
        if (blurCarrierView != null) {
            blurCarrierView.setVisibility(GONE);
        }
        clearOpticGlassIfApplied();
        if (opticView != null) {
            opticDrawable.setNativeGlassActive(false);
        }
        releaseGhostNode();
        if (ghostView != null) {
            ghostView.clearBlurEffect();
            ghostView.hasDrawnGhost = false;
            ghostView.invalidate();
        }
    }

    private void releaseGhostNode() {
        ghostRecordValid = false;
        ghostRecordSignature = 0L;
        if (ghostNode != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ghostNode.discardDisplayList();
            }
            ghostNode = null;
            ghostSizePx = 0f;
        }
    }

    public void setIconAlpha(float alpha) {
        this.baseIconAlpha = Math.max(0f, Math.min(1f, alpha));
        applyEffectiveIconAlpha();
    }

    public float getIconAlpha() {
        return iconView != null ? iconView.getAlpha() : computeEffectiveIconAlpha();
    }

    private float computeFolderDimTargetAlpha() {
        float neutralAlpha = config != null ? Math.max(0f, Math.min(1f, config.iconAlpha)) : 1.0f;
        return Math.max(0f, Math.min(1f, neutralAlpha * FOLDER_DIM_RATIO));
    }

    private float computeEffectiveIconAlpha() {
        if (folderDimProgress <= 0.0005f) {
            return baseIconAlpha;
        }
        float dimTarget = computeFolderDimTargetAlpha();
        return Math.max(0f, Math.min(1f, baseIconAlpha + (dimTarget - baseIconAlpha) * folderDimProgress));
    }

    private void applyEffectiveIconAlpha() {
        float effective = computeEffectiveIconAlpha();
        if (iconView != null && Math.abs(iconView.getAlpha() - effective) > 0.001f) {
            iconView.setAlpha(effective);
            opticDrawable.setAlpha(Math.round(effective * 255f));
            opticDrawable.invalidateSelf();
        }
    }

    private void cancelFolderDimAnimator() {
        ValueAnimator animator = folderDimAnimator;
        folderDimAnimator = null;
        if (animator != null) {
            animator.cancel();
        }
    }

    private void startFolderDimAnimator(float from, float to, long durationMs, @Nullable Runnable onFrame) {
        final ValueAnimator animator = ValueAnimator.ofFloat(from, to);
        long actualDuration = Math.max(1L, Math.round(durationMs * Math.abs(to - from)));
        animator.setDuration(actualDuration);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(animation -> {
            folderDimProgress = (Float) animation.getAnimatedValue();
            applyEffectiveIconAlpha();
            if (onFrame != null) {
                onFrame.run();
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (folderDimAnimator == animator) {
                    folderDimAnimator = null;
                }
            }
        });
        folderDimAnimator = animator;
        animator.start();
    }

    /** 文件夹展开/关闭时驱动独立压暗进度 (0f..1f)，避免与每帧鱼眼 baseIconAlpha 互相覆写。 */
    public void animateFolderDim(boolean dimmed, long durationMs) {
        animateFolderDim(dimmed, durationMs, null);
    }

    public void animateFolderDim(boolean dimmed, long durationMs, @Nullable Runnable onFrame) {
        float targetProgress = dimmed ? 1f : 0f;
        cancelFolderDimAnimator();
        if (durationMs <= 0L || Math.abs(folderDimProgress - targetProgress) <= 0.001f) {
            folderDimProgress = targetProgress;
            applyEffectiveIconAlpha();
            if (onFrame != null) {
                onFrame.run();
            }
            return;
        }
        startFolderDimAnimator(folderDimProgress, targetProgress, durationMs, onFrame);
    }

    /** 关闭恢复时从当前有效透明度反解连续起点，确保改写 baseIconAlpha 或打断展开时零跳变。 */
    public void animateFolderRestore(float targetBaseAlpha, long durationMs) {
        float prevEffective = computeEffectiveIconAlpha();
        this.baseIconAlpha = Math.max(0f, Math.min(1f, targetBaseAlpha));
        cancelFolderDimAnimator();
        if (durationMs <= 0L) {
            folderDimProgress = 0f;
            applyEffectiveIconAlpha();
            return;
        }
        float dimTarget = computeFolderDimTargetAlpha();
        float denom = baseIconAlpha - dimTarget;
        float startProgress = Math.abs(denom) > 0.001f
            ? Math.max(0f, Math.min(1f, (baseIconAlpha - prevEffective) / denom))
            : 0f;
        folderDimProgress = startProgress;
        applyEffectiveIconAlpha();
        if (startProgress <= 0.001f) {
            folderDimProgress = 0f;
            applyEffectiveIconAlpha();
            return;
        }
        startFolderDimAnimator(startProgress, 0f, durationMs, null);
    }

    /** 立即取消压暗动画并归零 folderDimProgress，恢复至当前 baseIconAlpha。 */
    public void resetFolderDim() {
        cancelFolderDimAnimator();
        if (folderDimProgress != 0f) {
            folderDimProgress = 0f;
            applyEffectiveIconAlpha();
        }
    }

    /** 设置选中视觉态（同步抬升 Z 轴，确保选中项始终位于同层其他图标之上） */
    public void setSelectedState(boolean selected) {
        if (this.isSelected != selected) {
            this.isSelected = selected;
            opticDrawable.setSelected(selected);
            updateTranslationZ();
            if (ghostView != null) {
                ghostView.invalidate();
            }
        }
    }

    /** 标记外部 ViewPropertyAnimator 开始驱动缩放；includesExpandTransform=true 时被打断会复位位移与透明度 */
    public void beginExternalScaleAnimation(boolean includesExpandTransform) {
        this.externalScaleAnimating = true;
        this.externalScaleIncludesExpandTransform = includesExpandTransform;
        this.fisheyeTookOverScale = false;
    }

    /** 预设外部缩放目标倍率以同步内部基准，避免同帧鱼眼调用误打断动画 */
    public void prepareExternalScaleTarget(float targetScale, boolean includesExpandTransform) {
        this.fisheyeScale = targetScale;
        this.currentScale = targetScale;
        this.externalScaleAnimating = true;
        this.externalScaleIncludesExpandTransform = includesExpandTransform;
        this.fisheyeTookOverScale = false;
    }

    /** 结束外部缩放动画追踪状态。 */
    public void endExternalScaleAnimation() {
        this.externalScaleAnimating = false;
        this.externalScaleIncludesExpandTransform = false;
    }

    /** 当前气泡是否正处于活跃的触摸选中或鱼眼放大接管态。 */
    public boolean isFisheyeScaleActive() {
        return fisheyeTookOverScale || isSelected || fisheyeScale > 1.005f;
    }

    /** 退出触摸态/显式复位时清除鱼眼接管标记。 */
    public void clearFisheyeTakeover() {
        this.fisheyeTookOverScale = false;
    }

    /** 取消外部属性动画但不重置 translation/alpha，供球面透镜等直接变换路径接管。 */
    public void cancelExternalAnimationForDirectTransform() {
        if (externalScaleAnimating) {
            fisheyeTookOverScale = true;
            externalScaleAnimating = false;
            externalScaleIncludesExpandTransform = false;
            animate().setListener(null).setUpdateListener(null).cancel();
        }
    }

    public void applyScale(float scale) {
        boolean scaleChanged = Math.abs(this.fisheyeScale - scale) > 0.0005f;
        if (externalScaleAnimating) {
            if (!scaleChanged) {
                return;
            }
            fisheyeTookOverScale = true;
            boolean restoreExpandTransform = externalScaleIncludesExpandTransform;
            externalScaleAnimating = false;
            externalScaleIncludesExpandTransform = false;
            animate().setListener(null).setUpdateListener(null).cancel();
            if (restoreExpandTransform) {
                setTranslationX(0f);
                setTranslationY(0f);
                setAlpha(1f);
            }
        }
        if (scaleChanged || Math.abs(getScaleX() - scale) > 0.0005f) {
            this.fisheyeScale = scale;
            applyEffectiveScale();
        }
    }

    private void applyEffectiveScale() {
        if (Math.abs(this.currentScale - fisheyeScale) > 0.0005f || Math.abs(getScaleX() - fisheyeScale) > 0.0005f) {
            this.currentScale = fisheyeScale;
            setScaleX(fisheyeScale);
            setScaleY(fisheyeScale);
            // 统一三层 Z 轴：未激活根层 < 展开文件夹层（父/子共享） < 当前选中项
            updateTranslationZ();
            // 同步模糊圆角，使 blur region 随 View 缩放贴合图标边缘
            syncBlurCornerRadiusWithViewScale();
            // 仅在需要虚影或清除旧虚影时失效，避免常规微调触发昂贵重绘
            if (ghostView != null && (isSubBubble
                    || isActiveFolderLayer
                    || fisheyeScale > 1.005f
                    || ghostView.hasActiveGhost())) {
                ghostView.invalidate();
            }
        }
    }

    /** 仅在缩放变化时触发 BlurCarrierView 重绘以同步模糊几何，纯平移动画不重复绘制 */
    public void syncBlurCornerRadiusWithViewScale() {
        if (externalScaleAnimating) {
            updateTranslationZ();
        }
        float scale = Math.max(0.01f, getScaleX());
        if (blurCarrierView != null
                && blurCarrierView.getVisibility() == VISIBLE
                && blurSession.isActive()
                && Math.abs(scale - lastBlurGeometryScale) > 0.002f) {
            blurCarrierView.invalidate();
        }
    }

    public void loadItemIcon() {
        iconLoadGeneration++;
        ghostRecordValid = false;
        // 统一由 IconGlyphFactory 解析，传入当前实时配置（裁切模式、Miuix 底垫及颜色等）
        Drawable d = IconGlyphFactory.resolve(getContext(), item, config);
        iconView.setImageDrawable(d);
        iconView.setColorFilter(null);
        if (d != null) {
            d.setCallback(iconView);
        }
        iconView.requestLayout();
        iconView.invalidate();
        invalidate();
    }

    /** 注入幻影层（容器持有、三载体玻璃层共用）；列表卡片等无重叠场景传 null 即可 */
    public void setGhostLayer(@Nullable IconGhostLayer layer) {
        if (this.ghostLayer == layer) return;
        this.ghostLayer = layer;
        if (ghostView != null) {
            ghostView.invalidate();
        }
    }

    /** 标记是否为文件夹展开后的子气泡（置于未激活一级图标上方） */
    public void setIsSubBubble(boolean isSub) {
        this.isSubBubble = isSub;
        updateTranslationZ();
    }

    /** 标记是否为当前已展开的父文件夹图标，使其与子气泡共享基准 Z 轴并可随选中置顶 */
    public void setActiveFolderLayer(boolean active) {
        if (this.isActiveFolderLayer != active) {
            this.isActiveFolderLayer = active;
            updateTranslationZ();
            if (ghostView != null) {
                ghostView.invalidate();
            }
        }
    }

    private void updateTranslationZ() {
        float effectiveScale = externalScaleAnimating ? getScaleX() : fisheyeScale;
        setTranslationZ(BubbleBlurSpec.computeTranslationZ(
                isSubBubble || isActiveFolderLayer, effectiveScale, isSelected
        ));
    }

    /** 显式清空幻影视图的硬件模糊滤镜与画面内容，消除残影 */
    public void clearGhost() {
        releaseGhostNode();
        if (ghostView != null) {
            ghostView.clearBlurEffect();
            ghostView.hasDrawnGhost = false;
            ghostView.invalidate();
        }
    }

    /** 驱动幻影视图同步重绘（动画展开/缩放过程逐帧调用） */
    public void syncGhost() {
        if (ghostView != null) {
            ghostView.invalidate();
        }
    }

    /** 供 IconGhostLayer 录制的完整视觉内容（光学层 + 图标），刻意排除幻影与背景模糊以防递归 */
    void drawVisualForGhost(@NonNull Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        canvas.save();
        float corner = BubbleBlurSpec.cornerRadiusPx(Math.min(w, h), cornerRadiusPercent);
        ghostClipPath.reset();
        ghostClipPath.addRoundRect(0f, 0f, (float) w, (float) h, corner, corner, Path.Direction.CW);
        canvas.clipPath(ghostClipPath);

        // 1. 光学层（底衬 + 磨砂 + 边框）：直接绘制 opticDrawable，规避硬件加速 View 跨树 draw 的约束
        if (bubbleBgEnabled && opticDrawable != null) {
            ghostDrawableBounds.set(opticDrawable.getBounds());
            try {
                opticDrawable.setBounds(0, 0, w, h);
                opticDrawable.drawForGhost(canvas);
            } finally {
                opticDrawable.setBounds(ghostDrawableBounds);
            }
        }
        // 2. 图标层：直接调用 iconView.draw，避免篡改 Drawable bounds 污染居中矩阵
        if (iconView != null && iconView.getVisibility() == VISIBLE) {
            float alpha = iconView.getAlpha();
            int alphaInt = Math.round(alpha * 255f);
            if (alphaInt > 0) {
                if (alphaInt < 255) {
                    canvas.saveLayerAlpha(0, 0, w, h, alphaInt);
                    iconView.draw(canvas);
                    canvas.restore();
                } else {
                    iconView.draw(canvas);
                }
            }
        }
        canvas.restore();
    }

    boolean isSubBubbleView() {
        return isSubBubble;
    }

    long ghostVisualContentSignature() {
        long h = 17L;
        h = 31L * h + (bubbleBgEnabled ? 1L : 0L);
        h = 31L * h + (isSelected ? 1L : 0L);
        h = 31L * h + lastConfigSignature;
        h = 31L * h + lastIconConfigSignature;
        h = 31L * h + iconLoadGeneration;
        int iconAlphaInt = iconView != null && iconView.getVisibility() == VISIBLE
                ? Math.round(iconView.getAlpha() * 255f) : -1;
        h = 31L * h + iconAlphaInt;
        return h;
    }

    /**
     * 高斯模糊承载视图：onDraw 中按 1/scale 逆缩放抵消父级鱼眼倍率，
     * 使本地路径与 SurfaceFlinger BlurRegion 在 1.0 物理像素坐标系下保持一致。
     */
    private class BlurCarrierView extends View {
        private final Rect carrierBounds = new Rect();

        BlurCarrierView(Context context) {
            super(context);
            setWillNotDraw(false);
        }

        @Override
        protected boolean verifyDrawable(@NonNull Drawable who) {
            return who == blurSession.drawable() || super.verifyDrawable(who);
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            super.onDraw(canvas);
            Drawable bd = blurSession.drawable();
            int w = getWidth();
            int h = getHeight();
            if (bd == null || !bubbleBgEnabled || w <= 0 || h <= 0) {
                return;
            }
            float s = Math.max(0.01f, CircularBubbleView.this.getScaleX());
            lastBlurGeometryScale = s;
            int halfW = Math.round(w * s / 2f);
            int halfH = Math.round(h * s / 2f);
            carrierBounds.set(-halfW, -halfH, halfW, halfH);
            float scaledCorner = BubbleBlurSpec.scaledCornerRadiusPx(Math.min(w, h), cornerRadiusPercent, s);
            blurSession.syncGeometry(carrierBounds, scaledCorner);

            canvas.save();
            canvas.translate(w / 2f, h / 2f);
            canvas.scale(1f / s, 1f / s);
            bd.draw(canvas);
            canvas.restore();
        }
    }

    /** 幻影视图：在玻璃层内逆缩放绘制相邻气泡的磨砂虚影 */
    private class GhostView extends View {
        private float lastBlurPx = -1f;
        private boolean hasDrawnGhost = false;

        GhostView(Context context) {
            super(context);
            setWillNotDraw(false);
            setAlpha(0.65f);
        }

        private void updateBlurEffect(float blurPx) {
            float b = blurPx;
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
            if (Math.abs(lastBlurPx - b) > 0.5f) {
                lastBlurPx = b;
                setRenderEffect(RenderEffect.createBlurEffect(b, b, Shader.TileMode.CLAMP));
            }
        }

        private void clearBlurEffect() {
            if (lastBlurPx >= 0f) {
                lastBlurPx = -1f;
                setRenderEffect(null);
            }
        }

        private boolean hasBlurEffect() {
            return lastBlurPx >= 0f;
        }

        boolean hasActiveGhost() {
            return hasDrawnGhost || hasBlurEffect();
        }

        private void discardGhostNodeDisplayList() {
            ghostRecordValid = false;
            ghostRecordSignature = 0L;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    && ghostNode != null
                    && ghostNode.hasDisplayList()) {
                ghostNode.discardDisplayList();
            }
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            super.onDraw(canvas);
            if (ghostLayer == null || !bubbleBgEnabled || getWidth() <= 0 || getHeight() <= 0) {
                clearBlurEffect();
                hasDrawnGhost = false;
                discardGhostNodeDisplayList();
                return;
            }
            // GhostView 自身 scale 恒为 1，需按父级鱼眼倍率逆缩放使虚影保持真实大小
            float s = CircularBubbleView.this.getScaleX();
            // 仅在真实鱼眼放大或二级子气泡状态下承担逐气泡幻影模糊开销
            boolean shouldDraw = isSubBubble
                    || (CircularBubbleView.this.fisheyeScale > 1.005f && s > 1.005f);
            if (!shouldDraw) {
                // 常态未放大且非子气泡，彻底移除硬件模糊滤镜，不绘制任何内容（录制空 DisplayList 消除残影）
                clearBlurEffect();
                hasDrawnGhost = false;
                discardGhostNodeDisplayList();
                return;
            }
            if (ghostLayer.getBlurRadiusPx() <= 0f) {
                clearBlurEffect();
                hasDrawnGhost = false;
                discardGhostNodeDisplayList();
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // API 33+：模糊仅由 IconGhostLayer 的 RenderNode 执行单次 GPU 模糊，移除 GhostView 重复 RenderEffect
                clearBlurEffect();
                canvas.save();
                canvas.translate(getWidth() / 2f, getHeight() / 2f);
                canvas.scale(1f / s, 1f / s);
                hasDrawnGhost = ghostLayer.drawGhost(canvas, CircularBubbleView.this);
                canvas.restore();
            } else {
                // API 31~32：先试绘重叠邻居，有重叠时启用 GhostView RenderEffect 模糊，无重叠时清滤镜
                canvas.save();
                canvas.translate(getWidth() / 2f, getHeight() / 2f);
                canvas.scale(1f / s, 1f / s);
                boolean drawn = ghostLayer.drawDirect(canvas, CircularBubbleView.this, s);
                canvas.restore();
                hasDrawnGhost = drawn;
                if (drawn) {
                    updateBlurEffect(ghostLayer.getBlurRadiusPx());
                } else {
                    clearBlurEffect();
                }
            }
        }
    }
}
