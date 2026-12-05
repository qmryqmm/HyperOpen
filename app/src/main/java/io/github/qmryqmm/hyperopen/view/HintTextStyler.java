package io.github.qmryqmm.hyperopen.view;

import android.graphics.Color;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

import io.github.qmryqmm.hyperopen.model.ShortcutItem;

/**
 * 提示胶囊文字样式驱动器，将 ShortcutItem 的 hint* 配置应用到标题/副标题 TextView。
 * SystemUI 与应用内预览共用以保证渲染一致；最终透明度为基色 alpha 与 hint*Alpha 的乘积。
 */
public final class HintTextStyler {

    /** 描边固定深色：覆盖亮色文字在浅色壁纸上的可读性 */
    private static final int STROKE_COLOR = 0xB3000000;
    /** 投影颜色（黑色柔光） */
    private static final int SHADOW_COLOR = 0x99000000;
    /** 字间距滑条系数：滑条值 ×0.05em（-2~+6 → -0.1~+0.3em） */
    private static final float LETTER_SPACING_UNIT = 0.05f;

    private HintTextStyler() {
    }

    /** 按快捷方式配置应用文案、显隐、颜色透明度、投影、描边、字重（仅标题）与字间距 */
    public static void apply(TextView tv, ShortcutItem item, boolean isTitle) {
        apply(tv, item, isTitle, null);
    }

    public static void apply(TextView tv, ShortcutItem item, boolean isTitle, io.github.qmryqmm.hyperopen.config.HyperOpenConfig config) {
        if (tv == null) return;
        boolean show;
        if (item != null && item.followGlobalHintStyle) {
            show = isTitle ? (config == null || config.defaultShowHintTitle)
                           : (config == null || config.defaultShowHintSubtitle);
        } else if (item != null) {
            show = isTitle ? item.showHintTitle : item.showHintSubtitle;
        } else {
            show = isTitle ? (config == null || config.defaultShowHintTitle)
                           : (config == null || config.defaultShowHintSubtitle);
        }
        tv.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) {
            return;
        }

        if (item != null) {
            if (isTitle) {
                tv.setText(item.title == null ? "" : item.title);
            } else {
                tv.setText(item.subtitle == null ? "" : item.subtitle);
            }
        }

        int color;
        float alpha;
        int shadow;
        int stroke;
        int weight;
        float spacing;

        if (item.followGlobalHintStyle) {
            // 跟随全局配置：颜色按全局模式（默认智能跟随图标底色），质感/版式全取全局
            color = isTitle ? item.resolveHintTitleColor(config) : item.resolveHintSubtitleColor(config);
            alpha = isTitle ? 1.0f : 0.82f;
            shadow = (config != null) ? config.defaultHintTextShadow : 0;
            stroke = (config != null) ? config.defaultHintTextStroke : 0;
            weight = (config != null) ? config.defaultHintTextWeight : 3;
            spacing = (config != null) ? config.defaultHintTextLetterSpacing : 0f;
        } else {
            // 单独自定义覆盖
            color = isTitle ? (item.hintTextColor != 0 ? item.hintTextColor : item.resolveIconPrimaryColor())
                            : (item.hintTextColorSub != 0 ? item.hintTextColorSub : (item.hintTextColor != 0 ? item.hintTextColor : item.resolveIconPrimaryColor()));
            alpha = isTitle ? item.resolveHintTitleAlpha() : item.resolveHintSubtitleAlpha();
            shadow = Math.max(0, item.hintTextShadow);
            stroke = Math.max(0, item.hintTextStroke);
            weight = (item.hintTextWeight >= 0) ? item.hintTextWeight : 3;
            spacing = item.hintTextLetterSpacing;
        }

        int baseAlpha = color >>> 24;
        if (baseAlpha == 0) {
            baseAlpha = 255;
        }
        int finalAlpha = Math.max(1, Math.min(255, Math.round(baseAlpha * alpha)));
        tv.setTextColor((color & 0x00FFFFFF) | (finalAlpha << 24));

        float density = tv.getResources().getDisplayMetrics().density;
        tv.setShadowLayer(shadow / 20f * 4f, 0f, 0f, SHADOW_COLOR);
        if (tv instanceof StrokeTextView) {
            ((StrokeTextView) tv).setStroke(stroke * density, STROKE_COLOR);
        }
        if (isTitle) {
            applyTitleWeight(tv, weight);
        }
        tv.setLetterSpacing(spacing * LETTER_SPACING_UNIT);
    }

    /** 复位为默认提示样式（白标题 / 0xAA 副标题，质感参数沿用全局配置） */
    public static void reset(TextView tv, boolean isTitle) {
        reset(tv, isTitle, null);
    }

    public static void reset(TextView tv, boolean isTitle, io.github.qmryqmm.hyperopen.config.HyperOpenConfig config) {
        if (tv == null) return;
        boolean show = isTitle ? (config == null || config.defaultShowHintTitle)
                               : (config == null || config.defaultShowHintSubtitle);
        tv.setVisibility(show ? View.VISIBLE : View.GONE);
        tv.setTextColor(isTitle ? Color.WHITE : 0xAAFFFFFF);
        int shadow = (config != null) ? Math.max(0, config.defaultHintTextShadow) : 0;
        int stroke = (config != null) ? Math.max(0, config.defaultHintTextStroke) : 0;
        int weight = (config != null && config.defaultHintTextWeight >= 0) ? config.defaultHintTextWeight : 3;
        float spacing = (config != null) ? config.defaultHintTextLetterSpacing : 0f;

        float density = tv.getResources().getDisplayMetrics().density;
        if (shadow > 0) {
            tv.setShadowLayer(shadow / 20f * 4f, 0f, 0f, SHADOW_COLOR);
        } else {
            tv.setShadowLayer(0f, 0f, 0f, 0);
        }
        if (tv instanceof StrokeTextView) {
            ((StrokeTextView) tv).setStroke(stroke * density, STROKE_COLOR);
        }
        tv.setLetterSpacing(spacing * LETTER_SPACING_UNIT);
        if (isTitle) {
            applyTitleWeight(tv, weight);
        }
    }

    /** 设置标题四档字重：0 Light / 1 Regular / 2 Medium / 3 Bold（假粗体） */
    private static void applyTitleWeight(TextView tv, int weight) {
        switch (weight) {
            case 0:
                tv.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
                tv.getPaint().setFakeBoldText(false);
                break;
            case 1:
                tv.setTypeface(Typeface.DEFAULT);
                tv.getPaint().setFakeBoldText(false);
                break;
            case 2:
                tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                tv.getPaint().setFakeBoldText(false);
                break;
            default:
                tv.setTypeface(Typeface.DEFAULT);
                tv.getPaint().setFakeBoldText(true);
                break;
        }
    }

    /** 取 TextView 当前 sp 字号（编辑页预览卡对齐胶囊观感用） */
    public static float getTextSizeSp(TextView tv) {
        return tv.getTextSize() / tv.getResources().getDisplayMetrics().scaledDensity;
    }

    /** 稳定的 sp→px（编辑页预览卡尺寸用） */
    public static float spToPx(View v, float sp) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp,
                v.getResources().getDisplayMetrics());
    }
}
