package io.github.qmryqmm.hyperopen.config;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.qmryqmm.hyperopen.model.ShortcutItem;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 验证 HyperOpenConfig 多来源解析、旧版配置迁移、材质降级及快捷方式序列化逻辑。 */
public class HyperOpenConfigTest {

    private static final class MapValueSource implements HyperOpenConfig.ValueSource {
        private final Map<String, Object> values = new HashMap<>();

        MapValueSource put(String key, Object val) {
            values.put(key, val);
            return this;
        }

        @Override
        public boolean contains(String key) {
            return values.containsKey(key);
        }

        @Override
        public int getInt(String key, int def) {
            Object v = values.get(key);
            return v instanceof Number ? ((Number) v).intValue() : def;
        }

        @Override
        public float getFloat(String key, float def) {
            Object v = values.get(key);
            if (!(v instanceof Number)) return def;
            float f = ((Number) v).floatValue();
            return (Float.isNaN(f) || Float.isInfinite(f)) ? def : f;
        }

        @Override
        public boolean getBoolean(String key, boolean def) {
            Object v = values.get(key);
            return v instanceof Boolean ? (Boolean) v : def;
        }

        @Override
        public String getString(String key, String def) {
            Object v = values.get(key);
            return v instanceof String ? (String) v : def;
        }
    }

    private static void putBackup(JSONObject values, String key, String type, Object v) throws Exception {
        JSONObject entry = new JSONObject();
        entry.put("t", type);
        entry.put("v", v);
        values.put(key, entry);
    }

    @Test
    public void fromValueSourceMatchesFromBackupValuesAcrossAllCategories() throws Exception {
        MapValueSource src = new MapValueSource();
        JSONObject backup = new JSONObject();

        Object[][] entries = {
                {"material_style", "i", HyperOpenConfig.MATERIAL_SOFT_GLASS},
                {"offset_y", "i", 142},
                {"region_diameter", "i", 268},
                {"show_region_bg", "b", true},
                {"show_header_pill_bg", "b", true},
                {"show_header_pill", "b", false},
                {"header_top_margin", "i", 160},
                {"header_title_size", "i", 20},
                {"header_subtitle_size", "i", 13},
                {"header_blur_radius", "i", 36},
                {"header_text_centered", "b", false},
                {"icon_size", "i", 68},
                {"max_icon_count", "i", 9},
                {"layout_style", "i", HyperOpenConfig.LAYOUT_RING},
                {"honeycomb_pan_mode", "b", true},
                {"selected_icon_ring_enabled", "b", false},
                {"stock_system_region", "b", false},
                {"ring_sector_mode", "b", false},
                {"sector_line_color", "i", 0xFF334455},
                {"sector_line_alpha", "f", 0.72f},
                {"sector_dash_length", "i", 10},
                {"sector_dash_gap", "i", 4},
                {"sector_line_width", "f", 2.25f},
                {"sector_highlight_enabled", "b", false},
                {"anim_duration_ms", "i", 410},
                {"panel_expand_anim_type", "i", HyperOpenConfig.PANEL_EXPAND_FADE_SCALE},
                {"panel_expand_stagger_ms", "i", 18},
                {"dismiss_anim_enabled", "b", false},
                {"panel_collapse_anim_type", "i", HyperOpenConfig.PANEL_COLLAPSE_STOCK_LINE},
                {"panel_collapse_duration_ms", "i", 165},
                {"panel_collapse_stagger_ms", "i", 8},
                {"panel_selected_pop_scale", "f", 1.42f},
                {"global_hint_color_mode", "i", HyperOpenConfig.HINT_COLOR_MODE_CUSTOM},
                {"global_hint_custom_color", "i", 0xFF112233},
                {"default_hint_text_stroke", "i", 2},
                {"default_hint_text_shadow", "i", 35},
                {"default_hint_text_weight", "i", 2},
                {"default_hint_text_letter_spacing", "f", 1.5f},
                {"default_show_hint_title", "b", false},
                {"default_show_hint_subtitle", "b", false},
                {"folder_hover_delay_ms", "i", 340},
                {"folder_child_display_range_scale", "f", 1.35f},
                {"folder_child_direction_mode", "i", HyperOpenConfig.FOLDER_CHILD_DIRECTION_CUSTOM},
                {"folder_child_direction_offset_deg", "f", -35f},
                {"folder_child_order_mode", "i", 3},
                {"folder_child_min_gap_dp", "i", 12},
                {"folder_child_size_scale", "f", 0.85f},
                {"folder_child_expand_anim_type", "i", HyperOpenConfig.FOLDER_CHILD_EXPAND_WAVE},
                {"folder_child_expand_duration_ms", "i", 230},
                {"folder_child_expand_stagger_ms", "i", 22},
                {"folder_child_collapse_anim_type", "i", HyperOpenConfig.FOLDER_CHILD_COLLAPSE_REVERSE_WAVE},
                {"folder_child_collapse_duration_ms", "i", 170},
                {"folder_child_collapse_stagger_ms", "i", 6},
                {"folder_child_start_scale", "f", 0.25f},
                {"folder_child_overshoot", "f", 1.45f},
                {"max_scale", "f", 1.75f},
                {"influence_radius", "i", 95},
                {"icon_alpha", "f", 0.88f},
                {"fisheye_zoom_alpha", "f", 0.94f},
                {"fisheye_other_alpha", "f", 0.72f},
                {"icon_corner_radius", "i", 24},
                {"fullscreen_blur_mask_alpha", "f", 0.85f},
                {"fullscreen_dim_alpha", "f", 0.55f},
                {"header_dim_alpha", "f", 0.2f},
                {"region_dim_alpha", "f", 0.3f},
                {"bubble_dim_alpha", "f", 0.15f},
                {"show_delay_ms", "i", 350},
                {"disable_system_enter_anim", "b", true},
                {"face_unlock_quick_open", "b", false},
                {"ble_unlock_quick_open", "b", false},
                {"disable_ble_unlock_toast", "b", true},
                {"fingerprint_unlock_applock", "b", false},
                {"face_unlock_applock", "b", false},
                {"ble_unlock_applock", "b", false},
                {"haptic_enabled", "b", false},
                {"haptic_strength", "i", 190},
                {"haptic_duration_ms", "i", 30},
                {"haptic_mode", "i", HyperOpenConfig.HAPTIC_MODE_DOUBLE},
                {"haptic_stock_wave_expand", "i", HyperOpenConfig.HAPTIC_STOCK_WAVE_POP},
                {"haptic_brake_pulse", "b", true},
                {"haptic_double_gap_ms", "i", 40},
                {"haptic_slide_enabled", "b", false},
                {"haptic_slide_strength", "i", 115},
                {"haptic_slide_duration_ms", "i", 16},
                {"haptic_slide_mode", "i", HyperOpenConfig.HAPTIC_MODE_CUSTOM},
                {"haptic_stock_wave_slide", "i", HyperOpenConfig.HAPTIC_STOCK_WAVE_FLICK},
                {"haptic_slide_brake_pulse", "b", true},
                {"haptic_slide_double_gap_ms", "i", 36},
                {"region_blur_radius", "i", 32},
                {"icon_spacing_offset", "i", 9},
                {"show_bubble_bg", "b", true},
                {"bubble_padding_percent", "i", 18},
                {"bubble_blur_radius", "i", 28},
                {"app_icon_crop_mode", "i", HyperOpenConfig.CROP_BITMAP_CIRCLE},
                {"glyph_pad_enabled", "b", false},
                {"glyph_pad_color", "i", 0xFF445566},
                {"glyph_pad_mode", "i", HyperOpenConfig.GLYPH_PAD_MODE_SOLID},
                {"glass_preset", "i", 2},
                {"glass_refract_ior", "f", 1.25f},
                {"glass_thickness", "f", 2.1f},
                {"glass_specular", "f", 0.9f},
                {"glass_matte_alpha", "f", 0.22f},
                {"glass_border_light", "f", 0.52f},
                {"glass_background_saturation", "f", 1.3f},
                {"glass_background_brightness", "f", 0.1f},
                {"glass_background_burn", "f", 0.08f},
                {"glass_matte_white_mix", "f", 0.12f},
                {"glass_matte_color_mix", "f", 0.35f},
                {"glass_matte_color_power", "f", 1.8f},
                {"glass_edge_range", "f", 62f},
                {"glass_edge_power", "f", 3.5f},
                {"glass_reflect_offset", "f", 450f},
                {"global_blur_radius", "i", 34},
                {"global_dim_alpha", "f", 0.18f},
                {"bubble_material_follow_global", "b", false},
                {"region_material_follow_global", "b", false},
                {"header_material_follow_global", "b", false},
                {"bubble_glass_matte_alpha", "f", 0.24f},
                {"region_glass_matte_alpha", "f", 0.19f},
                {"header_glass_matte_alpha", "f", 0.27f},
                {"blur_baseline_healed", "b", true},
        };

        for (Object[] row : entries) {
            String key = (String) row[0];
            String type = (String) row[1];
            Object val = row[2];
            src.put(key, val);
            putBackup(backup, key, type, val instanceof Float ? ((Float) val).doubleValue() : val);
        }
        src.put("last_real_fod_x", 540.5f);
        src.put("last_real_fod_y", 2150.25f);

        HyperOpenConfig fromSrc = HyperOpenConfig.fromValueSource(src, true, true);
        HyperOpenConfig fromBackup = HyperOpenConfig.fromBackupValues(backup, true);

        assertTrue(fromSrc.panelParamsEquals(fromBackup));
        assertTrue(fromSrc.honeycombPanMode);
        assertFalse(fromSrc.selectedIconRingEnabled);
        assertTrue(fromSrc.disableBleUnlockToast);
        assertFalse(fromSrc.fingerprintUnlockAppLock);
        assertFalse(fromSrc.faceUnlockAppLock);
        assertFalse(fromSrc.bleUnlockAppLock);
        HyperOpenConfig defaults = new HyperOpenConfig();
        assertFalse(defaults.honeycombPanMode);
        assertTrue(defaults.selectedIconRingEnabled);
        assertTrue(defaults.fingerprintUnlockAppLock);
        assertTrue(defaults.faceUnlockAppLock);
        assertTrue(defaults.bleUnlockAppLock);
        assertEquals(540.5f, fromSrc.lastRealFodX, 1e-4f);
        assertEquals(2150.25f, fromSrc.lastRealFodY, 1e-4f);
        assertEquals(0f, fromBackup.lastRealFodX, 1e-4f);
        assertEquals(0f, fromBackup.lastRealFodY, 1e-4f);
    }

    @Test
    public void normalizePanelExpandAndFolderDirectionHandleLegacyValues() {
        assertEquals(
                HyperOpenConfig.PANEL_EXPAND_STOCK_LINE,
                HyperOpenConfig.normalizePanelExpandAnimType(0, HyperOpenConfig.LAYOUT_SYSTEM_STOCK, true)
        );
        assertEquals(
                HyperOpenConfig.PANEL_EXPAND_BLOOM,
                HyperOpenConfig.normalizePanelExpandAnimType(0, HyperOpenConfig.LAYOUT_HONEYCOMB, true)
        );
        assertEquals(
                HyperOpenConfig.PANEL_EXPAND_FADE_SCALE,
                HyperOpenConfig.normalizePanelExpandAnimType(HyperOpenConfig.PANEL_EXPAND_FADE_SCALE, HyperOpenConfig.LAYOUT_RING, false)
        );

        assertEquals(HyperOpenConfig.FOLDER_CHILD_DIRECTION_OUTWARD, HyperOpenConfig.normalizeFolderChildDirectionMode(0));
        assertEquals(HyperOpenConfig.FOLDER_CHILD_DIRECTION_CUSTOM, HyperOpenConfig.normalizeFolderChildDirectionMode(99));
        assertEquals(HyperOpenConfig.FOLDER_CHILD_DIRECTION_LEFT, HyperOpenConfig.normalizeFolderChildDirectionMode(HyperOpenConfig.FOLDER_CHILD_DIRECTION_LEFT));
    }

    @Test
    public void showBubbleBgDefaultsFromPaddingUnlessExplicit() {
        MapValueSource withPaddingOnly = new MapValueSource()
                .put("bubble_padding_percent", 12)
                .put("global_blur_radius", 25);
        HyperOpenConfig c1 = HyperOpenConfig.fromValueSource(withPaddingOnly, false, true);
        assertTrue(c1.showBubbleBg);

        MapValueSource zeroPaddingOnly = new MapValueSource()
                .put("bubble_padding_percent", 0)
                .put("global_blur_radius", 25);
        HyperOpenConfig c2 = HyperOpenConfig.fromValueSource(zeroPaddingOnly, false, true);
        assertFalse(c2.showBubbleBg);

        MapValueSource explicitFalseWithPadding = new MapValueSource()
                .put("bubble_padding_percent", 20)
                .put("show_bubble_bg", false)
                .put("global_blur_radius", 25);
        HyperOpenConfig c3 = HyperOpenConfig.fromValueSource(explicitFalseWithPadding, false, true);
        assertFalse(c3.showBubbleBg);
    }

    @Test
    public void legacySelectedIconScaleMergesIntoMaxScaleWithCap() {
        MapValueSource merged = new MapValueSource()
                .put("max_scale", 1.40f)
                .put("selected_icon_scale", 1.15f)
                .put("global_blur_radius", 25);
        HyperOpenConfig c1 = HyperOpenConfig.fromValueSource(merged, false, true);
        assertEquals(1.61f, c1.maxScale, 1e-3f);

        MapValueSource capped = new MapValueSource()
                .put("max_scale", 1.80f)
                .put("selected_icon_scale", 1.50f)
                .put("global_blur_radius", 25);
        HyperOpenConfig c2 = HyperOpenConfig.fromValueSource(capped, false, true);
        assertEquals(2.0f, c2.maxScale, 1e-4f);
    }

    @Test
    public void legacyMigrationAndOnceOnlyBlurBaselineHealingWorkCorrectly() {
        // 缺少 global_blur_radius 时触发 v0.50 迁移
        MapValueSource legacy = new MapValueSource()
                .put("bubble_blur_radius", 25)
                .put("region_blur_radius", 40)
                .put("header_blur_radius", 0)
                .put("bubble_dim_alpha", 0.25f);
        HyperOpenConfig migrated = HyperOpenConfig.fromValueSource(legacy, false, true);
        assertFalse(migrated.bubbleMaterialFollowGlobal);
        assertFalse(migrated.regionMaterialFollowGlobal);
        assertFalse(migrated.headerMaterialFollowGlobal);
        assertEquals(25, migrated.globalBlurRadius);
        assertEquals(0.25f, migrated.globalDimAlpha, 1e-4f);
        assertEquals(0.20f, migrated.bubbleGlassMatteAlpha, 1e-4f);
        assertEquals(0.32f, migrated.regionGlassMatteAlpha, 1e-4f);
        assertEquals(0.05f, migrated.headerGlassMatteAlpha, 1e-4f);
        assertTrue(migrated.blurBaselineHealed);

        // global_blur_radius=0、followGlobal=true 且未自愈时触发一次性基线修复
        MapValueSource trapped = new MapValueSource()
                .put("global_blur_radius", 0)
                .put("global_dim_alpha", 0f)
                .put("bubble_blur_radius", 30)
                .put("bubble_dim_alpha", 0.3f)
                .put("bubble_material_follow_global", true)
                .put("blur_baseline_healed", false);
        HyperOpenConfig healed = HyperOpenConfig.fromValueSource(trapped, false, true);
        assertEquals(30, healed.globalBlurRadius);
        assertEquals(0.3f, healed.globalDimAlpha, 1e-4f);
        assertTrue(healed.blurBaselineHealed);

        // 已完成基线修复时保留显式设置的 0
        trapped.put("blur_baseline_healed", true);
        HyperOpenConfig explicitZero = HyperOpenConfig.fromValueSource(trapped, false, true);
        assertEquals(0, explicitZero.globalBlurRadius);
        assertEquals(0f, explicitZero.globalDimAlpha, 1e-4f);
    }

    @Test
    public void adaptUnsupportedSoftGlassDowngradesWithMatteCompensation() {
        MapValueSource src = new MapValueSource()
                .put("material_style", HyperOpenConfig.MATERIAL_SOFT_GLASS)
                .put("glass_preset", HyperOpenConfig.GLASS_PRESET_CUSTOM)
                .put("global_blur_radius", 10)
                .put("glass_matte_alpha", 0.32f)
                .put("bubble_material_follow_global", false)
                .put("bubble_blur_radius", 8)
                .put("bubble_glass_matte_alpha", 0.40f)
                .put("blur_baseline_healed", true);

        HyperOpenConfig unsupported = HyperOpenConfig.fromValueSource(src, false, false);
        assertEquals(HyperOpenConfig.MATERIAL_GAUSSIAN_BLUR, unsupported.materialStyle);
        assertEquals(HyperOpenConfig.matteToBlurDp(0.32f), unsupported.globalBlurRadius);
        assertEquals(HyperOpenConfig.matteToBlurDp(0.40f), unsupported.bubbleBlurRadius);

        HyperOpenConfig supported = HyperOpenConfig.fromValueSource(src, false, true);
        assertEquals(HyperOpenConfig.MATERIAL_SOFT_GLASS, supported.materialStyle);
        assertEquals(10, supported.globalBlurRadius);
        assertEquals(8, supported.bubbleBlurRadius);
    }

    @Test
    public void parseAndSerializeShortcutsRoundTripAndFallback() {
        ShortcutItem item1 = new ShortcutItem(
                "s1", "终端命令", "Root脚本",
                ShortcutItem.ACTION_SHELL, "id",
                "", "Terminal",
                0xFFFFFFFF, true,
                true, 0xFF1E88E5, 0.70f,
                HyperOpenConfig.CROP_ADAPTIVE_EXPAND, 4f, -6f
        );
        item1.shellUseRoot = true;
        item1.userId = 999;

        ShortcutItem folder = new ShortcutItem(
                "f1", "工具箱", "文件夹",
                ShortcutItem.ACTION_FOLDER, "[{\"id\":\"c1\",\"title\":\"手电\",\"actionType\":\"FLASHLIGHT\",\"actionPayload\":\"\"}]",
                "", "Folder",
                0xFFFFFFFF, true
        );

        String json = HyperOpenConfig.serializeShortcutsJson(Arrays.asList(item1, folder));
        List<ShortcutItem> parsed = HyperOpenConfig.parseShortcutsJson(json);
        assertEquals(2, parsed.size());
        assertEquals("s1", parsed.get(0).id);
        assertEquals("终端命令", parsed.get(0).title);
        assertEquals(ShortcutItem.ACTION_SHELL, parsed.get(0).actionType);
        assertTrue(parsed.get(0).shellUseRoot);
        assertEquals(999, parsed.get(0).userId);
        assertEquals(4f, parsed.get(0).customOffsetX, 1e-4f);
        assertEquals(-6f, parsed.get(0).customOffsetY, 1e-4f);
        assertEquals(ShortcutItem.ACTION_FOLDER, parsed.get(1).actionType);

        // 空字符串或损坏 JSON 时回退默认快捷方式且不抛异常
        assertFalse(HyperOpenConfig.parseShortcutsJson("").isEmpty());
        assertFalse(HyperOpenConfig.parseShortcutsJson("{not-valid-json").isEmpty());
    }

    @Test
    public void fodIconFieldsRespectIncludeRuntimeFlagClampingAndBackupSkip() throws Exception {
        MapValueSource src = new MapValueSource()
                .put("fod_icon_aod_enabled", true)
                .put("fod_icon_aod_asset_id", "aod_123.gif")
                .put("fod_icon_aod_is_animated", true)
                .put("fod_icon_aod_scale", 9.0f)       // clamp -> 2.50f
                .put("fod_icon_aod_alpha", 0.01f)      // clamp -> 0.10f
                .put("fod_icon_aod_crop_shape", 9)     // clamp -> 1
                .put("fod_icon_aod_gif_play_mode", -2) // clamp -> 0
                .put("fod_icon_aod_gif_speed", 5.0f)   // clamp -> 2.00f
                .put("fod_icon_aod_gif_max_fps", 2)    // clamp -> 8
                .put("fod_icon_aod_offset_x", 2.5f)    // clamp -> 1.00f
                .put("fod_icon_aod_offset_y", -3.0f)   // clamp -> -1.00f
                .put("fod_icon_aod_crop_zoom", 9.0f)   // clamp -> 4.00f
                .put("fod_icon_lock_enabled", true)
                .put("fod_icon_lock_asset_id", "lock_456.png")
                .put("fod_icon_lock_is_animated", false)
                .put("fod_icon_lock_scale", 0.1f)      // clamp -> 0.50f
                .put("fod_icon_lock_alpha", 2.0f)      // clamp -> 1.00f
                .put("fod_icon_lock_crop_shape", 1)
                .put("fod_icon_lock_gif_play_mode", 1)
                .put("fod_icon_lock_gif_speed", 0.1f)  // clamp -> 0.50f
                .put("fod_icon_lock_gif_max_fps", 99)  // clamp -> 30
                .put("fod_icon_lock_offset_x", 0.35f)
                .put("fod_icon_lock_offset_y", -0.25f)
                .put("fod_icon_lock_crop_zoom", 0.1f); // clamp -> 0.50f

        HyperOpenConfig runtimeCfg = HyperOpenConfig.fromValueSource(src, true, true);
        assertTrue(runtimeCfg.fodIconAodEnabled);
        assertEquals("aod_123.gif", runtimeCfg.fodIconAodAssetId);
        assertTrue(runtimeCfg.fodIconAodIsAnimated);
        assertEquals(2.50f, runtimeCfg.fodIconAodScale, 1e-4f);
        assertEquals(0.10f, runtimeCfg.fodIconAodAlpha, 1e-4f);
        assertEquals(1, runtimeCfg.fodIconAodCropShape);
        assertEquals(0, runtimeCfg.fodIconAodGifPlayMode);
        assertEquals(2.00f, runtimeCfg.fodIconAodGifSpeed, 1e-4f);
        assertEquals(8, runtimeCfg.fodIconAodGifMaxFps);
        assertEquals(1.00f, runtimeCfg.fodIconAodOffsetX, 1e-4f);
        assertEquals(-1.00f, runtimeCfg.fodIconAodOffsetY, 1e-4f);
        assertEquals(4.00f, runtimeCfg.fodIconAodCropZoom, 1e-4f);

        assertTrue(runtimeCfg.fodIconLockEnabled);
        assertEquals("lock_456.png", runtimeCfg.fodIconLockAssetId);
        assertFalse(runtimeCfg.fodIconLockIsAnimated);
        assertEquals(0.50f, runtimeCfg.fodIconLockScale, 1e-4f);
        assertEquals(1.00f, runtimeCfg.fodIconLockAlpha, 1e-4f);
        assertEquals(1, runtimeCfg.fodIconLockCropShape);
        assertEquals(1, runtimeCfg.fodIconLockGifPlayMode);
        assertEquals(0.50f, runtimeCfg.fodIconLockGifSpeed, 1e-4f);
        assertEquals(30, runtimeCfg.fodIconLockGifMaxFps);
        assertEquals(0.35f, runtimeCfg.fodIconLockOffsetX, 1e-4f);
        assertEquals(-0.25f, runtimeCfg.fodIconLockOffsetY, 1e-4f);
        assertEquals(0.50f, runtimeCfg.fodIconLockCropZoom, 1e-4f);

        // 备份解析（includeRuntimeFod = false）必须保持默认，不污染配置差异对比
        JSONObject backup = new JSONObject();
        putBackup(backup, "global_blur_radius", "i", 25);
        putBackup(backup, "blur_baseline_healed", "b", true);
        putBackup(backup, "fod_icon_aod_enabled", "b", true);
        putBackup(backup, "fod_icon_aod_asset_id", "s", "aod_999.gif");
        putBackup(backup, "fod_icon_aod_offset_x", "f", 0.5f);
        putBackup(backup, "fod_icon_aod_crop_zoom", "f", 2.0f);
        putBackup(backup, "fod_icon_lock_enabled", "b", true);
        HyperOpenConfig backupCfg = HyperOpenConfig.fromBackupValues(backup, true);
        assertFalse(backupCfg.fodIconAodEnabled);
        assertEquals("", backupCfg.fodIconAodAssetId);
        assertEquals(0.0f, backupCfg.fodIconAodOffsetX, 1e-4f);
        assertEquals(1.0f, backupCfg.fodIconAodCropZoom, 1e-4f);
        assertFalse(backupCfg.fodIconLockEnabled);
        assertTrue(backupCfg.panelParamsEquals(new HyperOpenConfig()));

        // ConfigBackup 必须跳过所有 fod_icon_* 键
        assertTrue(ConfigBackup.isSkipped("fod_icon_aod_enabled"));
        assertTrue(ConfigBackup.isSkipped("fod_icon_aod_offset_x"));
        assertTrue(ConfigBackup.isSkipped("fod_icon_aod_crop_zoom"));
        assertTrue(ConfigBackup.isSkipped("fod_icon_lock_asset_id"));
        assertTrue(ConfigBackup.isSkipped("fod_icon_aod_gif_play_mode"));
    }
}
