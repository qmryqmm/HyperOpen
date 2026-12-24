package io.github.qmryqmm.hyperopen.util;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;
import io.github.qmryqmm.hyperopen.layout.HoneycombWatchLens;
import io.github.qmryqmm.hyperopen.view.CircularBubbleView;

/**
 * 面板气泡展开/收起动画的单一数据源。
 * 真实 SystemUI 容器与应用预览共享这里的所有时序公式。
 */
public final class BubblePanelAnimator {

    private BubblePanelAnimator() {}

    /** 立即将所有气泡重置为收起隐藏态（归位到 FOD 中心并取消进行中动画）。 */
    public static void applyHiddenState(List<? extends CircularBubbleView> bubbles, float fodX, float fodY) {
        for (CircularBubbleView b : bubbles) {
            b.animate().setListener(null).setUpdateListener(null).cancel();
            b.endExternalScaleAnimation();
            b.clearFisheyeTakeover();
            b.setTranslationX(fodX - b.targetX);
            b.setTranslationY(fodY - b.targetY);
            b.setScaleX(0.1f);
            b.setScaleY(0.1f);
            b.setAlpha(0f);
            b.applyScale(1.0f);
        }
    }

    /** 立即将所有气泡重置为完全展开态。 */
    public static void applyShownState(List<? extends CircularBubbleView> bubbles) {
        for (CircularBubbleView b : bubbles) {
            b.animate().setListener(null).setUpdateListener(null).cancel();
            b.endExternalScaleAnimation();
            b.clearFisheyeTakeover();
            b.setVisibility(View.VISIBLE);
            b.setTranslationX(0f);
            b.setTranslationY(0f);
            b.setScaleX(1f);
            b.setScaleY(1f);
            b.setAlpha(1f);
            b.applyScale(1f);
        }
    }

    /** 立即将所有气泡设为 Apple Watch 球面透镜在 pan=(0,0) 时的静止展开态。 */
    public static void applyWatchShownState(List<? extends CircularBubbleView> bubbles,
                                            float centerX, float centerY,
                                            float regionRadiusPx, float iconSizePx,
                                            float influenceRadiusPx,
                                            HyperOpenConfig config) {
        float maxScale = config != null ? config.maxScale : 1.6f;
        float iconAlpha = config != null ? config.iconAlpha : 1.0f;
        HoneycombWatchLens.BubblePose pose = new HoneycombWatchLens.BubblePose();
        for (CircularBubbleView b : bubbles) {
            b.animate().setListener(null).setUpdateListener(null).cancel();
            b.endExternalScaleAnimation();
            b.clearFisheyeTakeover();
            HoneycombWatchLens.computePose(
                    b.targetX, b.targetY, 0f, 0f,
                    centerX, centerY, regionRadiusPx, iconSizePx,
                    influenceRadiusPx, maxScale, pose
            );
            b.setTranslationX(pose.visualX - b.targetX);
            b.setTranslationY(pose.visualY - b.targetY);
            b.setAlpha(pose.edgeAlpha);
            b.setIconAlpha(iconAlpha);
            b.setVisibility(pose.visible ? View.VISIBLE : View.INVISIBLE);
            b.applyScale(pose.scale);
            if (pose.visible) {
                b.ensureBlurAndRefreshBackground();
            }
        }
    }

    private static AnimatorListenerAdapter createExpandEndListener(final CircularBubbleView b) {
        return createExpandEndListener(b, 1f);
    }

    private static AnimatorListenerAdapter createExpandEndListener(final CircularBubbleView b, final float targetScale) {
        return new AnimatorListenerAdapter() {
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
                    b.applyScale(targetScale);
                    b.ensureBlurAndRefreshBackground();
                }
            }
        };
    }

    /** 按配置动画类型与交错延迟播放主面板气泡展开动画。 */
    public static void playExpand(List<? extends CircularBubbleView> bubbles,
                                  float fodX, float fodY,
                                  HyperOpenConfig config) {
        int duration = config != null ? Math.max(0, config.animDurationMs) : 320;
        int stagger = config != null ? Math.max(0, config.panelExpandStaggerMs) : 12;
        int type = config != null
                ? HyperOpenConfig.normalizePanelExpandAnimType(
                        config.panelExpandAnimType, config.layoutStyle, false)
                : HyperOpenConfig.PANEL_EXPAND_BLOOM;

        for (int i = 0; i < bubbles.size(); i++) {
            CircularBubbleView b = bubbles.get(i);
            b.animate().setListener(null).setUpdateListener(null).cancel();
            b.setVisibility(View.VISIBLE);
            if (duration == 0) {
                b.endExternalScaleAnimation();
                b.clearFisheyeTakeover();
                b.setTranslationX(0f);
                b.setTranslationY(0f);
                b.setScaleX(1f);
                b.setScaleY(1f);
                b.setAlpha(1f);
                b.applyScale(1f);
                continue;
            }

            b.prepareExternalScaleTarget(1f, true);
            long delay = Math.min(i * (long) stagger, 160L);
            if (type == HyperOpenConfig.PANEL_EXPAND_FADE_SCALE) {
                b.setTranslationX(0f);
                b.setTranslationY(0f);
                b.setScaleX(0.65f);
                b.setScaleY(0.65f);
                b.setAlpha(0f);
                b.syncBlurCornerRadiusWithViewScale();
                b.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .alpha(1f)
                        .setInterpolator(new DecelerateInterpolator(1.6f))
                        .setDuration(duration)
                        .setStartDelay(delay)
                        .setUpdateListener(anim -> b.syncBlurCornerRadiusWithViewScale())
                        .setListener(createExpandEndListener(b))
                        .start();
                continue;
            }

            b.setTranslationX(fodX - b.targetX);
            b.setTranslationY(fodY - b.targetY);
            if (type == HyperOpenConfig.PANEL_EXPAND_STOCK_LINE) {
                b.setScaleX(1f);
                b.setScaleY(1f);
                b.setAlpha(0f);
                b.animate()
                        .translationX(0f)
                        .translationY(0f)
                        .alpha(1f)
                        .setInterpolator(new DecelerateInterpolator())
                        .setDuration(duration)
                        .setStartDelay(delay)
                        .setListener(createExpandEndListener(b))
                        .start();
            } else {
                b.setScaleX(0.1f);
                b.setScaleY(0.1f);
                b.setAlpha(0f);
                b.syncBlurCornerRadiusWithViewScale();
                b.animate()
                        .translationX(0f)
                        .translationY(0f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .alpha(1f)
                        .setInterpolator(new OvershootInterpolator(1.2f))
                        .setDuration(duration)
                        .setStartDelay(delay)
                        .setUpdateListener(anim -> b.syncBlurCornerRadiusWithViewScale())
                        .setListener(createExpandEndListener(b))
                        .start();
            }
        }
    }

    /** 按配置动画类型播放 Apple Watch 球面透镜展开动画，目标位姿与缩放取自 pan=(0,0) 透镜投影。 */
    public static void playWatchExpand(List<? extends CircularBubbleView> bubbles,
                                       float fodX, float fodY,
                                       float centerX, float centerY,
                                       float regionRadiusPx, float iconSizePx,
                                       float influenceRadiusPx,
                                       HyperOpenConfig config) {
        int duration = config != null ? Math.max(0, config.animDurationMs) : 320;
        int stagger = config != null ? Math.max(0, config.panelExpandStaggerMs) : 12;
        int type = config != null
                ? HyperOpenConfig.normalizePanelExpandAnimType(
                        config.panelExpandAnimType, config.layoutStyle, false)
                : HyperOpenConfig.PANEL_EXPAND_BLOOM;
        float maxScale = config != null ? config.maxScale : 1.6f;
        float iconAlpha = config != null ? config.iconAlpha : 1.0f;
        HoneycombWatchLens.BubblePose pose = new HoneycombWatchLens.BubblePose();

        for (int i = 0; i < bubbles.size(); i++) {
            CircularBubbleView b = bubbles.get(i);
            b.animate().setListener(null).setUpdateListener(null).cancel();
            HoneycombWatchLens.computePose(
                    b.targetX, b.targetY, 0f, 0f,
                    centerX, centerY, regionRadiusPx, iconSizePx,
                    influenceRadiusPx, maxScale, pose
            );
            float targetTx = pose.visualX - b.targetX;
            float targetTy = pose.visualY - b.targetY;
            float targetScale = pose.scale;
            float targetAlpha = pose.edgeAlpha;
            b.setIconAlpha(iconAlpha);

            if (!pose.visible) {
                b.endExternalScaleAnimation();
                b.clearFisheyeTakeover();
                b.setTranslationX(targetTx);
                b.setTranslationY(targetTy);
                b.setScaleX(targetScale);
                b.setScaleY(targetScale);
                b.setAlpha(0f);
                b.setVisibility(View.INVISIBLE);
                b.applyScale(targetScale);
                continue;
            }

            b.setVisibility(View.VISIBLE);
            if (duration == 0) {
                b.endExternalScaleAnimation();
                b.clearFisheyeTakeover();
                b.setTranslationX(targetTx);
                b.setTranslationY(targetTy);
                b.setAlpha(targetAlpha);
                b.applyScale(targetScale);
                b.ensureBlurAndRefreshBackground();
                continue;
            }

            b.prepareExternalScaleTarget(targetScale, true);
            long delay = Math.min(i * (long) stagger, 160L);
            if (type == HyperOpenConfig.PANEL_EXPAND_FADE_SCALE) {
                b.setTranslationX(targetTx);
                b.setTranslationY(targetTy);
                b.setScaleX(Math.max(0.1f, targetScale * 0.65f));
                b.setScaleY(Math.max(0.1f, targetScale * 0.65f));
                b.setAlpha(0f);
                b.syncBlurCornerRadiusWithViewScale();
                b.animate()
                        .scaleX(targetScale)
                        .scaleY(targetScale)
                        .alpha(targetAlpha)
                        .setInterpolator(new DecelerateInterpolator(1.6f))
                        .setDuration(duration)
                        .setStartDelay(delay)
                        .setUpdateListener(anim -> b.syncBlurCornerRadiusWithViewScale())
                        .setListener(createExpandEndListener(b, targetScale))
                        .start();
                continue;
            }

            b.setTranslationX(fodX - b.targetX);
            b.setTranslationY(fodY - b.targetY);
            if (type == HyperOpenConfig.PANEL_EXPAND_STOCK_LINE) {
                b.setScaleX(targetScale);
                b.setScaleY(targetScale);
                b.setAlpha(0f);
                b.animate()
                        .translationX(targetTx)
                        .translationY(targetTy)
                        .alpha(targetAlpha)
                        .setInterpolator(new DecelerateInterpolator())
                        .setDuration(duration)
                        .setStartDelay(delay)
                        .setListener(createExpandEndListener(b, targetScale))
                        .start();
            } else {
                b.setScaleX(0.1f);
                b.setScaleY(0.1f);
                b.setAlpha(0f);
                b.syncBlurCornerRadiusWithViewScale();
                b.animate()
                        .translationX(targetTx)
                        .translationY(targetTy)
                        .scaleX(targetScale)
                        .scaleY(targetScale)
                        .alpha(targetAlpha)
                        .setInterpolator(new OvershootInterpolator(1.2f))
                        .setDuration(duration)
                        .setStartDelay(delay)
                        .setUpdateListener(anim -> b.syncBlurCornerRadiusWithViewScale())
                        .setListener(createExpandEndListener(b, targetScale))
                        .start();
            }
        }
    }

    /** 按配置动画类型播放主面板气泡收起动画，全部结束后回调 onComplete。 */
    public static void playDismiss(List<? extends CircularBubbleView> bubbles,
                                   CircularBubbleView selected,
                                   float fodX, float fodY,
                                   HyperOpenConfig config,
                                   Runnable onComplete) {
        if (config == null || !config.dismissAnimEnabled || bubbles.isEmpty()) {
            if (onComplete != null) onComplete.run();
            return;
        }
        int type = Math.max(0, Math.min(3, config.panelCollapseAnimType));
        int duration = Math.max(0, config.panelCollapseDurationMs);
        int stagger = Math.max(0, config.panelCollapseStaggerMs);
        if (duration == 0) {
            if (onComplete != null) onComplete.run();
            return;
        }

        int total = bubbles.size();
        AtomicInteger finished = new AtomicInteger();
        AtomicBoolean completed = new AtomicBoolean();
        Runnable finishOne = () -> {
            if (finished.incrementAndGet() >= total && completed.compareAndSet(false, true) && onComplete != null) {
                onComplete.run();
            }
        };

        for (int i = 0; i < bubbles.size(); i++) {
            final CircularBubbleView b = bubbles.get(i);
            b.animate().setListener(null).setUpdateListener(null).cancel();
            if (b.getVisibility() != View.VISIBLE || b.getAlpha() <= 0.01f) {
                b.endExternalScaleAnimation();
                finishOne.run();
                continue;
            }
            b.beginExternalScaleAnimation(false);
            boolean isSelected = b == selected;
            long delay = isSelected ? 0L : Math.min(i * (long) stagger, 120L);
            float popScale = Math.max(1f, config.panelSelectedPopScale);

            AnimatorListenerAdapter endListener = new AnimatorListenerAdapter() {
                private boolean done = false;

                @Override
                public void onAnimationEnd(Animator animation) {
                    if (done) return;
                    done = true;
                    b.animate().setListener(null);
                    b.endExternalScaleAnimation();
                    finishOne.run();
                }
            };

            if (type == HyperOpenConfig.PANEL_COLLAPSE_FADE_SCALE) {
                b.animate()
                        .scaleX(0.2f)
                        .scaleY(0.2f)
                        .alpha(0f)
                        .setInterpolator(new AccelerateInterpolator())
                        .setDuration(duration)
                        .setStartDelay(delay)
                        .setUpdateListener(anim -> b.syncBlurCornerRadiusWithViewScale())
                        .setListener(endListener)
                        .start();
            } else if (isSelected && type == HyperOpenConfig.PANEL_COLLAPSE_SELECTED_POP) {
                b.animate()
                        .scaleX(popScale)
                        .scaleY(popScale)
                        .alpha(0f)
                        .setInterpolator(new DecelerateInterpolator())
                        .setDuration(duration)
                        .setUpdateListener(anim -> b.syncBlurCornerRadiusWithViewScale())
                        .setListener(endListener)
                        .start();
            } else {
                float curTx = b.getTranslationX();
                float curTy = b.getTranslationY();
                float distanceFactor = type == HyperOpenConfig.PANEL_COLLAPSE_STOCK_LINE ? 1f : 0.7f;
                float targetTx = curTx + (fodX - (b.targetX + curTx)) * distanceFactor;
                float targetTy = curTy + (fodY - (b.targetY + curTy)) * distanceFactor;
                float endScale = type == HyperOpenConfig.PANEL_COLLAPSE_STOCK_LINE ? 0f : 0.2f;
                b.animate()
                        .translationX(targetTx)
                        .translationY(targetTy)
                        .scaleX(endScale)
                        .scaleY(endScale)
                        .alpha(0f)
                        .setInterpolator(type == HyperOpenConfig.PANEL_COLLAPSE_STOCK_LINE
                                ? new AccelerateInterpolator()
                                : new LinearInterpolator())
                        .setDuration(duration)
                        .setStartDelay(delay)
                        .setUpdateListener(anim -> b.syncBlurCornerRadiusWithViewScale())
                        .setListener(endListener)
                        .start();
            }
        }
    }

}
