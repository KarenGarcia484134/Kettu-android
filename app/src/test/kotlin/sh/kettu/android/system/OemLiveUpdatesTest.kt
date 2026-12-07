package sh.kettu.android.system

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.android.ui.settings.FluidCloudPreviewTab
import sh.kettu.android.ui.settings.resolveFluidCloudPreviewSpec

class OemLiveUpdatesTest {

    @Test
    fun detectsOppoColorOs16AsNativeFluidCloud() {
        val env = OemLiveUpdates.detectEnvironment(
            manufacturer = "OPPO",
            brand = "OPPO",
            oplusRomProp = "V16.0.0",
            sdkInt = 36,
        )
        assertEquals(OemLiveBrand.COLOR_OS, env.brand)
        assertEquals(16, env.majorVersion)
        assertTrue(env.isOplusFamily)
        assertTrue(env.supportsPromotedLiveUpdates)
        assertTrue(env.supportsNativeFluidCloud)
        assertFalse(env.isLegacyOplus)
        assertEquals("ColorOS 16", env.romBadgeLabel())
        assertEquals("流体云实时状态", env.featureTitle(isChinese = true))
        assertEquals("Fluid Cloud live updates", env.featureTitle(isChinese = false))
        assertEquals("系统流体云权限", env.permissionRowTitle(isChinese = true))
    }

    @Test
    fun detectsOppoColorOs15AsLegacyOplusFallback() {
        val env = OemLiveUpdates.detectEnvironment(
            manufacturer = "OPPO",
            brand = "OPPO",
            oplusRomProp = "V15.0.1",
            sdkInt = 35,
        )
        assertEquals(OemLiveBrand.COLOR_OS, env.brand)
        assertEquals(15, env.majorVersion)
        assertTrue(env.isOplusFamily)
        assertFalse(env.supportsPromotedLiveUpdates)
        assertFalse(env.supportsNativeFluidCloud)
        assertTrue(env.isLegacyOplus)
        assertEquals("ColorOS 15 · Android 15", env.romBadgeLabel())
    }

    @Test
    fun differentiatesOnePlusChinaColorOsAndGlobalOxygenOs() {
        val chinaOnePlus = OemLiveUpdates.detectEnvironment(
            manufacturer = "OnePlus",
            brand = "OnePlus",
            oplusRomProp = "V16.0",
            oxygenProp = null,
            sdkInt = 36,
        )
        assertEquals(OemLiveBrand.COLOR_OS, chinaOnePlus.brand)
        assertTrue(chinaOnePlus.supportsNativeFluidCloud)
        assertEquals("ColorOS 16", chinaOnePlus.romBadgeLabel())

        val globalOnePlus = OemLiveUpdates.detectEnvironment(
            manufacturer = "OnePlus",
            brand = "OnePlus",
            oplusRomProp = "V16.0",
            oxygenProp = "OxygenOS 16.0.0",
            sdkInt = 36,
        )
        assertEquals(OemLiveBrand.OXYGEN_OS, globalOnePlus.brand)
        assertEquals(16, globalOnePlus.majorVersion)
        assertTrue(globalOnePlus.supportsNativeFluidCloud)
        assertEquals("OxygenOS 16", globalOnePlus.romBadgeLabel())
        assertEquals("Live Alerts", globalOnePlus.featureTitle(isChinese = false))
        assertEquals("Live Alerts permission", globalOnePlus.permissionRowTitle(isChinese = false))
    }

    @Test
    fun detectsRealmeUiAndInfersMajorVersionWhenPropRestricted() {
        val realme7 = OemLiveUpdates.detectEnvironment(
            manufacturer = "realme",
            brand = "realme",
            realmeProp = "V7.0",
            sdkInt = 36,
        )
        assertEquals(OemLiveBrand.REALME_UI, realme7.brand)
        assertEquals(7, realme7.majorVersion)
        assertTrue(realme7.supportsNativeFluidCloud)
        assertEquals("realme UI 7", realme7.romBadgeLabel())

        // 当系统隐藏属性读取被限制时，依据品牌和 Android SDK 保守推断主版本号
        val restrictedOppo16 = OemLiveUpdates.detectEnvironment(
            manufacturer = "OPPO",
            brand = "OPPO",
            oplusRomProp = null,
            sdkInt = 36,
        )
        assertEquals(16, restrictedOppo16.majorVersion)
        assertTrue(restrictedOppo16.supportsNativeFluidCloud)

        val restrictedOppo15 = OemLiveUpdates.detectEnvironment(
            manufacturer = "OPPO",
            brand = "OPPO",
            oplusRomProp = null,
            sdkInt = 35,
        )
        assertEquals(15, restrictedOppo15.majorVersion)
        assertTrue(restrictedOppo15.isLegacyOplus)
    }

    @Test
    fun nonOplusDeviceFallsBackToStandardAndroidLiveUpdates() {
        val pixel = OemLiveUpdates.detectEnvironment(
            manufacturer = "Google",
            brand = "google",
            sdkInt = 36,
        )
        assertEquals(OemLiveBrand.STANDARD, pixel.brand)
        assertFalse(pixel.isOplusFamily)
        assertTrue(pixel.supportsPromotedLiveUpdates)
        assertFalse(pixel.supportsNativeFluidCloud)
        assertFalse(pixel.isLegacyOplus)
        assertNull(pixel.romBadgeLabel())
        assertEquals("实时更新", pixel.featureTitle(isChinese = true))
        assertEquals("Live updates", pixel.featureTitle(isChinese = false))
    }

    @Test
    fun parsesRomMajorVersionFormatsSafely() {
        assertEquals(16, OemLiveUpdates.parseMajorVersion("V16.0.0"))
        assertEquals(15, OemLiveUpdates.parseMajorVersion("V15.0"))
        assertEquals(16, OemLiveUpdates.parseMajorVersion("OxygenOS 16.1.2"))
        assertNull(OemLiveUpdates.parseMajorVersion(""))
        assertNull(OemLiveUpdates.parseMajorVersion("unknown"))
        assertNull(OemLiveUpdates.parseMajorVersion("V202601"))
    }

    @Test
    fun previewSpecMirrorsPrivacyRedactionAndBiometricSafetyRules() {
        // 正常待审批：展示 Agent 图标、分段条、「拒绝 + 允许一次」双钮
        val waitingPublic = resolveFluidCloudPreviewSpec(
            tab = FluidCloudPreviewTab.WAITING,
            redacted = false,
            requireBiometricForAllow = false,
            isChinese = true,
        )
        assertEquals("待审批", waitingPublic.capsuleText)
        assertTrue(waitingPublic.showAgentIcon)
        assertTrue(waitingPublic.showSegmentedBar)
        assertTrue(waitingPublic.showApprovalActions)
        assertTrue(waitingPublic.showAllowOnceAction)

        // 开启生物识别确认：保留拒绝，隐藏「允许一次」
        val waitingBiometric = resolveFluidCloudPreviewSpec(
            tab = FluidCloudPreviewTab.WAITING,
            redacted = false,
            requireBiometricForAllow = true,
            isChinese = true,
        )
        assertTrue(waitingBiometric.showApprovalActions)
        assertFalse(waitingBiometric.showAllowOnceAction)

        // 开启锁屏隐藏敏感内容：回退 Kettu 图标、不确定进度条、彻底隐藏审批按钮
        val waitingRedacted = resolveFluidCloudPreviewSpec(
            tab = FluidCloudPreviewTab.WAITING,
            redacted = true,
            requireBiometricForAllow = false,
            isChinese = true,
        )
        assertEquals("1待批", waitingRedacted.capsuleText)
        assertFalse(waitingRedacted.showAgentIcon)
        assertTrue(waitingRedacted.showIndeterminateBar)
        assertFalse(waitingRedacted.showApprovalActions)

        // 运行态与瞬态完成/限额校验
        val running = resolveFluidCloudPreviewSpec(
            tab = FluidCloudPreviewTab.RUNNING,
            redacted = false,
            requireBiometricForAllow = false,
            isChinese = true,
        )
        assertEquals("2/5", running.capsuleText)
        assertTrue(running.showSegmentedBar)

        val done = resolveFluidCloudPreviewSpec(
            tab = FluidCloudPreviewTab.DONE,
            redacted = false,
            requireBiometricForAllow = false,
            isChinese = false,
        )
        assertEquals("Done", done.capsuleText)
        assertTrue(done.showFullSuccessBar)
        assertTrue(done.showDismissAction)

        val limit = resolveFluidCloudPreviewSpec(
            tab = FluidCloudPreviewTab.LIMIT,
            redacted = false,
            requireBiometricForAllow = false,
            isChinese = true,
        )
        assertEquals("2时15分", limit.capsuleText)
        assertTrue(limit.showFullLimitBar)
        assertTrue(limit.showDismissAction)
    }
}
