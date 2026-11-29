package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 验证移动设备投屏视频配置（`avcC`/`hvcC`）解析、MediaCodec CSD 构造及 AVCC→Annex-B 码流转换。
 */
class DeviceVideoFormatTest {

    private fun buildAvcC(sps: ByteArray, pps: ByteArray, lengthSize: Int = 4): ByteArray {
        val lenMinusOne = (lengthSize - 1) and 0x03
        return byteArrayOf(
            0x01, 0x64, 0x00, 0x33,
            (0xfc or lenMinusOne).toByte(),
            0xe1.toByte(), // 1 个 SPS
            ((sps.size ushr 8) and 0xff).toByte(),
            (sps.size and 0xff).toByte(),
            *sps,
            0x01, // 1 个 PPS
            ((pps.size ushr 8) and 0xff).toByte(),
            (pps.size and 0xff).toByte(),
            *pps,
        )
    }

    private fun buildHvcC(vps: ByteArray, sps: ByteArray, pps: ByteArray, lengthSize: Int = 4): ByteArray {
        val header = ByteArray(23)
        header[0] = 0x01
        header[21] = (0xfc or ((lengthSize - 1) and 0x03)).toByte()
        header[22] = 0x03 // 3 组：VPS、SPS、PPS
        fun arrayChunk(nalType: Int, data: ByteArray): ByteArray = byteArrayOf(
            (0x80 or nalType).toByte(),
            0x00, 0x01,
            ((data.size ushr 8) and 0xff).toByte(),
            (data.size and 0xff).toByte(),
            *data,
        )
        return header + arrayChunk(32, vps) + arrayChunk(33, sps) + arrayChunk(34, pps)
    }

    @Test
    fun `解析 WebCodecs 字符串与 avcC 记录并生成 H264 CSD-0 与 CSD-1`() {
        assertEquals(MobileDeviceCodec.H264, MobileDeviceCodec.fromWebCodecs("avc1.640033"))
        assertEquals(MobileDeviceCodec.HEVC, MobileDeviceCodec.fromWebCodecs("hvc1.1.6.L153.B0"))
        assertNull(MobileDeviceCodec.fromWebCodecs("vp09.00.10.08"))

        val sps = byteArrayOf(0x67, 0x64, 0x00, 0x1f, 0xac.toByte())
        val pps = byteArrayOf(0x68, 0xeb.toByte(), 0xe3.toByte(), 0xcb.toByte())
        val record = buildAvcC(sps, pps, lengthSize = 4)

        val fmt = MobileDeviceVideoFormat.parse(record, MobileDeviceCodec.H264)
        assertNotNull(fmt)
        assertEquals(MobileDeviceCodec.H264, fmt!!.codec)
        assertEquals(4, fmt.lengthSize)
        assertEquals(2, fmt.parameterSets.size)

        val (csd0, csd1) = fmt.toCsdBuffers()
        assertArrayEquals(byteArrayOf(0, 0, 0, 1) + sps, csd0)
        assertArrayEquals(byteArrayOf(0, 0, 0, 1) + pps, csd1)
    }

    @Test
    fun `解析 hvcC 记录并拼接 VPS SPS PPS 至 HEVC CSD-0`() {
        val vps = byteArrayOf((32 shl 1).toByte(), 0x01, 0xaa.toByte())
        val sps = byteArrayOf((33 shl 1).toByte(), 0x01, 0xbb.toByte())
        val pps = byteArrayOf((34 shl 1).toByte(), 0x01, 0xcc.toByte())
        val record = buildHvcC(vps, sps, pps, lengthSize = 4)

        val fmt = MobileDeviceVideoFormat.parse(record, null)
        assertNotNull(fmt)
        assertEquals(MobileDeviceCodec.HEVC, fmt!!.codec)
        val (csd0, csd1) = fmt.toCsdBuffers()
        assertNull(csd1)
        assertArrayEquals(
            byteArrayOf(0, 0, 0, 1) + vps + byteArrayOf(0, 0, 0, 1) + sps + byteArrayOf(0, 0, 0, 1) + pps,
            csd0,
        )
    }

    @Test
    fun `多 NAL 单元 AVCC access unit 精确转换为 Annex-B 并拒绝畸形长度帧`() {
        val sps = byteArrayOf(0x67, 0x42, 0x00, 0x1e)
        val pps = byteArrayOf(0x68, 0xce.toByte(), 0x3c)
        val fmt = MobileDeviceVideoFormat.parse(buildAvcC(sps, pps, lengthSize = 4))!!

        val nal1 = byteArrayOf(0x06, 0x05, 0x01)
        val nal2 = byteArrayOf(0x65, 0x88.toByte(), 0x84.toByte(), 0x21)
        val au = byteArrayOf(0, 0, 0, nal1.size.toByte()) + nal1 +
            byteArrayOf(0, 0, 0, nal2.size.toByte()) + nal2

        val annexB = fmt.accessUnitToAnnexB(au)
        assertNotNull(annexB)
        assertArrayEquals(byteArrayOf(0, 0, 0, 1) + nal1 + byteArrayOf(0, 0, 0, 1) + nal2, annexB)

        // 截断或长度越界的帧必须被拒绝返回 null
        assertNull(fmt.accessUnitToAnnexB(au.copyOf(au.size - 1)))
        assertNull(fmt.accessUnitToAnnexB(byteArrayOf(0, 0, 0, 0)))
        assertNull(fmt.accessUnitToAnnexB(ByteArray(0)))
    }

    @Test
    fun `准确识别 JPEG 与 PNG 静图帧，不与视频压缩帧混淆`() {
        assertTrue(MobileDeviceVideoFormat.isStillImageFrame(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xe0.toByte())))
        assertTrue(
            MobileDeviceVideoFormat.isStillImageFrame(
                byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00),
            ),
        )
        assertFalse(MobileDeviceVideoFormat.isStillImageFrame(byteArrayOf(0x00, 0x00, 0x00, 0x04, 0x65, 0x88.toByte())))
    }
}
