package io.github.qmryqmm.hyperopen.view;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import io.github.qmryqmm.hyperopen.util.BubbleBlurSpec;

/**
 * 顶层选中图标轮廓指示层（纯装饰，不拦截触摸，对所有布局样式生效）。
 * 在全屏边界内以 1.0x 屏幕像素绘制单圈灰白色轮廓，避免改动 CircularBubbleView 根裁切引发闪烁。
 */
public class WatchSelectionRingView extends View {

    private static final long SHOW_DURATION_MS = 155L;
    private static final long HIDE_DURATION_MS = 100L;
    private static final float STROKE_WIDTH_DP = 2.0f;
    private static final float OUTLINE_MAX_ALPHA = 215f;
    private static final int OUTLINE_R = 228;
    private static final int OUTLINE_G = 232;
    private static final int OUTLINE_B = 238;

    @Nullable
    private CircularBubbleView activeTarget;
    @Nullable
    private CircularBubbleView drawTarget;
    private float progress = 0f;
    @Nullable
    private ValueAnimator animator;

    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public WatchSelectionRingView(@NonNull Context context) {
        super(context);
        ringPaint.setStyle(Paint.Style.STROKE);
        setClickable(false);
        setFocusable(false);
        setWillNotDraw(false);
    }

    /** 切换当前高亮目标气泡；传 null 时平滑淡出隐藏。 */
    public void setTarget(@Nullable CircularBubbleView next) {
        if (next == activeTarget) {
            if (next != null) {
                invalidate();
            }
            return;
        }
        activeTarget = next;
        cancelAnimator();

        if (next != null) {
            drawTarget = next;
            if (!isAttachedToWindow()) {
                progress = 1f;
                invalidate();
                return;
            }
            final ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(SHOW_DURATION_MS);
            anim.setInterpolator(new OvershootInterpolator(1.35f));
            anim.addUpdateListener(a -> {
                progress = (Float) a.getAnimatedValue();
                invalidate();
            });
            anim.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (animator == anim) {
                        animator = null;
                    }
                }
            });
            animator = anim;
            anim.start();
        } else {
            if (drawTarget == null || progress <= 0.005f || !isAttachedToWindow()) {
                drawTarget = null;
                progress = 0f;
                invalidate();
                return;
            }
            final ValueAnimator anim = ValueAnimator.ofFloat(progress, 0f);
            anim.setDuration(HIDE_DURATION_MS);
            anim.setInterpolator(new DecelerateInterpolator());
            anim.addUpdateListener(a -> {
                progress = (Float) a.getAnimatedValue();
                invalidate();
            });
            anim.addListener(new AnimatorListenerAdapter() {
                private boolean canceled = false;

                @Override
                public void onAnimationCancel(Animator animation) {
                    canceled = true;
                }

                @Override
                public void onAnimationEnd(Animator animation) {
                    if (!canceled && animator == anim) {
                        animator = null;
                        drawTarget = null;
                        progress = 0f;
                        invalidate();
                    }
                }
            });
            animator = anim;
            anim.start();
        }
    }

    /** 在平移帧末同步重绘，确保轮廓与目标图标同帧贴合。 */
    public void syncPosition() {
        if (drawTarget != null && progress > 0.005f) {
            invalidate();
        }
    }

    /** 立即取消动画并清除选中轮廓。 */
    public void clear() {
        cancelAnimator();
        boolean had = drawTarget != null || activeTarget != null || progress > 0f;
        activeTarget = null;
        drawTarget = null;
        progress = 0f;
        if (had) {
            invalidate();
        }
    }

    private void cancelAnimator() {
        ValueAnimator anim = animator;
        animator = null;
        if (anim != null) {
            anim.cancel();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAnimator();
        activeTarget = null;
        drawTarget = null;
        progress = 0f;
        super.onDetachedFromWindow();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return false;
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (drawTarget == null
                || progress <= 0.005f
                || getWidth() <= 0
                || getHeight() <= 0
                || drawTarget.getVisibility() != View.VISIBLE
                || !drawTarget.isAttachedToWindow()) {
            return;
        }
        int tw = drawTarget.getWidth();
        int th = drawTarget.getHeight();
        float targetAlpha = drawTarget.getAlpha();
        if (tw <= 0 || th <= 0 || targetAlpha <= 0.01f) {
            return;
        }

        float offsetX = 0f;
        float offsetY = 0f;
        Object targetParent = drawTarget.getParent();
        if (targetParent instanceof View && targetParent != getParent()) {
            View parentView = (View) targetParent;
            offsetX = parentView.getX();
            offsetY = parentView.getY();
        }

        float cx = offsetX + drawTarget.getX() + tw * 0.5f;
        float cy = offsetY + drawTarget.getY() + th * 0.5f;
        float sx = drawTarget.getScaleX();
        float sy = drawTarget.getScaleY();
        float halfW = tw * 0.5f * sx;
        float halfH = th * 0.5f * sy;
        float baseCorner = BubbleBlurSpec.scaledCornerRadiusPx(
                Math.min(tw, th), drawTarget.getCornerRadiusPercent(), Math.min(sx, sy)
        );
        float density = getResources().getDisplayMetrics().density;
        float alphaP = Math.max(0f, Math.min(1f, progress)) * targetAlpha;
        float expandP = Math.max(0f, progress);
        float ringOutset = (1.5f + 1.5f * expandP) * density;
        float ringCorner = baseCorner + ringOutset;

        ringPaint.setStrokeWidth(STROKE_WIDTH_DP * density);
        ringPaint.setColor(Color.argb(Math.round(OUTLINE_MAX_ALPHA * alphaP), OUTLINE_R, OUTLINE_G, OUTLINE_B));
        canvas.drawRoundRect(
                cx - halfW - ringOutset,
                cy - halfH - ringOutset,
                cx + halfW + ringOutset,
                cy + halfH + ringOutset,
                ringCorner,
                ringCorner,
                ringPaint
        );
    }
}
