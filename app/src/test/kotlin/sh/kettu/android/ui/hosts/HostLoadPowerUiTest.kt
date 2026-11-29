package sh.kettu.android.ui.hosts

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import sh.kettu.android.app.KettuStrings
import sh.kettu.kit.model.HostBatteryPowerState
import sh.kettu.kit.model.HostPowerLoad
import sh.kettu.kit.model.PrimaryPowerReading

/**
 * Unit tests for localized host power display specs (English and Simplified Chinese).
 */
class HostLoadPowerUiTest {

    @Test
    fun `omits power display completely when power is null or empty`() {
        assertNull(withLocale("en") { buildHostPowerDisplaySpec(null) })
        assertNull(withLocale("en") { buildHostPowerDisplaySpec(HostPowerLoad()) })
        assertNull(withLocale("zh-CN") { buildHostPowerDisplaySpec(null) })
    }

    @Test
    fun `prefers systemWatts labeled as System power in English and Chinese`() {
        val power = HostPowerLoad(
            systemWatts = 12.4,
            cpuWatts = 8.0,
            batteryWatts = 30.0,
            batteryState = HostBatteryPowerState.CHARGING,
        )

        val en = withLocale("en") { buildHostPowerDisplaySpec(power) }
        assertNotNull(en)
        assertEquals(PrimaryPowerReading.Kind.SYSTEM, en!!.primaryKind)
        assertEquals("System power", en.primaryTitle)
        assertEquals("12.4 W", en.primaryWattsText)
        assertEquals("System power 12.4 W", en.headerBadgeText)
        assertEquals("12.4 W", en.compactChipText)
        assertEquals("CPU power 8 W", en.secondaryDetail)
        assertEquals("Battery charging 30 W", en.batteryPowerDetail)
        assertEquals("30 W", en.batteryWattsCompact)

        val zh = withLocale("zh-CN") { buildHostPowerDisplaySpec(power) }
        assertNotNull(zh)
        assertEquals("整机功耗", zh!!.primaryTitle)
        assertEquals("整机功耗 12.4 W", zh.headerBadgeText)
        assertEquals("CPU 功耗 8 W", zh.secondaryDetail)
        assertEquals("电池充电 30 W", zh.batteryPowerDetail)
    }

    @Test
    fun `explicitly labels CPU-only readings as CPU power and never as System power`() {
        val cpuOnly = HostPowerLoad(
            systemWatts = null,
            cpuWatts = 16.2,
            batteryWatts = null,
        )

        val en = withLocale("en") { buildHostPowerDisplaySpec(cpuOnly) }
        assertNotNull(en)
        assertEquals(PrimaryPowerReading.Kind.CPU, en!!.primaryKind)
        assertEquals("CPU power", en.primaryTitle)
        assertEquals("16.2 W", en.primaryWattsText)
        assertEquals("CPU power 16.2 W", en.headerBadgeText)
        assertEquals("CPU 16.2 W", en.compactChipText)
        assertEquals("CPU package power only", en.secondaryDetail)
        assertNull(en.batteryPowerDetail)
        assertFalse(en.primaryTitle!!.contains("System", ignoreCase = true))

        val zh = withLocale("zh-CN") { buildHostPowerDisplaySpec(cpuOnly) }
        assertNotNull(zh)
        assertEquals("CPU 功耗", zh!!.primaryTitle)
        assertEquals("CPU 功耗 16.2 W", zh.headerBadgeText)
        assertEquals("仅 CPU 封装功耗", zh.secondaryDetail)
        assertFalse(zh.primaryTitle!!.contains("整机"))
    }

    @Test
    fun `formats battery-only readings without promoting them to primary system power`() {
        val discharging = HostPowerLoad(
            systemWatts = null,
            cpuWatts = null,
            batteryWatts = 14.5,
            batteryState = HostBatteryPowerState.DISCHARGING,
        )
        val idle = HostPowerLoad(
            batteryWatts = 0.0,
            batteryState = HostBatteryPowerState.IDLE,
        )
        val stateless = HostPowerLoad(
            batteryWatts = 9.0,
            batteryState = null,
        )

        withLocale("en") {
            val disSpec = buildHostPowerDisplaySpec(discharging)!!
            assertNull(disSpec.primaryKind)
            assertNull(disSpec.primaryTitle)
            assertNull(disSpec.headerBadgeText)
            assertNull(disSpec.compactChipText)
            assertEquals("Battery discharging 14.5 W", disSpec.batteryPowerDetail)
            assertEquals("14.5 W", disSpec.batteryWattsCompact)

            assertEquals("Battery idle 0 W", buildHostPowerDisplaySpec(idle)!!.batteryPowerDetail)
            assertEquals("Battery 9 W", buildHostPowerDisplaySpec(stateless)!!.batteryPowerDetail)
        }

        withLocale("zh-CN") {
            assertEquals("电池放电 14.5 W", buildHostPowerDisplaySpec(discharging)!!.batteryPowerDetail)
            assertEquals("电池空闲 0 W", buildHostPowerDisplaySpec(idle)!!.batteryPowerDetail)
            assertEquals("电池功率 9 W", buildHostPowerDisplaySpec(stateless)!!.batteryPowerDetail)
        }
    }

    private fun <T> withLocale(locale: String, block: () -> T): T {
        val previous = KettuStrings.currentLocale
        KettuStrings.currentLocale = locale
        return try {
            block()
        } finally {
            KettuStrings.currentLocale = previous
        }
    }
}
