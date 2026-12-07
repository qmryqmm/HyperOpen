package io.github.qmryqmm.hyperopen.model;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 验证 SystemShortcutSpec 序列化/反序列化、合法性检查与展示文本拼接。 */
public class SystemShortcutSpecTest {

    @Test
    public void roundTripPreservesFields() {
        SystemShortcutSpec spec = new SystemShortcutSpec(
                " com.unionpay ",
                " scan001 ",
                " 扫一扫 ",
                "PINNED");
        String json = spec.toJson();
        SystemShortcutSpec restored = SystemShortcutSpec.fromJson(json);

        assertEquals("com.unionpay", restored.packageName);
        assertEquals("scan001", restored.shortcutId);
        assertEquals("扫一扫", restored.label);
        assertEquals(SystemShortcutSpec.KIND_PINNED, restored.kind);
        assertTrue(restored.isValid());
        assertTrue(restored.isPinned());
        assertEquals("com.unionpay", restored.resolvePackage());
        assertEquals("桌面固定", restored.kindDisplayLabel());
        assertEquals("com.unionpay / scan001 (扫一扫)", restored.describe());
    }

    @Test
    public void handlesBlankAndInvalidPayloadsSafely() {
        SystemShortcutSpec empty = SystemShortcutSpec.fromJson(null);
        assertFalse(empty.isValid());
        assertFalse(empty.isPinned());
        assertNull(empty.resolvePackage());
        assertEquals("", empty.describe());

        SystemShortcutSpec broken = SystemShortcutSpec.fromJson("{not-json");
        assertFalse(broken.isValid());
        assertEquals(SystemShortcutSpec.KIND_UNKNOWN, broken.kind);

        SystemShortcutSpec missingId = new SystemShortcutSpec("com.unionpay", "", "扫一扫", "dynamic");
        assertFalse(missingId.isValid());
        assertFalse(missingId.isPinned());
        assertEquals("com.unionpay", missingId.resolvePackage());
        assertEquals("动态快捷方式", missingId.kindDisplayLabel());
    }
}
