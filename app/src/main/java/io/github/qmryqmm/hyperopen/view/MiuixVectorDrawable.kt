package io.github.qmryqmm.hyperopen.view

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import io.github.qmryqmm.hyperopen.model.ShortcutItem
import java.util.concurrent.ConcurrentHashMap

/**
 * 将 Compose Miuix [ImageVector] 转为 Android [Drawable]，支持独立前景色与圆角/圆形底垫，
 * 并按 [ImageVector] 静态缓存解析后的 Path 与边界以减少重复构建开销。
 */
class MiuixVectorDrawable @JvmOverloads constructor(
    val vector: ImageVector,
    tintColor: Int,
    private val padEnabled: Boolean = false,
    private val padColor: Int = 0xFF2A82E4.toInt(),
    padAlpha: Float = ShortcutItem.DEFAULT_GLYPH_PAD_ALPHA,
    private val cornerRadiusPercent: Int = 50,
) : Drawable() {

    private data class PathElement(
        val path: android.graphics.Path,
        val paint: Paint,
    )

    private val elements = ArrayList<PathElement>(8)
    private val padPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val totalBounds: RectF

    // 图标前景色：永远忠实呈现指定的矢量颜色（100% 不透明）
    private val iconColor: Int = if (tintColor != 0) {
        Color.rgb(Color.red(tintColor), Color.green(tintColor), Color.blue(tintColor))
    } else {
        0xFFFFFFFF.toInt()
    }
    private val basePadAlpha: Int = Math.round(ShortcutItem.clampPadAlpha(padAlpha) * 255f)

    init {
        if (padEnabled) {
            val baseColor = if (padColor != 0) padColor else iconColor
            padPaint.style = Paint.Style.FILL
            padPaint.color = Color.argb(basePadAlpha, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
        }

        val parsed = getOrParseVector(vector)
        totalBounds = parsed.totalBounds

        for (spec in parsed.nodes) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = iconColor
                style = spec.style
                if (spec.style == Paint.Style.STROKE) {
                    strokeWidth = spec.strokeWidth
                    strokeCap = spec.strokeCap
                    strokeJoin = spec.strokeJoin
                    strokeMiter = spec.strokeMiter
                }
            }
            elements.add(PathElement(spec.path, paint))
        }
    }

    override fun draw(canvas: Canvas) {
        val b: Rect = bounds
        if (b.width() <= 0 || b.height() <= 0) return

        // 1) 绘制圆角/圆形底垫
        if (padEnabled) {
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()
            val halfRadius = Math.max(1f, Math.min(b.width(), b.height()) / 2f - 1f)
            // 圆角公式与 BubbleBlurSpec 保持统一
            val cornerRadius = io.github.qmryqmm.hyperopen.util.BubbleBlurSpec.cornerRadiusOfHalfSize(halfRadius, cornerRadiusPercent)
            canvas.drawRoundRect(
                cx - halfRadius,
                cy - halfRadius,
                cx + halfRadius,
                cy + halfRadius,
                cornerRadius,
                cornerRadius,
                padPaint,
            )
        }

        // 2) 按实际内容边界或 viewport 居中缩放绘制矢量线条
        val hasBounds = totalBounds.width() > 0f && totalBounds.height() > 0f
        val contentW = if (hasBounds) totalBounds.width() else (if (vector.viewportWidth > 0f) vector.viewportWidth else 24f)
        val contentH = if (hasBounds) totalBounds.height() else (if (vector.viewportHeight > 0f) vector.viewportHeight else 24f)
        val contentCenterX = if (hasBounds) totalBounds.centerX() else (if (vector.viewportWidth > 0f) vector.viewportWidth / 2f else 12f)
        val contentCenterY = if (hasBounds) totalBounds.centerY() else (if (vector.viewportHeight > 0f) vector.viewportHeight / 2f else 12f)

        val contentScaleFactor = if (padEnabled) 0.58f else 0.82f
        val scale = Math.min(b.width() / contentW, b.height() / contentH) * contentScaleFactor

        canvas.save()
        canvas.translate(b.exactCenterX(), b.exactCenterY())
        canvas.scale(scale, scale)
        canvas.translate(-contentCenterX, -contentCenterY)

        for (elem in elements) {
            canvas.drawPath(elem.path, elem.paint)
        }

        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        val clamped = alpha.coerceIn(0, 255)
        for (elem in elements) {
            elem.paint.alpha = clamped
        }
        padPaint.alpha = Math.round(basePadAlpha * (clamped / 255f))
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        for (elem in elements) {
            elem.paint.colorFilter = colorFilter
        }
    }

    override fun getIntrinsicWidth(): Int = (if (vector.viewportWidth > 0f) vector.viewportWidth else 24f).toInt() * 4
    override fun getIntrinsicHeight(): Int = (if (vector.viewportHeight > 0f) vector.viewportHeight else 24f).toInt() * 4

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        private class ParsedNodeSpec(
            val path: android.graphics.Path,
            val style: Paint.Style,
            val strokeWidth: Float,
            val strokeCap: Paint.Cap,
            val strokeJoin: Paint.Join,
            val strokeMiter: Float,
        )

        private class ParsedVector(
            val nodes: List<ParsedNodeSpec>,
            val totalBounds: RectF,
        )

        private val PARSED_VECTOR_CACHE = ConcurrentHashMap<ImageVector, ParsedVector>()

        private fun getOrParseVector(vector: ImageVector): ParsedVector {
            PARSED_VECTOR_CACHE[vector]?.let { return it }

            val nodes = ArrayList<ParsedNodeSpec>(8)
            val totalCombinedPath = android.graphics.Path()

            fun traverse(group: VectorGroup, parentMatrix: android.graphics.Matrix) {
                val groupMatrix = android.graphics.Matrix(parentMatrix).apply {
                    preTranslate(group.translationX, group.translationY)
                    preTranslate(group.pivotX, group.pivotY)
                    preRotate(group.rotation)
                    preScale(group.scaleX, group.scaleY)
                    preTranslate(-group.pivotX, -group.pivotY)
                }

                for (node in group) {
                    when (node) {
                        is VectorPath -> {
                            val originalPath = node.pathData.toPath().asAndroidPath()
                            val transformedPath = android.graphics.Path()
                            originalPath.transform(groupMatrix, transformedPath)
                            totalCombinedPath.addPath(transformedPath)

                            if (node.stroke != null) {
                                val style = Paint.Style.STROKE
                                val strokeWidth = if (node.strokeLineWidth > 0f) node.strokeLineWidth else 1.75f
                                val strokeCap = when (node.strokeLineCap) {
                                    StrokeCap.Round -> Paint.Cap.ROUND
                                    StrokeCap.Square -> Paint.Cap.SQUARE
                                    else -> Paint.Cap.BUTT
                                }
                                val strokeJoin = when (node.strokeLineJoin) {
                                    StrokeJoin.Round -> Paint.Join.ROUND
                                    StrokeJoin.Bevel -> Paint.Join.BEVEL
                                    else -> Paint.Join.MITER
                                }
                                nodes.add(
                                    ParsedNodeSpec(
                                        path = transformedPath,
                                        style = style,
                                        strokeWidth = strokeWidth,
                                        strokeCap = strokeCap,
                                        strokeJoin = strokeJoin,
                                        strokeMiter = node.strokeLineMiter,
                                    )
                                )
                            } else {
                                nodes.add(
                                    ParsedNodeSpec(
                                        path = transformedPath,
                                        style = Paint.Style.FILL,
                                        strokeWidth = 0f,
                                        strokeCap = Paint.Cap.BUTT,
                                        strokeJoin = Paint.Join.MITER,
                                        strokeMiter = 4f,
                                    )
                                )
                            }
                        }
                        is VectorGroup -> traverse(node, groupMatrix)
                    }
                }
            }

            traverse(vector.root, android.graphics.Matrix())
            val bounds = RectF()
            totalCombinedPath.computeBounds(bounds, true)

            val parsed = ParsedVector(nodes, bounds)
            PARSED_VECTOR_CACHE.putIfAbsent(vector, parsed)
            return parsed
        }
    }
}
