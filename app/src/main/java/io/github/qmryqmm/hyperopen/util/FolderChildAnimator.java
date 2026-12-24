package io.github.qmryqmm.hyperopen.util;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.TimeInterpolator;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.qmryqmm.hyperopen.config.HyperOpenConfig;
import io.github.qmryqmm.hyperopen.layout.HoneycombWatchLens;
import io.github.qmryqmm.hyperopen.view.CircularBubbleView;

/** 文件夹二级子项弹出与收起动画的单一数据源（真实容器与预览共用时序）。 */
public final class FolderChildAnimator {

    private FolderChildAnimator() {}

    private static AnimatorListenerAdapter createExpandEndListener(final CircularBubbleView child) {
        return createExpandEndListener(child, 1f);
    }

    private static AnimatorListenerAdapter createExpandEndListener(final CircularBubbleView child, final float targetScale) {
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
                child.animate().setListener(null);
                child.endExternalScaleAnimation();
                if (!canceled && !child.isFisheyeScaleActive()) {
                    child.applyScale(targetScale);
                    child.ensureBlurAndRefreshBackground();
                }
            }
        };
    }

    /** 按指定顺序与交错延迟播放文件夹子项弹出动画。 */
    public static void playExpand(List<? extends CircularBubbleView> children,
                                  CircularBubbleView folder,
                                  HyperOpenConfig config,
                                  List<Integer> animationOrder) {
        if (children.isEmpty()) return;
        int duration = config != null ? Math.max(0, config.folderChildExpandDurationMs) : 180;
        int stagger = config != null ? Math.max(0, config.folderChildExpandStaggerMs) : 15;
        int type = config != null
                ? Math.max(0, Math.min(3, config.folderChildExpandAnimType))
                : HyperOpenConfig.FOLDER_CHILD_EXPAND_FAN_SPRING;
        List<CircularBubbleView> ordered = orderBy(children, animationOrder);

        for (int i = 0; i < ordered.size(); i++) {
            CircularBubbleView child = ordered.get(i);
            child.animate().setListener(null).setUpdateListener(null).cancel();
            if (duration == 0) {
                child.endExternalScaleAnimation();
                child.clearFisheyeTakeover();
                child.setTranslationX(0f);
                child.setTranslationY(0f);
                child.setScaleX(1f);
                child.setScaleY(1f);
                child.setAlpha(1f);
                child.applyScale(1f);
                continue;
            }

            child.prepareExternalScaleTarget(1f, true);
            if (type == HyperOpenConfig.FOLDER_CHILD_EXPAND_FADE_SCALE) {
                child.setTranslationX(0f);
                child.setTranslationY(0f);
                child.setScaleX(0.5f);
                child.setScaleY(0.5f);
                child.setAlpha(0f);
                child.syncBlurCornerRadiusWithViewScale();
                child.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .alpha(1f)
                        .setInterpolator(new DecelerateInterpolator(1.5f))
                        .setDuration(duration)
                        .setStartDelay(i * (long) stagger)
                        .setUpdateListener(anim -> {
                            child.syncBlurCornerRadiusWithViewScale();
                            child.syncGhost();
                        })
                        .setListener(createExpandEndListener(child))
                        .start();
                continue;
            }

            child.setTranslationX(folder.targetX - child.targetX);
            child.setTranslationY(folder.targetY - child.targetY);
            if (type == HyperOpenConfig.FOLDER_CHILD_EXPAND_STOCK_LINE) {
                child.setScaleX(1f);
                child.setScaleY(1f);
                child.setAlpha(0f);
                child.animate()
                        .translationX(0f)
                        .translationY(0f)
                        .alpha(1f)
                        .setInterpolator(new DecelerateInterpolator())
                        .setDuration(duration)
                        .setStartDelay(i * (long) stagger)
                        .setUpdateListener(anim -> {
                            child.syncBlurCornerRadiusWithViewScale();
                            child.syncGhost();
                        })
                        .setListener(createExpandEndListener(child))
                        .start();
            } else {
                float startScale = config != null
                        ? Math.max(0.05f, config.folderChildStartScale) : 0.1f;
                float overshoot = config != null
                        ? Math.max(0f, config.folderChildOvershoot) : 1.2f;
                child.setScaleX(startScale);
                child.setScaleY(startScale);
                child.setAlpha(0f);
                child.syncBlurCornerRadiusWithViewScale();
                long delay = type == HyperOpenConfig.FOLDER_CHILD_EXPAND_WAVE
                        ? waveDelay(i, ordered.size(), stagger)
                        : i * (long) stagger;
                child.animate()
                        .translationX(0f)
                        .translationY(0f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .alpha(1f)
                        .setInterpolator(new OvershootInterpolator(overshoot))
                        .setDuration(duration)
                        .setStartDelay(delay)
                        .setUpdateListener(anim -> {
                            child.syncBlurCornerRadiusWithViewScale();
                            child.syncGhost();
                        })
                        .setListener(createExpandEndListener(child))
                        .start();
            }
        }
    }

    /** 计算 Apple Watch 平移模式吸收阶段文件夹图标的蓄力收缩目标倍率（恒小于 peakScale）。 */
    public static float watchFolderSqueezeScale(float peakScale) {
        float safePeak = Math.max(0.5f, peakScale);
        float squeezed = 0.66f + (safePeak - 1.0f) * 0.16f;
        float clamped = Math.max(0.70f, Math.min(0.82f, squeezed));
        return Math.min(clamped, safePeak * 0.82f);
    }

    /**
     * 欠阻尼弹簧物理曲线（归一化到 [0, 1]，f(0)=0、f(1)=1，带自然过冲与微回弹）。
     *
     * @param t            归一化时间 [0, 1]
     * @param dampingRatio 阻尼比 (0.25 ~ 0.90)，越小越 Q 弹
     * @param cycles       阻尼振荡周期数（如 1.25 表示一次主过冲 + 一次轻回弹收尾）
     */
    public static float evalWatchSpring(float t, float dampingRatio, float cycles) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        float z = Math.max(0.25f, Math.min(0.90f, dampingRatio));
        float omegaD = (float) (2.0 * Math.PI * Math.max(0.5f, cycles));
        float k = (float) (z / Math.sqrt(1.0 - z * z));
        float raw = watchSpringRaw(t, k, omegaD);
        float rawEnd = watchSpringRaw(1f, k, omegaD);
        return raw + (1f - rawEnd) * t * t * t;
    }

    private static float watchSpringRaw(float t, float k, float omegaD) {
        double angle = omegaD * t;
        double decay = Math.exp(-k * angle);
        return (float) (1.0 - decay * (Math.cos(angle) + k * Math.sin(angle)));
    }

    /** 构造 Apple Watch 平移模式弹性弹簧插值器。 */
    public static TimeInterpolator createWatchSpringInterpolator(final float dampingRatio, final float cycles) {
        return input -> evalWatchSpring(input, dampingRatio, cycles);
    }

    /** Apple Watch 平移模式阶段一：其余根气泡向圆心文件夹收缩吸入并隐藏，文件夹归中并蓄力收缩。 */
    public static void playWatchRootsAbsorbIntoFolder(
            List<? extends CircularBubbleView> rootBubbles,
            CircularBubbleView folderBubble,
            float centerX,
            float centerY,
            float targetFolderScale,
            HyperOpenConfig config,
            Runnable onAllAbsorbed) {
        if (folderBubble == null) {
            if (onAllAbsorbed != null) onAllAbsorbed.run();
            return;
        }
        int duration = (config != null && config.folderChildExpandDurationMs == 0) ? 0 : 155;
        final float squeezeScale = watchFolderSqueezeScale(targetFolderScale);
        folderBubble.bringToFront();

        List<CircularBubbleView> others = new ArrayList<>();
        if (rootBubbles != null) {
            for (CircularBubbleView b : rootBubbles) {
                if (b != null && b != folderBubble) {
                    others.add(b);
                }
            }
        }
        final int total = 1 + others.size();
        final AtomicInteger finished = new AtomicInteger();
        final AtomicBoolean completed = new AtomicBoolean();
        final AtomicBoolean anyCanceled = new AtomicBoolean();
        final Runnable finishOne = () -> {
            if (finished.incrementAndGet() >= total
                    && !anyCanceled.get()
                    && completed.compareAndSet(false, true)
                    && onAllAbsorbed != null) {
                onAllAbsorbed.run();
            }
        };

        // 1. 文件夹自身居中并蓄力收缩（不压暗），为阶段二子项弹出蓄势
        folderBubble.animate().setListener(null).setUpdateListener(null).cancel();
        folderBubble.resetFolderDim();
        folderBubble.setVisibility(View.VISIBLE);
        if (duration == 0) {
            folderBubble.endExternalScaleAnimation();
            folderBubble.setTranslationX(centerX - folderBubble.targetX);
            folderBubble.setTranslationY(centerY - folderBubble.targetY);
            folderBubble.setAlpha(1f);
            folderBubble.applyScale(targetFolderScale);
            finishOne.run();
        } else {
            folderBubble.beginExternalScaleAnimation(false);
            folderBubble.animate()
                    .translationX(centerX - folderBubble.targetX)
                    .translationY(centerY - folderBubble.targetY)
                    .scaleX(squeezeScale)
                    .scaleY(squeezeScale)
                    .alpha(1f)
                    .setDuration(duration)
                    .setInterpolator(new PathInterpolator(0.42f, 0f, 0.22f, 1f))
                    .setUpdateListener(anim -> {
                        folderBubble.syncBlurCornerRadiusWithViewScale();
                        folderBubble.syncGhost();
                    })
                    .setListener(new AnimatorListenerAdapter() {
                        private boolean canceled = false;
                        private boolean done = false;

                        @Override
                        public void onAnimationCancel(Animator animation) {
                            canceled = true;
                            anyCanceled.set(true);
                        }

                        @Override
                        public void onAnimationEnd(Animator animation) {
                            if (done) return;
                            done = true;
                            folderBubble.animate().setListener(null);
                            folderBubble.endExternalScaleAnimation();
                            if (!canceled) {
                                folderBubble.applyScale(squeezeScale);
                                finishOne.run();
                            }
                        }
                    })
                    .start();
        }

        // 2. 其余根气泡吸入文件夹中心并隐藏（避免模糊与虚影层在中心堆叠）
        for (int i = 0; i < others.size(); i++) {
            final CircularBubbleView b = others.get(i);
            b.animate().setListener(null).setUpdateListener(null).cancel();
            b.resetFolderDim();
            if (duration == 0 || b.getVisibility() != View.VISIBLE || b.getAlpha() <= 0.01f) {
                b.endExternalScaleAnimation();
                b.setTranslationX(centerX - b.targetX);
                b.setTranslationY(centerY - b.targetY);
                b.setScaleX(0.12f);
                b.setScaleY(0.12f);
                b.setAlpha(0f);
                b.setVisibility(View.INVISIBLE);
                finishOne.run();
            } else {
                b.beginExternalScaleAnimation(false);
                b.animate()
                        .translationX(centerX - b.targetX)
                        .translationY(centerY - b.targetY)
                        .scaleX(0.12f)
                        .scaleY(0.12f)
                        .alpha(0f)
                        .setDuration(duration)
                        .setInterpolator(new AccelerateInterpolator(1.4f))
                        .setUpdateListener(anim -> b.syncBlurCornerRadiusWithViewScale())
                        .setListener(new AnimatorListenerAdapter() {
                            private boolean canceled = false;
                            private boolean done = false;

                            @Override
                            public void onAnimationCancel(Animator animation) {
                                canceled = true;
                                anyCanceled.set(true);
                            }

                            @Override
                            public void onAnimationEnd(Animator animation) {
                                if (done) return;
                                done = true;
                                b.animate().setListener(null);
                                b.endExternalScaleAnimation();
                                if (!canceled) {
                                    b.setVisibility(View.INVISIBLE);
                                    finishOne.run();
                                }
                            }
                        })
                        .start();
            }
        }
    }

    /** Apple Watch 平移模式阶段二：文件夹从蓄力收缩态弹性回弹放大至正常球面透镜中心倍率。 */
    public static void playWatchFolderBounceToScale(
            final CircularBubbleView folderBubble,
            final float targetScale,
            HyperOpenConfig config,
            final Runnable onComplete) {
        if (folderBubble == null) {
            if (onComplete != null) onComplete.run();
            return;
        }
        int expandDuration = config != null ? Math.max(0, config.folderChildExpandDurationMs) : 180;
        folderBubble.animate().setListener(null).setUpdateListener(null).cancel();
        folderBubble.resetFolderDim();
        folderBubble.setVisibility(View.VISIBLE);
        if (expandDuration == 0) {
            folderBubble.endExternalScaleAnimation();
            folderBubble.applyScale(targetScale);
            folderBubble.ensureBlurAndRefreshBackground();
            if (onComplete != null) onComplete.run();
            return;
        }
        int duration = Math.max(280, Math.min(360, expandDuration + 120));
        // 使用 beginExternalScaleAnimation 而非 prepareExternalScaleTarget，
        // 确保 onAnimationEnd 时 applyScale(targetScale) 能完整同步 scale、translationZ 与 blur。
        folderBubble.beginExternalScaleAnimation(false);
        folderBubble.animate()
                .scaleX(targetScale)
                .scaleY(targetScale)
                .setDuration(duration)
                .setInterpolator(createWatchSpringInterpolator(0.48f, 1.25f))
                .setUpdateListener(anim -> {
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
                        folderBubble.endExternalScaleAnimation();
                        if (!canceled) {
                            folderBubble.applyScale(targetScale);
                            folderBubble.ensureBlurAndRefreshBackground();
                            if (onComplete != null) onComplete.run();
                        }
                    }
                })
                .start();
    }

    /** Apple Watch 平移模式关闭阶段一：子项向内收拢时，文件夹图标同步做轻度蓄力收缩。 */
    public static void playWatchFolderSqueezeOnCollapse(
            final CircularBubbleView folderBubble,
            HyperOpenConfig config) {
        if (folderBubble == null) return;
        if (folderBubble.getVisibility() != View.VISIBLE || folderBubble.getAlpha() <= 0.01f) return;
        int duration = config != null ? Math.max(0, config.folderChildCollapseDurationMs) : 140;
        if (duration == 0) return;

        float currentScale = Math.max(0.2f, folderBubble.getScaleX());
        final float squeezeScale = Math.max(0.20f, currentScale * 0.76f);
        folderBubble.animate().setListener(null).setUpdateListener(null).cancel();
        folderBubble.resetFolderDim();
        folderBubble.beginExternalScaleAnimation(false);
        folderBubble.animate()
                .scaleX(squeezeScale)
                .scaleY(squeezeScale)
                .setDuration(duration)
                .setInterpolator(new PathInterpolator(0.42f, 0f, 0.22f, 1f))
                .setUpdateListener(anim -> {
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
                        folderBubble.endExternalScaleAnimation();
                        if (!canceled) {
                            folderBubble.applyScale(squeezeScale);
                        }
                    }
                })
                .start();
    }

    /** 按 Apple Watch 球面透镜目标位姿播放文件夹蜂窝子项弹出动画。 */
    public static void playWatchExpand(List<? extends CircularBubbleView> children,
                                       float originX, float originY,
                                       float regionRadiusPx, float childIconSizePx,
                                       float influenceRadiusPx,
                                       HyperOpenConfig config,
                                       List<Integer> animationOrder) {
        playWatchExpand(children, originX, originY, regionRadiusPx, childIconSizePx,
                influenceRadiusPx, config, animationOrder, null);
    }

    /** 按 Apple Watch 球面透镜目标位姿播放文件夹蜂窝子项弹出动画，并在全部完成（未取消）后回调 onComplete。 */
    public static void playWatchExpand(List<? extends CircularBubbleView> children,
                                       float originX, float originY,
                                       float regionRadiusPx, float childIconSizePx,
                                       float influenceRadiusPx,
                                       HyperOpenConfig config,
                                       List<Integer> animationOrder,
                                       Runnable onComplete) {
        if (children.isEmpty()) {
            if (onComplete != null) onComplete.run();
            return;
        }
        int duration = config != null ? Math.max(0, config.folderChildExpandDurationMs) : 180;
        int stagger = config != null ? Math.max(0, config.folderChildExpandStaggerMs) : 15;
        int type = config != null
                ? Math.max(0, Math.min(3, config.folderChildExpandAnimType))
                : HyperOpenConfig.FOLDER_CHILD_EXPAND_FAN_SPRING;
        float maxScale = config != null ? config.maxScale : 1.6f;
        float iconAlpha = config != null ? config.iconAlpha : 1.0f;
        List<CircularBubbleView> ordered = orderBy(children, animationOrder);
        HoneycombWatchLens.BubblePose pose = new HoneycombWatchLens.BubblePose();

        final int total = ordered.size();
        final AtomicInteger finished = new AtomicInteger();
        final AtomicBoolean completed = new AtomicBoolean();
        final AtomicBoolean anyCanceled = new AtomicBoolean();
        final Runnable finishOne = () -> {
            if (finished.incrementAndGet() >= total
                    && !anyCanceled.get()
                    && completed.compareAndSet(false, true)
                    && onComplete != null) {
                onComplete.run();
            }
        };

        for (int i = 0; i < total; i++) {
            final CircularBubbleView child = ordered.get(i);
            child.animate().setListener(null).setUpdateListener(null).cancel();
            HoneycombWatchLens.computePose(
                    child.targetX, child.targetY, 0f, 0f,
                    originX, originY, regionRadiusPx, childIconSizePx,
                    influenceRadiusPx, maxScale, pose
            );
            float targetTx = pose.visualX - child.targetX;
            float targetTy = pose.visualY - child.targetY;
            float targetScale = pose.scale;
            float targetAlpha = pose.edgeAlpha;
            child.setIconAlpha(iconAlpha);

            if (!pose.visible) {
                child.endExternalScaleAnimation();
                child.clearFisheyeTakeover();
                child.setTranslationX(targetTx);
                child.setTranslationY(targetTy);
                child.setScaleX(targetScale);
                child.setScaleY(targetScale);
                child.setAlpha(0f);
                child.setVisibility(View.INVISIBLE);
                child.applyScale(targetScale);
                finishOne.run();
                continue;
            }

            child.setVisibility(View.VISIBLE);
            if (duration == 0) {
                child.endExternalScaleAnimation();
                child.clearFisheyeTakeover();
                child.setTranslationX(targetTx);
                child.setTranslationY(targetTy);
                child.setAlpha(targetAlpha);
                child.applyScale(targetScale);
                child.ensureBlurAndRefreshBackground();
                finishOne.run();
                continue;
            }

            AnimatorListenerAdapter endListener = new AnimatorListenerAdapter() {
                private boolean canceled = false;
                private boolean done = false;

                @Override
                public void onAnimationCancel(Animator animation) {
                    canceled = true;
                    anyCanceled.set(true);
                }

                @Override
                public void onAnimationEnd(Animator animation) {
                    if (done) return;
                    done = true;
                    child.animate().setListener(null);
                    child.endExternalScaleAnimation();
                    if (!canceled && !child.isFisheyeScaleActive()) {
                        child.applyScale(targetScale);
                        child.ensureBlurAndRefreshBackground();
                    }
                    if (!canceled) {
                        finishOne.run();
                    }
                }
            };

            child.prepareExternalScaleTarget(targetScale, true);
            child.setTranslationX(originX - child.targetX);
            child.setTranslationY(originY - child.targetY);
            if (type == HyperOpenConfig.FOLDER_CHILD_EXPAND_FADE_SCALE) {
                child.setScaleX(Math.max(0.05f, targetScale * 0.5f));
                child.setScaleY(Math.max(0.05f, targetScale * 0.5f));
                child.setAlpha(0f);
                child.syncBlurCornerRadiusWithViewScale();
                child.animate()
                        .translationX(targetTx)
                        .translationY(targetTy)
                        .scaleX(targetScale)
                        .scaleY(targetScale)
                        .alpha(targetAlpha)
                        .setInterpolator(new DecelerateInterpolator(1.5f))
                        .setDuration(duration)
                        .setStartDelay(i * (long) stagger)
                        .setUpdateListener(anim -> {
                            child.syncBlurCornerRadiusWithViewScale();
                            child.syncGhost();
                        })
                        .setListener(endListener)
                        .start();
            } else if (type == HyperOpenConfig.FOLDER_CHILD_EXPAND_STOCK_LINE) {
                child.setScaleX(targetScale);
                child.setScaleY(targetScale);
                child.setAlpha(0f);
                child.animate()
                        .translationX(targetTx)
                        .translationY(targetTy)
                        .alpha(targetAlpha)
                        .setInterpolator(new DecelerateInterpolator())
                        .setDuration(duration)
                        .setStartDelay(i * (long) stagger)
                        .setUpdateListener(anim -> {
                            child.syncBlurCornerRadiusWithViewScale();
                            child.syncGhost();
                        })
                        .setListener(endListener)
                        .start();
            } else {
                float startScale = config != null
                        ? Math.max(0.05f, config.folderChildStartScale) : 0.1f;
                float overshoot = config != null
                        ? Math.max(0f, config.folderChildOvershoot) : 1.2f;
                child.setScaleX(startScale);
                child.setScaleY(startScale);
                child.setAlpha(0f);
                child.syncBlurCornerRadiusWithViewScale();
                long delay = type == HyperOpenConfig.FOLDER_CHILD_EXPAND_WAVE
                        ? waveDelay(i, total, stagger)
                        : i * (long) stagger;
                TimeInterpolator childInterpolator;
                int childDuration;
                if (overshoot <= 0.05f) {
                    childInterpolator = new DecelerateInterpolator(1.5f);
                    childDuration = duration;
                } else {
                    float damping = Math.max(0.42f, Math.min(0.70f, 0.66f - overshoot * 0.10f));
                    childInterpolator = createWatchSpringInterpolator(damping, 1.25f);
                    childDuration = Math.max(240, duration);
                }
                child.animate()
                        .translationX(targetTx)
                        .translationY(targetTy)
                        .scaleX(targetScale)
                        .scaleY(targetScale)
                        .alpha(targetAlpha)
                        .setInterpolator(childInterpolator)
                        .setDuration(childDuration)
                        .setStartDelay(delay)
                        .setUpdateListener(anim -> {
                            child.syncBlurCornerRadiusWithViewScale();
                            child.syncGhost();
                        })
                        .setListener(endListener)
                        .start();
            }
        }
    }

    /** 播放文件夹子项收起动画，全部子项结束后回调 onComplete。 */
    public static void playCollapse(List<? extends CircularBubbleView> children,
                                    CircularBubbleView folder,
                                    HyperOpenConfig config,
                                    Runnable onComplete) {
        if (children.isEmpty()) {
            if (onComplete != null) onComplete.run();
            return;
        }
        float collapseX = folder != null ? folder.targetX : children.get(0).targetX;
        float collapseY = folder != null ? folder.targetY : children.get(0).targetY;
        playCollapse(children, collapseX, collapseY, config, onComplete);
    }

    /** 播放文件夹子项向指定坐标收起动画（支持平移模式下朝文件夹视觉中心收拢）。 */
    public static void playCollapse(List<? extends CircularBubbleView> children,
                                    float collapseX, float collapseY,
                                    HyperOpenConfig config,
                                    Runnable onComplete) {
        if (children.isEmpty()) {
            if (onComplete != null) onComplete.run();
            return;
        }
        int duration = config != null ? Math.max(0, config.folderChildCollapseDurationMs) : 140;
        int stagger = config != null ? Math.max(0, config.folderChildCollapseStaggerMs) : 0;
        int type = config != null
                ? Math.max(0, Math.min(2, config.folderChildCollapseAnimType))
                : HyperOpenConfig.FOLDER_CHILD_COLLAPSE_CENTER;
        if (duration == 0) {
            if (onComplete != null) onComplete.run();
            return;
        }

        int total = children.size();
        AtomicInteger finished = new AtomicInteger();
        AtomicBoolean completed = new AtomicBoolean();
        Runnable finishOne = () -> {
            if (finished.incrementAndGet() >= total && completed.compareAndSet(false, true) && onComplete != null) {
                onComplete.run();
            }
        };

        for (int i = 0; i < children.size(); i++) {
            final CircularBubbleView child = children.get(i);
            child.animate().setListener(null).setUpdateListener(null).cancel();
            child.endExternalScaleAnimation();
            child.resetBlur();
            if (child.getVisibility() != View.VISIBLE || child.getAlpha() <= 0.01f) {
                finishOne.run();
                continue;
            }

            AnimatorListenerAdapter endListener = new AnimatorListenerAdapter() {
                private boolean done = false;

                @Override
                public void onAnimationEnd(Animator animation) {
                    if (done) return;
                    done = true;
                    child.animate().setListener(null);
                    finishOne.run();
                }
            };

            if (type == HyperOpenConfig.FOLDER_CHILD_COLLAPSE_FADE_SCALE) {
                child.animate()
                        .scaleX(0.2f)
                        .scaleY(0.2f)
                        .alpha(0f)
                        .setInterpolator(new AccelerateInterpolator())
                        .setDuration(duration)
                        .setStartDelay(i * (long) stagger)
                        .setUpdateListener(anim -> child.syncBlurCornerRadiusWithViewScale())
                        .setListener(endListener)
                        .start();
            } else {
                float toX = collapseX - child.targetX;
                float toY = collapseY - child.targetY;
                long delay = type == HyperOpenConfig.FOLDER_CHILD_COLLAPSE_REVERSE_WAVE
                        ? reverseWaveDelay(i, total, stagger)
                        : i * (long) stagger;
                child.animate()
                        .translationX(toX)
                        .translationY(toY)
                        .scaleX(0.2f)
                        .scaleY(0.2f)
                        .alpha(0f)
                        .setInterpolator(new AccelerateInterpolator())
                        .setDuration(duration)
                        .setStartDelay(delay)
                        .setUpdateListener(anim -> child.syncBlurCornerRadiusWithViewScale())
                        .setListener(endListener)
                        .start();
            }
        }
    }

    private static List<CircularBubbleView> orderBy(List<? extends CircularBubbleView> children,
                                                    List<Integer> order) {
        if (order == null || order.size() != children.size()) return new ArrayList<>(children);
        List<CircularBubbleView> result = new ArrayList<>(children.size());
        for (int index : order) {
            if (index >= 0 && index < children.size()) result.add(children.get(index));
        }
        return result.size() == children.size() ? result : new ArrayList<>(children);
    }

    private static long waveDelay(int index, int count, int stagger) {
        int middle = Math.max(0, (count - 1) / 2);
        return Math.abs(index - middle) * (long) stagger;
    }

    /** 反向波浪收拢延迟：两侧边缘先动，向中心依次递增，奇偶数量下均左右对称。 */
    private static long reverseWaveDelay(int index, int count, int stagger) {
        if (count <= 1 || stagger <= 0) return 0L;
        float mid = (count - 1) / 2f;
        float maxDist = mid;
        return Math.max(0L, Math.round((maxDist - Math.abs(index - mid)) * stagger));
    }
}
