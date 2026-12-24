package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.attachments

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage
import java.awt.image.DataBufferByte
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import javax.imageio.ImageIO

class ReportPngOptimiserTest {
  private val optimiser = ReportImageOptimiser(enabled = true, minimumBytes = 1)

  @Test
  fun `recompresses RGB while preserving pixels and all non-image chunks`() {
    val original = fixture("map.png")
    val revised = optimiser.forReport("image/png", original, isInline = true)
    assertThat(revised.size).isLessThan(original.size)
    assertThat(metadata(revised)).isEqualTo(metadata(original))
    assertThat(samples(revised)).isEqualTo(samples(original))
    assertThat(optimiser.forReport("image/png", revised, isInline = true)).isSameAs(revised)
  }

  @Test
  fun `lossless comparison rejects a one-level change in the last pixel`() {
    val image = BufferedImage(12, 13, BufferedImage.TYPE_3BYTE_BGR)
    fun png() = ByteArrayOutputStream().also { ImageIO.write(image, "PNG", it) }.toByteArray()
    val original = png()
    image.raster.setSample(11, 12, 1, 1)
    assertThat(ReportPngOptimiser.samePixels(original, png())).isFalse()
  }

  @Test
  fun `only standalone grayscale images are eligible`() {
    val gray = BufferedImage(200, 200, BufferedImage.TYPE_BYTE_GRAY)
    for (y in 0 until gray.height) {
      for (x in 0 until gray.width) gray.raster.setSample(x, y, 0, (x / 6 + y / 4) % 256)
    }
    val bytes = ByteArrayOutputStream().also { ImageIO.write(gray, "PNG", it) }.toByteArray()
    assertThat(optimiser.forReport("image/png", bytes, isInline = true)).isSameAs(bytes)
    val revised = optimiser.forReport("image/png", bytes, isInline = false)
    assertThat(revised.size).isLessThan(bytes.size)
    assertThat(samples(revised)).isEqualTo(samples(bytes))
  }

  @Test
  fun `one flag and threshold protect PNGs as well as JPEGs`() {
    val original = fixture("opaque-sample.png")
    assertThat(ReportImageOptimiser(false, 1).forReport("image/png", original, isInline = false)).isSameAs(original)
    assertThat(ReportImageOptimiser(true, original.size + 1).forReport("image/png", original, isInline = false)).isSameAs(original)
    assertThat(optimiser.forReport("image/jpeg", original, isInline = false)).isSameAs(original)
  }

  @Test
  fun `preserves alpha, keyed transparency, animation and damaged images`() {
    val rgb = fixture("opaque-sample.png")
    val invalidCrc = rgb.clone().apply { this[lastIndex] = (last() + 1).toByte() }
    val transparent = rgb.withChunkAfterHeader("tRNS", ByteArray(6))
    val animated = rgb.withChunkAfterHeader("acTL", ByteBuffer.allocate(8).putInt(2).putInt(0).array())
    for (original in listOf(fixture("image.png"), transparent, animated, invalidCrc, rgb.copyOf(rgb.size - 1))) {
      assertThat(optimiser.forReport("image/png", original, isInline = false)).isSameAs(original)
    }
  }

  @Test
  fun `never discards trailing data inside an IDAT or after IEND`() {
    val original = fixture("opaque-sample.png")
    val end = original.size - 12
    val extraIdat = original.copyOfRange(0, end) + chunk("IDAT", byteArrayOf(42)) + original.copyOfRange(end, original.size)
    for (bytes in listOf(extraIdat, original + 42.toByte())) {
      assertThat(optimiser.forReport("image/png", bytes, isInline = true)).isSameAs(bytes)
    }
  }

  private fun ByteArray.withChunkAfterHeader(name: String, data: ByteArray): ByteArray = copyOfRange(0, 33) + chunk(name, data) + copyOfRange(33, size)

  private fun chunk(name: String, data: ByteArray): ByteArray {
    val content = name.toByteArray(Charsets.US_ASCII) + data
    val crc = CRC32().apply { update(content) }.value.toInt()
    return ByteBuffer.allocate(12 + data.size).putInt(data.size).put(content).putInt(crc).array()
  }

  private fun metadata(bytes: ByteArray): ByteArray {
    val result = ByteArrayOutputStream()
    val stream = bytes.inputStream().apply { skipNBytes(8) }
    while (stream.available() > 0) {
      val header = stream.readNBytes(8)
      val body = stream.readNBytes(ByteBuffer.wrap(header).int + 4)
      if (String(header, 4, 4, Charsets.US_ASCII) != "IDAT") {
        result.write(header)
        result.write(body)
      }
    }
    return result.toByteArray()
  }

  private fun samples(bytes: ByteArray) = (ImageIO.read(bytes.inputStream()).raster.dataBuffer as DataBufferByte).data

  private fun fixture(name: String) = requireNotNull(javaClass.getResource("/integration-tests/attachments/$name")).readBytes()
}
