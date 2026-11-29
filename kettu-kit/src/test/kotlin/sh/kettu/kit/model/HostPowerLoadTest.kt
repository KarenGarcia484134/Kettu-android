package sh.kettu.kit.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.KettuJson

/**
 * Unit tests for [HostPowerLoad] decoding, strict validation, primary reading precedence,
 * watt formatting, and [HostLoad] backward compatibility.
 */
class HostPowerLoadTest {

    @Test
    fun `parses valid system, CPU, and battery power payloads`() {
        val raw = KettuJson.parseToJsonElement(
            """
            {
              "systemWatts": 12.4,
              "cpuWatts": 7.8,
              "batteryWatts": 30,
              "batteryState": "charging"
            }
            """.trimIndent(),
        )
        val parsed = HostPowerLoad.parse(raw)
        assertEquals(
            HostPowerLoad(
                systemWatts = 12.4,
                cpuWatts = 7.8,
                batteryWatts = 30.0,
                batteryState = HostBatteryPowerState.CHARGING,
            ),
            parsed,
        )
    }

    @Test
    fun `normalizes omitted numeric fields to null and strips batteryState when batteryWatts is absent`() {
        val raw = KettuJson.parseToJsonElement(
            """
            {
              "cpuWatts": 18.5,
              "batteryState": "idle"
            }
            """.trimIndent(),
        )
        val parsed = HostPowerLoad.parse(raw)
        assertEquals(
            HostPowerLoad(
                systemWatts = null,
                cpuWatts = 18.5,
                batteryWatts = null,
                batteryState = null,
            ),
            parsed,
        )
    }

    @Test
    fun `preserves zero-watt idle battery reading and normalizes negative zero`() {
        val obj = buildJsonObject {
            put("systemWatts", 6.9)
            put("cpuWatts", JsonNull)
            put("batteryWatts", -0.0)
            put("batteryState", "idle")
        }
        val parsed = HostPowerLoad.parse(obj)
        assertNotNull(parsed)
        assertEquals(6.9, parsed!!.systemWatts)
        assertNull(parsed.cpuWatts)
        assertEquals(0.0, parsed.batteryWatts)
        assertEquals(0L, parsed.batteryWatts!!.toRawBits())
        assertEquals(HostBatteryPowerState.IDLE, parsed.batteryState)
    }

    @Test
    fun `rejects empty objects, non-objects, negative values, non-finite numbers, wrong types, and unknown batteryState`() {
        assertNull(HostPowerLoad.parse(null))
        assertNull(HostPowerLoad.parse(JsonNull))
        assertNull(HostPowerLoad.parse(JsonArray(emptyList())))
        assertNull(HostPowerLoad.parse(JsonPrimitive("12 W")))
        assertNull(HostPowerLoad.parse(JsonObject(emptyMap())))
        assertNull(
            HostPowerLoad.parse(
                KettuJson.parseToJsonElement("""{"systemWatts":null,"cpuWatts":null,"batteryWatts":null}"""),
            ),
        )
        assertNull(
            HostPowerLoad.parse(
                KettuJson.parseToJsonElement("""{"systemWatts":null,"cpuWatts":null,"batteryWatts":null,"batteryState":"idle"}"""),
            ),
        )
        assertNull(
            HostPowerLoad.parse(
                KettuJson.parseToJsonElement("""{"systemWatts":-0.5,"cpuWatts":null,"batteryWatts":null}"""),
            ),
        )
        assertNull(
            HostPowerLoad.parse(
                KettuJson.parseToJsonElement("""{"systemWatts":null,"cpuWatts":-1,"batteryWatts":null}"""),
            ),
        )
        assertNull(
            HostPowerLoad.parse(
                KettuJson.parseToJsonElement("""{"systemWatts":null,"cpuWatts":null,"batteryWatts":-3.2}"""),
            ),
        )
        assertNull(
            HostPowerLoad.parse(
                buildJsonObject { put("systemWatts", JsonPrimitive(Double.NaN)) },
            ),
        )
        assertNull(
            HostPowerLoad.parse(
                buildJsonObject { put("cpuWatts", JsonPrimitive(Double.POSITIVE_INFINITY)) },
            ),
        )
        assertNull(
            HostPowerLoad.parse(
                buildJsonObject { put("batteryWatts", JsonPrimitive(Double.NEGATIVE_INFINITY)) },
            ),
        )
        // Quoted strings and booleans must not be coerced into wattage numbers.
        assertNull(
            HostPowerLoad.parse(
                KettuJson.parseToJsonElement("""{"systemWatts":"12.4"}"""),
            ),
        )
        assertNull(
            HostPowerLoad.parse(
                KettuJson.parseToJsonElement("""{"cpuWatts":true}"""),
            ),
        )
        // Invalid or non-string batteryState invalidates the power payload.
        assertNull(
            HostPowerLoad.parse(
                KettuJson.parseToJsonElement("""{"batteryWatts":10,"batteryState":"turbo"}"""),
            ),
        )
        assertNull(
            HostPowerLoad.parse(
                KettuJson.parseToJsonElement("""{"batteryWatts":10,"batteryState":"CHARGING"}"""),
            ),
        )
        assertNull(
            HostPowerLoad.parse(
                KettuJson.parseToJsonElement("""{"batteryWatts":10,"batteryState":1}"""),
            ),
        )
    }

    @Test
    fun `primaryReading prefers systemWatts over cpuWatts and never promotes batteryWatts`() {
        val both = HostPowerLoad(
            systemWatts = 24.5,
            cpuWatts = 12.1,
            batteryWatts = 10.0,
            batteryState = HostBatteryPowerState.DISCHARGING,
        )
        assertEquals(
            PrimaryPowerReading(PrimaryPowerReading.Kind.SYSTEM, 24.5),
            both.primaryReading,
        )

        val cpuOnly = HostPowerLoad(
            systemWatts = null,
            cpuWatts = 16.2,
            batteryWatts = null,
        )
        assertEquals(
            PrimaryPowerReading(PrimaryPowerReading.Kind.CPU, 16.2),
            cpuOnly.primaryReading,
        )

        val batteryOnly = HostPowerLoad(
            systemWatts = null,
            cpuWatts = null,
            batteryWatts = 14.8,
            batteryState = HostBatteryPowerState.DISCHARGING,
        )
        assertNull(batteryOnly.primaryReading)
        assertNull(HostPowerLoad.primaryReading(null))

        // Invalid direct constructor values are safely ignored.
        val corrupted = HostPowerLoad(systemWatts = Double.NaN, cpuWatts = 9.4)
        assertEquals(
            PrimaryPowerReading(PrimaryPowerReading.Kind.CPU, 9.4),
            corrupted.primaryReading,
        )
    }

    @Test
    fun `formatWatts formats one decimal place and strips trailing dot-zero`() {
        assertEquals("10.3 W", HostPowerLoad.formatWatts(10.3))
        assertEquals("30 W", HostPowerLoad.formatWatts(30.0))
        assertEquals("0 W", HostPowerLoad.formatWatts(0.0))
        assertEquals("0 W", HostPowerLoad.formatWatts(-0.0))
        assertEquals("12 W", HostPowerLoad.formatWatts(12.04))
        assertEquals("12.1 W", HostPowerLoad.formatWatts(12.05))
        assertEquals("13 W", HostPowerLoad.formatWatts(12.96))
        assertEquals("100.3 W", HostPowerLoad.formatWatts(100.25))
        assertEquals("0 W", HostPowerLoad.formatWatts(-2.5))
        assertEquals("0 W", HostPowerLoad.formatWatts(Double.NaN))
        assertEquals("0 W", HostPowerLoad.formatWatts(Double.POSITIVE_INFINITY))
    }

    @Test
    fun `HostLoad preserves valid power, ignores malformed power, and omits absent power on wire`() {
        val withoutPower = HostLoad(
            at = 1_800_000_000_000.0,
            cpu = HostLoad.Cpu(percent = 12.3, cores = 8.0),
            memory = HostLoad.Memory(used = 4e9, total = 16e9, state = HostLoad.MemoryState.PLENTY),
        )
        val encodedWithout = KettuJson.encodeToString(withoutPower)
        assertFalse(encodedWithout.contains("\"power\""))
        assertNull(KettuJson.decodeFromString<HostLoad>(encodedWithout).power)

        val withPower = withoutPower.copy(
            power = HostPowerLoad(
                systemWatts = 10.3,
                cpuWatts = null,
                batteryWatts = 0.0,
                batteryState = HostBatteryPowerState.IDLE,
            ),
        )
        val encodedWith = KettuJson.encodeToString(withPower)
        val roundTripped = KettuJson.decodeFromString<HostLoad>(encodedWith)
        assertEquals(withPower.power, roundTripped.power)

        // Malformed or empty power objects do not break HostLoad decoding.
        val malformedPowerEvent = Json.parseToJsonElement(
            """
            {
              "type": "host.load",
              "load": {
                "at": 1800000000000,
                "cpu": { "percent": 20, "cores": 10 },
                "memory": { "used": 8000000000, "total": 32000000000, "state": "plenty" },
                "power": { "systemWatts": -5, "batteryState": "unknown" }
              }
            }
            """.trimIndent(),
        )
        val decodedEvent = HostLoad.fromEvent(malformedPowerEvent)
        assertNotNull(decodedEvent)
        assertEquals(20.0, decodedEvent!!.cpu.percent)
        assertNull(decodedEvent.power)

        // Valid power inside host.load event decodes cleanly.
        val validPowerEvent = Json.parseToJsonElement(
            """
            {
              "type": "host.load",
              "load": {
                "at": 1800000000000,
                "cpu": { "percent": 31, "cores": 12 },
                "memory": { "used": 12000000000, "total": 32000000000, "state": "plenty" },
                "power": { "systemWatts": null, "cpuWatts": 15.6, "batteryWatts": 22.0, "batteryState": "discharging" }
              }
            }
            """.trimIndent(),
        )
        val decodedValid = HostLoad.fromEvent(validPowerEvent)
        assertEquals(
            HostPowerLoad(
                systemWatts = null,
                cpuWatts = 15.6,
                batteryWatts = 22.0,
                batteryState = HostBatteryPowerState.DISCHARGING,
            ),
            decodedValid?.power,
        )
    }
}
