package io.github.qmryqmm.hyperopen.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.widget.TextView;

/**
 * 支持“填充 + 对比描边”双层文字的 TextView，供提示胶囊标题/副标题共用并由 HintTextStyler 驱动。
 * onDraw 先以 STROKE 模式绘制轮廓，再还原绘制正常填充；strokePx <= 0 时直接走默认单遍绘制。
 */
public class StrokeTextView extends TextView {

    /** 描边半宽（px），0 = 关闭描边 */
    private float strokePx = 0f;
    /** 描边颜色（通常深色，保证亮色文字在浅色壁纸上可读） */
    private int strokeColor = 0xB3000000;

    public StrokeTextView(Context context) {
        super(context);
    }

    /** 设置描边半宽（px，双向外扩）与颜色；widthPx <= 0 时关闭描边 */
    public void setStroke(float widthPx, int color) {
        if (this.strokePx != widthPx || this.strokeColor != color) {
            this.strokePx = widthPx;
            this.strokeColor = color;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (strokePx <= 0f) {
            super.onDraw(canvas);
            return;
        }
        Paint p = getPaint();
        int oldColor = p.getColor();
        Paint.Style oldStyle = p.getStyle();
        float oldStrokeWidth = p.getStrokeWidth();
        Paint.Join oldJoin = p.getStrokeJoin();

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(strokePx * 2f);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(strokeColor);
        super.onDraw(canvas);

        p.setColor(oldColor);
        p.setStyle(oldStyle);
        p.setStrokeWidth(oldStrokeWidth);
        p.setStrokeJoin(oldJoin);
        super.onDraw(canvas);
    }
}
