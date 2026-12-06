package io.github.qmryqmm.hyperopen.hook;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;

import io.github.qmryqmm.hyperopen.util.AppLockLinkageHelper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * 覆盖三版本 SystemUI (20240808.0 / 20250121.0 / 17.03.260226.r) 关键跨版本兼容反射解析逻辑。
 */
public class SystemUiCompatTest {

    public static class BlurUtilsNew {
        Object lastVri;
        int lastRadius = -1;

        public void applyBlur(Object vri, int radius) {
            lastVri = vri;
            lastRadius = radius;
        }
    }

    public static class BlurUtilsLegacy {
        Object lastVri;
        int lastRadius = -1;
        Boolean lastOpaque;

        public void applyBlur(Object vri, int radius, boolean opaque) {
            lastVri = vri;
            lastRadius = radius;
            lastOpaque = opaque;
        }
    }

    public static class BlurUtilsDual {
        int calledParamCount = 0;

        public void applyBlur(Object vri, int radius) {
            calledParamCount = 2;
        }

        public void applyBlur(Object vri, int radius, boolean opaque) {
            calledParamCount = 3;
        }
    }

    public static class QuickOpenViewNew {
        int dismissedReason = -1;

        public void dismiss(int reason) {
            dismissedReason = reason;
        }
    }

    public static class QuickOpenViewLegacy {
        boolean dismissed = false;

        public void dismiss() {
            dismissed = true;
        }
    }

    public static class QuickOpenViewDual {
        boolean calledIntVariant = false;

        public void dismiss(int reason) {
            calledIntVariant = true;
        }

        public void dismiss() {
            calledIntVariant = false;
        }
    }

    public static class QuickOpenViewWithFingerId {
        private int mFingerID = 0;

        QuickOpenViewWithFingerId(int fingerId) {
            this.mFingerID = fingerId;
        }
    }

    public static class QuickOpenViewSubWithFingerId extends QuickOpenViewWithFingerId {
        QuickOpenViewSubWithFingerId(int fingerId) {
            super(fingerId);
        }
    }

    @Before
    public void setUp() {
        SystemUiCompat.resetMethodCachesForTest();
        SystemUiCompat.resetTransientState();
    }

    @After
    public void tearDown() {
        SystemUiCompat.resetMethodCachesForTest();
        SystemUiCompat.resetTransientState();
    }

    @Test
    public void resolveApplyBlurSupportsNewAndLegacySignatures() throws Throwable {
        Method twoArg = SystemUiCompat.resolveApplyBlur(BlurUtilsNew.class);
        assertEquals(2, twoArg.getParameterTypes().length);

        BlurUtilsNew newTarget = new BlurUtilsNew();
        Object token = new Object();
        SystemUiCompat.applyBlurCompat(newTarget, token, 42);
        assertSame(token, newTarget.lastVri);
        assertEquals(42, newTarget.lastRadius);

        SystemUiCompat.resetMethodCachesForTest();
        Method threeArg = SystemUiCompat.resolveApplyBlur(BlurUtilsLegacy.class);
        assertEquals(3, threeArg.getParameterTypes().length);

        BlurUtilsLegacy legacyTarget = new BlurUtilsLegacy();
        SystemUiCompat.applyBlurCompat(legacyTarget, token, 64);
        assertSame(token, legacyTarget.lastVri);
        assertEquals(64, legacyTarget.lastRadius);
        assertEquals(Boolean.FALSE, legacyTarget.lastOpaque);

        SystemUiCompat.resetMethodCachesForTest();
        BlurUtilsDual dual = new BlurUtilsDual();
        SystemUiCompat.applyBlurCompat(dual, token, 10);
        assertEquals(2, dual.calledParamCount);
    }

    @Test(expected = NoSuchMethodException.class)
    public void resolveApplyBlurThrowsWhenMissing() throws NoSuchMethodException {
        SystemUiCompat.resolveApplyBlur(Object.class);
    }

    @Test
    public void resolveDismissSupportsIntAndNoArgSignatures() throws Throwable {
        Method intDismiss = SystemUiCompat.resolveDismiss(QuickOpenViewNew.class);
        assertEquals(1, intDismiss.getParameterTypes().length);

        QuickOpenViewNew newView = new QuickOpenViewNew();
        SystemUiCompat.dismissCompat(newView);
        assertEquals(1, newView.dismissedReason);

        SystemUiCompat.resetMethodCachesForTest();
        Method noArgDismiss = SystemUiCompat.resolveDismiss(QuickOpenViewLegacy.class);
        assertEquals(0, noArgDismiss.getParameterTypes().length);

        QuickOpenViewLegacy legacyView = new QuickOpenViewLegacy();
        SystemUiCompat.dismissCompat(legacyView);
        assertTrue(legacyView.dismissed);

        SystemUiCompat.resetMethodCachesForTest();
        QuickOpenViewDual dual = new QuickOpenViewDual();
        SystemUiCompat.dismissCompat(dual);
        assertTrue(dual.calledIntVariant);
    }

    @Test(expected = NoSuchMethodException.class)
    public void resolveDismissThrowsWhenMissing() throws NoSuchMethodException {
        SystemUiCompat.resolveDismiss(Object.class);
    }

    @Test
    public void bleOrTrustDoneSnapshotRestoresNestedAndEmptyStates() {
        assertNull(SystemUiCompat.getBleOrTrustUnlockingInDone());

        Object outerPrev = SystemUiCompat.getBleOrTrustUnlockingInDone();
        SystemUiCompat.setBleOrTrustUnlockingInDone(Boolean.TRUE);
        assertEquals(Boolean.TRUE, SystemUiCompat.getBleOrTrustUnlockingInDone());

        Object innerPrev = SystemUiCompat.getBleOrTrustUnlockingInDone();
        SystemUiCompat.setBleOrTrustUnlockingInDone(Boolean.FALSE);
        assertEquals(Boolean.FALSE, SystemUiCompat.getBleOrTrustUnlockingInDone());

        SystemUiCompat.restoreBleOrTrustUnlockingInDone(innerPrev);
        assertEquals(Boolean.TRUE, SystemUiCompat.getBleOrTrustUnlockingInDone());

        SystemUiCompat.restoreBleOrTrustUnlockingInDone(outerPrev);
        assertNull(SystemUiCompat.getBleOrTrustUnlockingInDone());
    }

    @Test
    public void readAuthFingerIdSnapshotsDirectInheritedMissingAndNullSafely() {
        assertEquals(0, SystemUiCompat.readAuthFingerId(null));
        assertEquals(0, SystemUiCompat.readAuthFingerId(new Object()));
        assertEquals(0, SystemUiCompat.readAuthFingerId(new QuickOpenViewWithFingerId(0)));
        assertEquals(1234567, SystemUiCompat.readAuthFingerId(new QuickOpenViewWithFingerId(1234567)));
        assertEquals(7654321, SystemUiCompat.readAuthFingerId(new QuickOpenViewSubWithFingerId(7654321)));
    }

    @Test
    public void stayScreenUnlockSourceIsOneShotAndClearedOnReset() {
        Object qov = new Object();
        assertEquals(AppLockLinkageHelper.AUTH_SOURCE_NONE, SystemUiCompat.consumeStayScreenUnlockSource(null));
        assertEquals(AppLockLinkageHelper.AUTH_SOURCE_NONE, SystemUiCompat.consumeStayScreenUnlockSource(qov));

        int combined = AppLockLinkageHelper.AUTH_SOURCE_FACE | AppLockLinkageHelper.AUTH_SOURCE_BLE;
        SystemUiCompat.setStayScreenUnlockSource(qov, combined);
        assertEquals(combined, SystemUiCompat.consumeStayScreenUnlockSource(qov));
        assertEquals(AppLockLinkageHelper.AUTH_SOURCE_NONE, SystemUiCompat.consumeStayScreenUnlockSource(qov));

        SystemUiCompat.setStayScreenUnlockSource(qov, AppLockLinkageHelper.AUTH_SOURCE_FACE);
        SystemUiCompat.clearStayScreenUnlockSource(qov);
        assertEquals(AppLockLinkageHelper.AUTH_SOURCE_NONE, SystemUiCompat.consumeStayScreenUnlockSource(qov));

        SystemUiCompat.setStayScreenUnlockSource(qov, AppLockLinkageHelper.AUTH_SOURCE_BLE);
        SystemUiCompat.resetTransientState();
        assertEquals(AppLockLinkageHelper.AUTH_SOURCE_NONE, SystemUiCompat.consumeStayScreenUnlockSource(qov));
    }
}
