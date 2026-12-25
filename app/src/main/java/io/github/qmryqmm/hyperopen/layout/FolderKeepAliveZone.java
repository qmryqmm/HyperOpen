package io.github.qmryqmm.hyperopen.layout;

import android.graphics.PointF;

import java.util.List;

/**
 * 文件夹展开态的保活区域与扇区模式动态远程护航判定（真机容器与预览共用）。
 * 组合父图标圈、子项圈与胶囊走廊替代单一 360° 大圆，减少向无子项方向滑出时的拖曳距离。
 */
public final class FolderKeepAliveZone {

    /** 父文件夹核心保活半径倍率（高于 0.95x 命中阈值，提供足够反向滑动缓冲余量） */
    private static final float PARENT_KEEP_RATIO = 1.55f;
    /** 子气泡保活半径相对于父图标的保底倍率（保证缩小子图标时仍严格大于 0.95x 命中阈值） */
    private static final float SUB_KEEP_PARENT_FLOOR_RATIO = 1.15f;
    /** 子气泡保活半径相对于子图标的倍率 */
    private static final float SUB_KEEP_CHILD_RATIO = 1.25f;
    /** 父→子及相邻子项连线胶囊走廊半宽倍率 */
    private static final float CORRIDOR_HALF_WIDTH_RATIO = 0.85f;
    /** 扇区模式远程护航单调收缩距离余量倍率 */
    private static final float REMOTE_ESCORT_MARGIN_RATIO = 0.90f;
    /** 扇区模式远程入口→父/子项接近走廊半宽倍率 */
    private static final float REMOTE_ESCORT_CORRIDOR_RATIO = 0.95f;

    private final float folderX;
    private final float folderY;
    private final int subCount;
    private final float[] subXs;
    private final float[] subYs;

    private final float parentKeepRadiusSq;
    private final float subKeepRadiusSq;
    private final float corridorHalfWidthSq;
    private final float escortCorridorHalfWidthSq;
    private final float escortMargin;

    private final float escortOriginX;
    private final float escortOriginY;
    private boolean remoteEscortActive;
    private float escortMaxDistToSkeleton;
    /** 是否已离开过文件夹图标中心（防展开瞬间原地立即触发收起） */
    private boolean collapseArmed = false;

    /** 初始化核心保活区几何，并在允许时开启扇区模式的初始远程护航走廊。 */
    public FolderKeepAliveZone(float folderX,
                               float folderY,
                               List<PointF> subPoints,
                               float parentIconSizePx,
                               float childIconSizePx,
                               boolean allowRemoteEscort,
                               boolean hasOriginTouch,
                               float originTouchX,
                               float originTouchY) {
        this.folderX = folderX;
        this.folderY = folderY;
        this.subCount = subPoints != null ? subPoints.size() : 0;
        this.subXs = new float[this.subCount];
        this.subYs = new float[this.subCount];
        for (int i = 0; i < this.subCount; i++) {
            PointF p = subPoints.get(i);
            if (p != null) {
                this.subXs[i] = p.x;
                this.subYs[i] = p.y;
            } else {
                this.subXs[i] = folderX;
                this.subYs[i] = folderY;
            }
        }

        float safeParent = Math.max(1f, parentIconSizePx);
        float safeChild = Math.max(1f, childIconSizePx);
        float maxIcon = Math.max(safeParent, safeChild);

        float parentKeepRadius = safeParent * PARENT_KEEP_RATIO;
        float subKeepRadius = Math.max(
                safeParent * SUB_KEEP_PARENT_FLOOR_RATIO,
                safeChild * SUB_KEEP_CHILD_RATIO
        );
        float corridorHalfWidth = maxIcon * CORRIDOR_HALF_WIDTH_RATIO;
        float escortCorridorHalfWidth = maxIcon * REMOTE_ESCORT_CORRIDOR_RATIO;

        this.parentKeepRadiusSq = parentKeepRadius * parentKeepRadius;
        this.subKeepRadiusSq = subKeepRadius * subKeepRadius;
        this.corridorHalfWidthSq = corridorHalfWidth * corridorHalfWidth;
        this.escortCorridorHalfWidthSq = escortCorridorHalfWidth * escortCorridorHalfWidth;
        this.escortMargin = maxIcon * REMOTE_ESCORT_MARGIN_RATIO;

        this.escortOriginX = originTouchX;
        this.escortOriginY = originTouchY;
        if (allowRemoteEscort && hasOriginTouch && !isInCoreZone(originTouchX, originTouchY)) {
            this.remoteEscortActive = true;
            this.escortMaxDistToSkeleton = minDistToCoreSkeleton(originTouchX, originTouchY) + this.escortMargin;
        } else {
            this.remoteEscortActive = false;
            this.escortMaxDistToSkeleton = 0f;
        }
    }

    /** 命中任意子气泡时调用：立即结束初始远程护航，并武装回指文件夹收起 */
    public void onSubBubbleHit() {
        remoteEscortActive = false;
        collapseArmed = true;
    }

    /** 手指离开文件夹图标命中区后武装回指收起判定 */
    public void armCollapse() {
        collapseArmed = true;
    }

    /** 当前是否已允许选中父文件夹图标以触发停留收起 */
    public boolean isCollapseArmed() {
        return collapseArmed;
    }

    /** 判定父文件夹图标是否赢过子气泡命中（Voronoi 仲裁：在阈值内且不远于最近子项） */
    public static boolean isParentFolderHit(float folderDist, float folderHitThreshold, float minSubDist) {
        return folderHitThreshold > 0f && folderDist < folderHitThreshold && folderDist <= minSubDist;
    }

    /** 统一悬停展开与回指收起的延迟阈值（与展开延迟共用，保底 100ms） */
    public static long resolveHoverDelayMs(int configuredDelayMs) {
        return Math.max(100, configuredDelayMs);
    }

    /** 判定当前手指位置是否应当收起文件夹；返回 true 表示已离开核心保活区及有效护航走廊。 */
    public boolean shouldDismiss(float touchX, float touchY) {
        if (isInCoreZone(touchX, touchY)) {
            remoteEscortActive = false;
            return false;
        }
        if (!remoteEscortActive) {
            return true;
        }
        float distToSkeleton = minDistToCoreSkeleton(touchX, touchY);
        if (distToSkeleton > escortMaxDistToSkeleton) {
            remoteEscortActive = false;
            return true;
        }
        escortMaxDistToSkeleton = Math.min(escortMaxDistToSkeleton, distToSkeleton + escortMargin);
        if (!isInRemoteApproachCorridor(touchX, touchY)) {
            remoteEscortActive = false;
            return true;
        }
        return false;
    }

    /** 手指是否位于父图标 + 子项包络 + 连线走廊组成的核心保活区内 */
    public boolean isInCoreZone(float x, float y) {
        if (distSq(x, y, folderX, folderY) <= parentKeepRadiusSq) {
            return true;
        }
        for (int i = 0; i < subCount; i++) {
            float sx = subXs[i];
            float sy = subYs[i];
            if (distSq(x, y, sx, sy) <= subKeepRadiusSq) {
                return true;
            }
            if (distSqToSegment(x, y, folderX, folderY, sx, sy) <= corridorHalfWidthSq) {
                return true;
            }
            if (i + 1 < subCount
                    && distSqToSegment(x, y, sx, sy, subXs[i + 1], subYs[i + 1]) <= corridorHalfWidthSq) {
                return true;
            }
        }
        return false;
    }

    private boolean isInRemoteApproachCorridor(float x, float y) {
        if (distSqToSegment(x, y, escortOriginX, escortOriginY, folderX, folderY) <= escortCorridorHalfWidthSq) {
            return true;
        }
        for (int i = 0; i < subCount; i++) {
            if (distSqToSegment(x, y, escortOriginX, escortOriginY, subXs[i], subYs[i]) <= escortCorridorHalfWidthSq) {
                return true;
            }
        }
        return false;
    }

    private float minDistToCoreSkeleton(float x, float y) {
        float minSq = distSq(x, y, folderX, folderY);
        for (int i = 0; i < subCount; i++) {
            float segSq = distSqToSegment(x, y, folderX, folderY, subXs[i], subYs[i]);
            if (segSq < minSq) {
                minSq = segSq;
            }
        }
        return (float) Math.sqrt(minSq);
    }

    private static float distSq(float x1, float y1, float x2, float y2) {
        float dx = x1 - x2;
        float dy = y1 - y2;
        return dx * dx + dy * dy;
    }

    private static float distSqToSegment(float px, float py, float ax, float ay, float bx, float by) {
        float abx = bx - ax;
        float aby = by - ay;
        float lenSq = abx * abx + aby * aby;
        if (lenSq <= 1e-4f) {
            return distSq(px, py, ax, ay);
        }
        float t = ((px - ax) * abx + (py - ay) * aby) / lenSq;
        if (t < 0f) {
            t = 0f;
        } else if (t > 1f) {
            t = 1f;
        }
        float projX = ax + t * abx;
        float projY = ay + t * aby;
        return distSq(px, py, projX, projY);
    }
}
