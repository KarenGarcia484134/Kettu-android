package sh.kettu.android.app

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * 校验 Android 客户端向账号服务上报的设备名称与元数据构造规则：
 * - 优先使用用户自定义的 `chosenDeviceName`，并去除首尾空白；
 * - 未自定义或全空白时依次回退至设备型号和 `"Android"`；
 * - 正确组装 `os` / `arch` / `version`。
 */
class AppAccountClientInfoTest {

    @Test
    fun `effectiveDeviceName 优先采用自定义设备名，否则回退型号或 Android`() {
        assertEquals("我的主力机", effectiveDeviceName("  我的主力机  ", deviceModel = "PJZ110"))
        assertEquals("PJZ110", effectiveDeviceName(null, deviceModel = "PJZ110"))
        assertEquals("PJZ110", effectiveDeviceName("   ", deviceModel = " PJZ110 "))
        assertEquals("Android", effectiveDeviceName(null, deviceModel = null))
        assertEquals("Android", effectiveDeviceName("", deviceModel = "  "))
    }

    @Test
    fun `buildAccountClientInfo 使用有效设备名并组装完整客户端元数据`() {
        val custom = buildAccountClientInfo(
            chosenDeviceName = " 一加 13 ",
            deviceModel = "PJZ110",
            androidRelease = "17",
            supportedAbis = arrayOf("arm64-v8a", "armeabi-v7a"),
            versionName = "0.0.22",
        )
        assertEquals("一加 13", custom.name)
        assertEquals("Android 17", custom.os)
        assertEquals("arm64-v8a", custom.arch)
        assertEquals("0.0.22", custom.version)
        assertEquals("android", custom.kind)

        val fallback = buildAccountClientInfo(
            chosenDeviceName = null,
            deviceModel = "Pixel 9",
            androidRelease = "  ",
            supportedAbis = emptyArray(),
            versionName = " ",
        )
        assertEquals("Pixel 9", fallback.name)
        assertEquals("Android", fallback.os)
        assertEquals("arm64-v8a", fallback.arch)
        assertNull(fallback.version)
    }
}
