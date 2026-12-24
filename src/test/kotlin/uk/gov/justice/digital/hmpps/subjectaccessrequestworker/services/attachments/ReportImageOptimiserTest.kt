package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.attachments

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.metadata.IIOMetadata
import javax.imageio.metadata.IIOMetadataNode
import javax.imageio.plugins.jpeg.JPEGQTable
import javax.imageio.stream.MemoryCacheImageInputStream
import javax.imageio.stream.MemoryCacheImageOutputStream

class ReportImageOptimiserTest {
  private val optimiser = ReportImageOptimiser(enabled = true, minimumBytes = 1)
  private val original = smoothJpegWithFixtureMetadata()

  private fun ReportImageOptimiser.jpeg(bytes: ByteArray) = forReport("image/jpeg", bytes, isInline = false)

  @Test
  fun `re-encodes at Q85 without resizing, changing orientation or swapping colours`() {
    val revised = ReportImageOptimiser(enabled = true, minimumBytes = original.size).jpeg(original)
    assertThat(revised.size).isLessThan(original.size)
    val metadata = jpegMetadata(revised)
    val luminance = (metadata.getElementsByTagName("dqtable").item(0) as IIOMetadataNode).userObject as JPEGQTable
    val q85Scale = 2f - 2f * 0.85f
    assertThat(luminance.table).isEqualTo(JPEGQTable.K1Luminance.getScaledInstance(q85Scale, true).table)
    val exif = (metadata.getElementsByTagName("unknown").item(0) as IIOMetadataNode).userObject as ByteArray
    assertThat(exif).isEqualTo((jpegMetadata(original).getElementsByTagName("unknown").item(0) as IIOMetadataNode).userObject)
    val jfif = metadata.getElementsByTagName("app0JFIF").item(0) as IIOMetadataNode
    assertThat(jfif.getAttribute("Xdensity")).isEqualTo("300")
    val image = ImageIO.read(revised.inputStream())
    assertThat(image.width to image.height).isEqualTo(192 to 128)
    assertThat(Color(image.getRGB(35, 35)).red).isGreaterThan(180)
    assertThat(Color(image.getRGB(130, 35)).blue).isGreaterThan(180)
  }

  @Test
  fun `keeps a smaller low-quality original rather than increasing its size`() {
    val compact = encodeJpeg(ImageIO.read(attachment("q97-sample.jpg").inputStream()), 0.1f)
    assertThat(optimiser.jpeg(compact)).isSameAs(compact)
  }

  @Test
  fun `passes through ineligible and unsupported attachments byte for byte`() {
    assertThat(ReportImageOptimiser(false, 1).jpeg(original)).isSameAs(original)
    assertThat(ReportImageOptimiser(true, original.size + 1).jpeg(original)).isSameAs(original)
    assertThat(optimiser.forReport("application/pdf", original, isInline = false)).isSameAs(original)
    val profiled = attachment("map.jpg")
    assertThat(optimiser.jpeg(profiled)).isSameAs(profiled)
    val invalid = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xd9.toByte())
    assertThat(optimiser.jpeg(invalid)).isSameAs(invalid)
    val withTrailer = original + byteArrayOf(1, 2, 0xff.toByte(), 0xd9.toByte())
    assertThat(optimiser.jpeg(withTrailer)).isSameAs(withTrailer)
  }

  @Test
  fun `replaces only JPEG img src values, preserving surrounding HTML and invalid data URIs`() {
    val src = "data:image/jpeg;base64,${Base64.getEncoder().encodeToString(original)}"
    val html = "<!-- $src --><a href='$src'>caf\u00e9</a><IMG alt='text' SRC='$src'><img src='data:image/jpeg;base64,!!!!'>"
    val result = optimiser.htmlForReport(html.byteInputStream(Charsets.ISO_8859_1), html.length.toLong())
      .bufferedReader(Charsets.ISO_8859_1).use { it.readText() }
    val revised = Base64.getEncoder().encodeToString(optimiser.jpeg(original))
    assertThat(result).isEqualTo(html.replace("SRC='$src'", "SRC='data:image/jpeg;base64,$revised'"))
  }

  @Test
  fun `uses the smaller grayscale Q85 when the decoded image passes the comparison`() {
    val gradient = BufferedImage(256, 128, BufferedImage.TYPE_BYTE_GRAY)
    for (y in 0 until gradient.height) {
      for (x in 0 until gradient.width) gradient.raster.setSample(x, y, 0, x)
    }
    val source = encodeJpeg(gradient, 1f)
    val candidate = optimiser.jpeg(source)
    assertThat(candidate.size).isLessThan(source.size)
  }

  @Test
  fun `one changed colour channel at the edge can reject an otherwise identical full page`() {
    val source = BufferedImage(129, 129, BufferedImage.TYPE_3BYTE_BGR)
    val candidate = BufferedImage(source.width, source.height, source.type)
    candidate.raster.setSample(128, 128, 2, 8)
    assertThat(ReportJpegOptimiser.withinLossLimit(source, candidate)).isTrue()
    candidate.raster.setSample(128, 128, 2, 9)
    assertThat(ReportJpegOptimiser.withinLossLimit(source, candidate)).isFalse()
  }

  private fun smoothJpegWithFixtureMetadata(): ByteArray {
    val image = BufferedImage(192, 128, BufferedImage.TYPE_3BYTE_BGR)
    for (x in 0 until image.width) {
      val red = (256 - 2 * (x - 35)).coerceIn(0, 255)
      for (y in 0 until image.height) image.setRGB(x, y, Color(red, y, 255 - red).rgb)
    }
    val reader = ImageIO.getImageReadersByFormatName("JPEG").next()
    return try {
      MemoryCacheImageInputStream(attachment("q97-sample.jpg").inputStream()).use {
        reader.input = it
        encodeJpeg(image, 1f, reader.getImageMetadata(0))
      }
    } finally {
      reader.dispose()
    }
  }

  private fun encodeJpeg(image: BufferedImage, quality: Float, metadata: IIOMetadata? = null): ByteArray {
    val writer = ImageIO.getImageWritersByFormatName("JPEG").next()
    val bytes = ByteArrayOutputStream()
    try {
      MemoryCacheImageOutputStream(bytes).use {
        writer.output = it
        val params = writer.defaultWriteParam.apply {
          compressionMode = ImageWriteParam.MODE_EXPLICIT
          compressionQuality = quality
        }
        writer.write(null, IIOImage(image, null, metadata), params)
      }
    } finally {
      writer.dispose()
    }
    return bytes.toByteArray()
  }

  private fun attachment(name: String): ByteArray = requireNotNull(javaClass.getResource("/integration-tests/attachments/$name")).readBytes()

  private fun jpegMetadata(bytes: ByteArray): IIOMetadataNode = MemoryCacheImageInputStream(bytes.inputStream()).use {
    val reader = ImageIO.getImageReadersByFormatName("JPEG").next()
    try {
      reader.input = it
      reader.getImageMetadata(0).getAsTree("javax_imageio_jpeg_image_1.0") as IIOMetadataNode
    } finally {
      reader.dispose()
    }
  }
}
