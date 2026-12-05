package io.github.qmryqmm.hyperopen.view;

import android.graphics.Canvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

/**
 * 图标幻影层：在放大气泡的玻璃层内绘制被压盖邻居图标的模糊虚影。
 * API 33+ 使用 RenderNode 录制并施加 RenderEffect，最终由气泡根层 Outline 完成圆角裁切。
 */
public final class IconGhostLayer {

    private static final float FOOTPRINT_MARGIN = 1.2f;

    @NonNull
    private final List<CircularBubbleView> mainBubbles;
    @NonNull
    private final List<CircularBubbleView> subBubbles;
    private float maxScale;
    private float blurRadiusPx;
    private float effectRadiusPx = -1f;
    private RenderEffect blurEffect;
    private CircularBubbleView excludedSource;
    private long tmpSig;
    private int tmpOverlapCount;

    public IconGhostLayer(@NonNull List<CircularBubbleView> mainBubbles,
                          @NonNull List<CircularBubbleView> subBubbles,
                          float maxScale) {
        this.mainBubbles = mainBubbles;
        this.subBubbles = subBubbles;
        this.maxScale = Math.max(1f, maxScale);
    }

    public void setMaxScale(float maxScale) {
        this.maxScale = Math.max(1f, maxScale);
    }

    public void setBlurRadiusPx(float blurRadiusPx) {
        this.blurRadiusPx = Math.max(0f, blurRadiusPx);
    }

    public float getBlurRadiusPx() {
        return blurRadiusPx;
    }

    public void setExcludedSource(@Nullable CircularBubbleView source) {
        excludedSource = source;
    }

    /** 直接绘制重叠邻居虚影（API 31-32 回退路径，由宿主 View 施加模糊） */
    public boolean drawDirect(@NonNull Canvas canvas, @NonNull CircularBubbleView target, float targetScale) {
        if (blurRadiusPx <= 0f) return false;
        int targetWidth = target.getWidth();
        int targetHeight = target.getHeight();
        if (targetWidth <= 0 || targetHeight <= 0) return false;

        float centerX = target.getX() + targetWidth / 2f;
        float centerY = target.getY() + targetHeight / 2f;
        float targetRadius = Math.max(targetWidth, targetHeight) / 2f * targetScale;

        boolean drawnMain = drawDirectList(canvas, mainBubbles, target, centerX, centerY, targetRadius);
        boolean drawnSub = drawDirectList(canvas, subBubbles, target, centerX, centerY, targetRadius);
        return drawnMain || drawnSub;
    }

    private boolean drawDirectList(@NonNull Canvas canvas,
                                   @NonNull List<CircularBubbleView> list,
                                   @NonNull CircularBubbleView target,
                                   float centerX,
                                   float centerY,
                                   float targetRadius) {
        boolean drawn = false;
        float targetZ = target.getTranslationZ();
        for (int index = 0, count = list.size(); index < count; index++) {
            CircularBubbleView neighbor = list.get(index);
            if (!shouldDrawNeighbor(neighbor, target, targetZ)) continue;

            int neighborWidth = neighbor.getWidth();
            int neighborHeight = neighbor.getHeight();
            if (neighborWidth <= 0 || neighborHeight <= 0) continue;

            float scale = Math.max(0.1f, neighbor.getScaleX());
            float neighborX = neighbor.getX() + neighborWidth / 2f;
            float neighborY = neighbor.getY() + neighborHeight / 2f;
            float neighborRadius = Math.max(neighborWidth, neighborHeight) / 2f * scale;
            float distance = (float) Math.hypot(neighborX - centerX, neighborY - centerY);
            if (distance > targetRadius + neighborRadius) continue;

            canvas.save();
            canvas.translate(neighborX - centerX, neighborY - centerY);
            canvas.scale(scale, scale);
            canvas.translate(-neighborWidth / 2f, -neighborHeight / 2f);
            drawVisualWithAlpha(canvas, neighbor);
            canvas.restore();
            drawn = true;
        }
        return drawn;
    }

    /** 使用 RenderNode 录制并模糊重叠邻居虚影（API 33+） */
    public boolean drawGhost(@NonNull Canvas canvas, @NonNull CircularBubbleView target) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || blurRadiusPx <= 0f) {
            discardTargetGhostDisplayList(target);
            return false;
        }
        int width = target.getWidth();
        int height = target.getHeight();
        if (width <= 0 || height <= 0) {
            discardTargetGhostDisplayList(target);
            return false;
        }

        int size = footprintSizePx(target);
        float half = size / 2f;
        float centerX = target.getX() + width / 2f;
        float centerY = target.getY() + height / 2f;
        computeGhostState(target, size, centerX, centerY, half, blurRadiusPx);
        if (tmpOverlapCount == 0) {
            discardTargetGhostDisplayList(target);
            return false;
        }

        RenderNode node = target.ghostNode;
        if (node == null || target.ghostSizePx != size) {
            if (node != null) {
                node.discardDisplayList();
            }
            node = new RenderNode("HyperOpenIconGhost");
            node.setPosition(0, 0, size, size);
            target.ghostNode = node;
            target.ghostSizePx = size;
            target.ghostRecordValid = false;
        }

        float effectiveBlur = blurRadiusPx;
        boolean effectChanged = (blurEffect == null || Math.abs(effectiveBlur - effectRadiusPx) > 0.5f);
        if (effectChanged) {
            effectRadiusPx = effectiveBlur;
            blurEffect = RenderEffect.createBlurEffect(effectiveBlur, effectiveBlur, Shader.TileMode.CLAMP);
        }
        if (effectChanged || !target.ghostRecordValid || target.ghostRecordSignature != tmpSig || !node.hasDisplayList()) {
            recordExcluding(node, size, target, centerX, centerY, half);
            node.setRenderEffect(blurEffect);
            node.setAlpha(1f);
            target.ghostRecordSignature = tmpSig;
            target.ghostRecordValid = true;
        }
        canvas.save();
        canvas.translate(-half, -half);
        canvas.drawRenderNode(node);
        canvas.restore();
        return true;
    }

    private static void discardTargetGhostDisplayList(@NonNull CircularBubbleView target) {
        target.ghostRecordValid = false;
        target.ghostRecordSignature = 0L;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                && target.ghostNode != null
                && target.ghostNode.hasDisplayList()) {
            target.ghostNode.discardDisplayList();
        }
    }

    private void computeGhostState(@NonNull CircularBubbleView target,
                                   int size,
                                   float centerX,
                                   float centerY,
                                   float half,
                                   float blurPx) {
        tmpOverlapCount = 0;
        long h = 17L;
        h = 31L * h + size;
        h = 31L * h + Math.round(centerX * 2f);
        h = 31L * h + Math.round(centerY * 2f);
        h = 31L * h + Math.round(blurPx * 2f);
        h = 31L * h + System.identityHashCode(excludedSource);
        tmpSig = h;

        float targetZ = target.getTranslationZ();
        scanListForGhostState(mainBubbles, target, centerX, centerY, half, targetZ);
        scanListForGhostState(subBubbles, target, centerX, centerY, half, targetZ);
    }

    private void scanListForGhostState(@NonNull List<CircularBubbleView> list,
                                       @NonNull CircularBubbleView target,
                                       float centerX,
                                       float centerY,
                                       float half,
                                       float targetZ) {
        long h = tmpSig;
        for (int index = 0, count = list.size(); index < count; index++) {
            CircularBubbleView neighbor = list.get(index);
            if (!shouldDrawNeighbor(neighbor, target, targetZ)) continue;

            int neighborWidth = neighbor.getWidth();
            int neighborHeight = neighbor.getHeight();
            if (neighborWidth <= 0 || neighborHeight <= 0) continue;

            float scaleX = Math.max(0.1f, neighbor.getScaleX());
            float scaleY = Math.max(0.1f, neighbor.getScaleY());
            float neighborX = neighbor.getX() + neighborWidth / 2f;
            float neighborY = neighbor.getY() + neighborHeight / 2f;
            float footprintWidth = neighborWidth * scaleX / 2f + half;
            float footprintHeight = neighborHeight * scaleY / 2f + half;
            if (Math.abs(neighborX - centerX) <= footprintWidth
                    && Math.abs(neighborY - centerY) <= footprintHeight) {
                tmpOverlapCount++;
                h = 31L * h + System.identityHashCode(neighbor);
                h = 31L * h + Math.round(neighborX * 2f);
                h = 31L * h + Math.round(neighborY * 2f);
                h = 31L * h + neighborWidth;
                h = 31L * h + neighborHeight;
                h = 31L * h + Math.round(scaleX * 1000f);
                h = 31L * h + Math.round(scaleY * 1000f);
                h = 31L * h + Math.round(neighbor.getAlpha() * 255f);
                h = 31L * h + neighbor.ghostVisualContentSignature();
            }
        }
        tmpSig = h;
    }

    private int footprintSizePx(@NonNull CircularBubbleView target) {
        int width = target.getWidth();
        int height = target.getHeight();
        if (width <= 0 || height <= 0) return 2;
        int padding = (int) Math.ceil(blurRadiusPx * 2f);
        return Math.max(2, (int) Math.ceil(Math.max(width, height) * maxScale * FOOTPRINT_MARGIN) + padding);
    }

    private void recordExcluding(@NonNull RenderNode node,
                                 int size,
                                 @NonNull CircularBubbleView target,
                                 float centerX,
                                 float centerY,
                                 float half) {
        Canvas recording = node.beginRecording(size, size);
        recording.translate(half - centerX, half - centerY);
        drawAllExcept(recording, mainBubbles, target, centerX, centerY, half);
        drawAllExcept(recording, subBubbles, target, centerX, centerY, half);
        node.endRecording();
    }

    private void drawAllExcept(@NonNull Canvas canvas,
                               @NonNull List<CircularBubbleView> list,
                               @NonNull CircularBubbleView target,
                               float centerX,
                               float centerY,
                               float half) {
        float targetZ = target.getTranslationZ();
        for (int index = 0, count = list.size(); index < count; index++) {
            CircularBubbleView neighbor = list.get(index);
            if (!shouldDrawNeighbor(neighbor, target, targetZ)) continue;

            int neighborWidth = neighbor.getWidth();
            int neighborHeight = neighbor.getHeight();
            if (neighborWidth <= 0 || neighborHeight <= 0) continue;

            float scaleX = Math.max(0.1f, neighbor.getScaleX());
            float scaleY = Math.max(0.1f, neighbor.getScaleY());
            float neighborX = neighbor.getX() + neighborWidth / 2f;
            float neighborY = neighbor.getY() + neighborHeight / 2f;
            float footprintWidth = neighborWidth * scaleX / 2f + half;
            float footprintHeight = neighborHeight * scaleY / 2f + half;
            if (Math.abs(neighborX - centerX) > footprintWidth
                    || Math.abs(neighborY - centerY) > footprintHeight) {
                continue;
            }

            canvas.save();
            canvas.translate(neighborX, neighborY);
            canvas.scale(scaleX, scaleY);
            canvas.translate(-neighborWidth / 2f, -neighborHeight / 2f);
            drawVisualWithAlpha(canvas, neighbor);
            canvas.restore();
        }
    }

    private boolean shouldDrawNeighbor(@NonNull CircularBubbleView neighbor,
                                       @NonNull CircularBubbleView target,
                                       float targetZ) {
        return neighbor != target
                && !(neighbor == excludedSource && target.isSubBubbleView())
                && neighbor.getVisibility() == android.view.View.VISIBLE
                && neighbor.getTranslationZ() < targetZ
                && neighbor.getAlpha() > 0.002f;
    }

    private void drawVisualWithAlpha(@NonNull Canvas canvas, @NonNull CircularBubbleView neighbor) {
        float alpha = neighbor.getAlpha();
        if (alpha < 0.998f) {
            canvas.saveLayerAlpha(0, 0, neighbor.getWidth(), neighbor.getHeight(),
                    Math.round(alpha * 255f));
            neighbor.drawVisualForGhost(canvas);
            canvas.restore();
        } else {
            neighbor.drawVisualForGhost(canvas);
        }
    }
}
