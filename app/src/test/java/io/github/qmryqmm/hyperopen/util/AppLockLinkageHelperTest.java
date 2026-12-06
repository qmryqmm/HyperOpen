package io.github.qmryqmm.hyperopen.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 验证 AppLockLinkageHelper 的用户映射、锁定期判定与 Shell `am start` 解析逻辑。 */
public class AppLockLinkageHelperTest {

    @Test
    public void normalizeSettingsUserIdMapsXspaceAndNegativeToOwner() {
        assertEquals(0, AppLockLinkageHelper.normalizeSettingsUserId(0));
        assertEquals(10, AppLockLinkageHelper.normalizeSettingsUserId(10));
        assertEquals(0, AppLockLinkageHelper.normalizeSettingsUserId(999));
        assertEquals(0, AppLockLinkageHelper.normalizeSettingsUserId(-1));
    }

    @Test
    public void isLockoutActiveRespectsAttemptLimitAndCountdownWindow() {
        long now = 100_000L;
        assertFalse(AppLockLinkageHelper.isLockoutActive(4, 0L, now));
        assertTrue(AppLockLinkageHelper.isLockoutActive(5, 0L, now));
        assertFalse(AppLockLinkageHelper.isLockoutActive(0, now - 1L, now));
        assertTrue(AppLockLinkageHelper.isLockoutActive(0, now + 15_000L, now));
        assertTrue(AppLockLinkageHelper.isLockoutActive(0, now + 30_000L, now));
        assertFalse(AppLockLinkageHelper.isLockoutActive(0, now + 60_000L, now));
    }

    @Test
    public void parseAmStartCommandExtractsPackageUserAndUris() {
        AppLockLinkageHelper.AmStartTarget compTarget = AppLockLinkageHelper.parseAmStartCommand(
                "am start -n com.tencent.mm/.plugin.scanner.ui.BaseScanUI", 0);
        assertNotNull(compTarget);
        assertEquals("com.tencent.mm", compTarget.packageName);
        assertEquals(0, compTarget.userId);

        AppLockLinkageHelper.AmStartTarget quotedDualTarget = AppLockLinkageHelper.parseAmStartCommand(
                "am start --user 999 -n 'com.tencent.mm/com.tencent.mm.ui.LauncherUI'", 0);
        assertNotNull(quotedDualTarget);
        assertEquals("com.tencent.mm", quotedDualTarget.packageName);
        assertEquals(999, quotedDualTarget.userId);

        AppLockLinkageHelper.AmStartTarget pkgTarget = AppLockLinkageHelper.parseAmStartCommand(
                "am start --user=999 -p com.eg.android.AlipayGphone", 0);
        assertNotNull(pkgTarget);
        assertEquals("com.eg.android.AlipayGphone", pkgTarget.packageName);
        assertEquals(999, pkgTarget.userId);

        AppLockLinkageHelper.AmStartTarget dataTarget = AppLockLinkageHelper.parseAmStartCommand(
                "am start --es foo bar -a android.intent.action.VIEW -d 'alipays://platformapi/startapp?appId=20000056'", 0);
        assertNotNull(dataTarget);
        assertEquals("", dataTarget.packageName);
        assertEquals("alipays://platformapi/startapp?appId=20000056", dataTarget.dataUri);

        AppLockLinkageHelper.AmStartTarget intentUriTarget = AppLockLinkageHelper.parseAmStartCommand(
                "am start 'intent:#Intent;package=com.tencent.mm;component=com.tencent.mm/.ui.LauncherUI;end'", 0);
        assertNotNull(intentUriTarget);
        assertEquals("intent:#Intent;package=com.tencent.mm;component=com.tencent.mm/.ui.LauncherUI;end",
                intentUriTarget.intentUri);

        AppLockLinkageHelper.AmStartTarget chainedTarget = AppLockLinkageHelper.parseAmStartCommand(
                "sleep 0.1 && am start --component com.example.app/.MainActivity", 0);
        assertNotNull(chainedTarget);
        assertEquals("com.example.app", chainedTarget.packageName);

        AppLockLinkageHelper.AmStartTarget cmdActivityTarget = AppLockLinkageHelper.parseAmStartCommand(
                "cmd activity start-activity --user 999 -n com.example.app/.Main", 0);
        assertNotNull(cmdActivityTarget);
        assertEquals("com.example.app", cmdActivityTarget.packageName);
        assertEquals(999, cmdActivityTarget.userId);
    }

    @Test
    public void parseAmStartCommandIgnoresNonStartCommands() {
        assertNull(AppLockLinkageHelper.parseAmStartCommand(null, 0));
        assertNull(AppLockLinkageHelper.parseAmStartCommand("", 0));
        assertNull(AppLockLinkageHelper.parseAmStartCommand("am broadcast -a com.test.ACTION", 0));
        assertNull(AppLockLinkageHelper.parseAmStartCommand("input keyevent 26", 0));
        assertNull(AppLockLinkageHelper.parseAmStartCommand("svc wifi disable", 0));
    }

    @Test
    public void authSourceResolutionHonorsMasterSubSwitchesAndFingerIds() {
        // 主开关关闭时：指纹、人脸、蓝牙全部关闭
        assertEquals(
                AppLockLinkageHelper.AUTH_SOURCE_NONE,
                AppLockLinkageHelper.resolveEffectiveAuthSource(
                        99, AppLockLinkageHelper.AUTH_SOURCE_FACE, false, true, true));
        assertEquals(0, AppLockLinkageHelper.resolveEffectiveFingerId(99, AppLockLinkageHelper.AUTH_SOURCE_NONE));

        // 真实指纹解锁：不受人脸/蓝牙子开关影响，保留真实 fingerId，且要求校验系统指纹开关
        int fpSource = AppLockLinkageHelper.resolveEffectiveAuthSource(
                987654, AppLockLinkageHelper.AUTH_SOURCE_FACE, true, false, false);
        assertEquals(AppLockLinkageHelper.AUTH_SOURCE_FINGERPRINT, fpSource);
        assertEquals(987654, AppLockLinkageHelper.resolveEffectiveFingerId(987654, fpSource));
        assertTrue(AppLockLinkageHelper.requiresSystemFingerprintAppLockSetting(fpSource));

        // 仅人脸停留解锁：尊重 faceEnabled，忽略 bleEnabled，策略 2 合成 fingerId=1，不要求系统指纹开关
        int faceOnly = AppLockLinkageHelper.resolveEffectiveAuthSource(
                0, AppLockLinkageHelper.AUTH_SOURCE_FACE, true, true, false);
        assertEquals(AppLockLinkageHelper.AUTH_SOURCE_FACE, faceOnly);
        assertEquals(AppLockLinkageHelper.SYNTHETIC_STAY_SCREEN_FINGER_ID,
                AppLockLinkageHelper.resolveEffectiveFingerId(0, faceOnly));
        assertFalse(AppLockLinkageHelper.requiresSystemFingerprintAppLockSetting(faceOnly));

        assertEquals(AppLockLinkageHelper.AUTH_SOURCE_NONE,
                AppLockLinkageHelper.resolveEffectiveAuthSource(
                        0, AppLockLinkageHelper.AUTH_SOURCE_FACE, true, false, true));

        // 仅蓝牙停留解锁：尊重 bleEnabled
        int bleOnly = AppLockLinkageHelper.resolveEffectiveAuthSource(
                0, AppLockLinkageHelper.AUTH_SOURCE_BLE, true, false, true);
        assertEquals(AppLockLinkageHelper.AUTH_SOURCE_BLE, bleOnly);
        assertEquals(AppLockLinkageHelper.SYNTHETIC_STAY_SCREEN_FINGER_ID,
                AppLockLinkageHelper.resolveEffectiveFingerId(0, bleOnly));
        assertFalse(AppLockLinkageHelper.requiresSystemFingerprintAppLockSetting(bleOnly));

        // 人脸 + 蓝牙同时停留解锁：独立过滤子开关
        int both = AppLockLinkageHelper.AUTH_SOURCE_FACE | AppLockLinkageHelper.AUTH_SOURCE_BLE;
        assertEquals(AppLockLinkageHelper.AUTH_SOURCE_FACE,
                AppLockLinkageHelper.resolveEffectiveAuthSource(0, both, true, true, false));
        assertEquals(both,
                AppLockLinkageHelper.resolveEffectiveAuthSource(0, both, true, true, true));
    }
}
