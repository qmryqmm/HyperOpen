package io.github.qmryqmm.hyperopen.util;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 验证 SystemShortcutBridge.mergePinnedShortcuts 对缺失固定项的补充、重复项提升与非固定项过滤。 */
public class SystemShortcutBridgeTest {

    private static SystemShortcutBridge.ShortcutMeta meta(
            int userId,
            String pkg,
            String id,
            boolean pinned,
            boolean dynamic,
            String bitmapPath) {
        SystemShortcutBridge.ShortcutMeta m = new SystemShortcutBridge.ShortcutMeta();
        m.userId = userId;
        m.packageName = pkg;
        m.shortcutId = id;
        m.shortLabel = id;
        m.isPinned = pinned;
        m.isDynamic = dynamic;
        m.bitmapPath = bitmapPath != null ? bitmapPath : "";
        m.hasBitmapIcon = !m.bitmapPath.isEmpty();
        return m;
    }

    @Test
    public void mergePinnedShortcutsAppendsMissingPromotesExistingAndIgnoresNonPinned() {
        List<SystemShortcutBridge.ShortcutMeta> primary = new ArrayList<>();
        // SystemUI 返回了 com.sukisu.nova 的动态项，但尚未标记 isPinned
        primary.add(meta(0, "com.sukisu.nova", "module_action_zygisk_lsposed", false, true, ""));

        List<SystemShortcutBridge.ShortcutMeta> rootItems = new ArrayList<>();
        // 1) 同 ID 在 Root ABX 中同时是 Pinned
        rootItems.add(meta(
                0,
                "com.sukisu.nova",
                "module_action_zygisk_lsposed",
                true,
                true,
                "/data/system_ce/0/shortcut_service/bitmaps/com.sukisu.nova/1.png"));
        // 2) SystemUI 漏掉的纯 Pinned 快捷方式（如 com.unionpay scan001）
        rootItems.add(meta(
                0,
                "com.unionpay",
                "scan001",
                true,
                false,
                "/data/system_ce/0/shortcut_service/bitmaps/com.unionpay/scan001.png"));
        // 3) 非 Pinned 项（不应重复追加）
        rootItems.add(meta(0, "com.unionpay", "id0", false, true, ""));

        boolean changed = SystemShortcutBridge.mergePinnedShortcuts(primary, rootItems);
        assertTrue(changed);
        assertEquals(2, primary.size());

        SystemShortcutBridge.ShortcutMeta promoted = primary.get(0);
        assertTrue(promoted.isPinned);
        assertTrue(promoted.isDynamic);
        assertTrue(promoted.hasBitmapIcon);
        assertEquals(
                "/data/system_ce/0/shortcut_service/bitmaps/com.sukisu.nova/1.png",
                promoted.bitmapPath);

        SystemShortcutBridge.ShortcutMeta appended = primary.get(1);
        assertEquals("com.unionpay", appended.packageName);
        assertEquals("scan001", appended.shortcutId);
        assertTrue(appended.isPinned);
        assertTrue(appended.hasBitmapIcon);

        // 再次合并幂等
        assertFalse(SystemShortcutBridge.mergePinnedShortcuts(primary, rootItems));
        assertEquals(2, primary.size());
    }
}
