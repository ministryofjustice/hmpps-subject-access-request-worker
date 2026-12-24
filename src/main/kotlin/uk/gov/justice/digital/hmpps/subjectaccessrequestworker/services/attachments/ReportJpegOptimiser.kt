package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.attachments

import org.slf4j.LoggerFactory
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.imageio.IIOException
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageReader
import javax.imageio.ImageWriteParam
import javax.imageio.metadata.IIOMetadata
import javax.imageio.metadata.IIOMetadataNode
import javax.imageio.plugins.jpeg.JPEGImageWriteParam
import javax.imageio.stream.MemoryCacheImageInputStream
import javax.imageio.stream.MemoryCacheImageOutputStream
import kotlin.math.abs

internal object ReportJpegOptimiser {
  private val log = LoggerFactory.getLogger(ReportJpegOptimiser::class.java)
  private const val MAX_SAMPLE_DELTA = 8

  fun optimise(original: ByteArray): ByteArray {
    if (!isSingleJpeg(original)) {
      log.warn("Leaving report JPEG unchanged: missing JPEG boundaries, embedded JPEG or trailing content")
      return original
    }
    return try {
      withJpegReader(original) { reader ->
        val metadata = eligibleMetadata(reader) ?: return original
        val source = reader.read(0)
        val candidate = encodeAtQ85(source, metadata, reader) ?: return original
        if (candidate.size >= original.size) return original
        if (!withinLossLimit(source, decodeJpeg(candidate, reader))) {
          log.info("Leaving report JPEG unchanged: pixel comparison did not pass")
          return original
        }
        log.info("Optimised report JPEG: originalBytes={}, reportBytes={}", original.size, candidate.size)
        candidate
      }
    } catch (e: IOException) {
      log.warn("Leaving report JPEG unchanged: codec could not process image", e)
      original
    } catch (e: IllegalArgumentException) {
      log.warn("Leaving report JPEG unchanged: invalid codec input", e)
      original
    }
  }

  // An earlier end marker could be a thumbnail, another frame, or appended data. Don't discard it.
  private fun isSingleJpeg(bytes: ByteArray): Boolean = bytes.size >= 4 &&
    bytes[0] == 0xff.toByte() &&
    bytes[1] == 0xd8.toByte() &&
    bytes[bytes.lastIndex - 1] == 0xff.toByte() &&
    bytes.last() == 0xd9.toByte() &&
    (2 until bytes.lastIndex - 1).none { bytes[it] == 0xff.toByte() && bytes[it + 1] == 0xd9.toByte() }

  private inline fun <T> withJpegReader(bytes: ByteArray, read: (ImageReader) -> T): T = MemoryCacheImageInputStream(bytes.inputStream()).use { input ->
    val reader = ImageIO.getImageReadersByFormatName("JPEG").next()
    try {
      reader.input = input
      reader.addIIOReadWarningListener { _, _ -> throw IIOException("JPEG reader reported a warning") }
      read(reader)
    } finally {
      reader.dispose()
    }
  }

  private fun decodeJpeg(bytes: ByteArray, reader: ImageReader): BufferedImage = MemoryCacheImageInputStream(bytes.inputStream()).use {
    reader.input = it
    reader.read(0)
  }

  private fun eligibleMetadata(reader: ImageReader): IIOMetadata? {
    val pixels = reader.getWidth(0).toLong() * reader.getHeight(0)
    if (pixels > ReportImageOptimiser.MAX_PIXELS || reader.getNumThumbnails(0) != 0) return null
    val metadata = reader.getImageMetadata(0)
    val tree = metadata.getAsTree("javax_imageio_jpeg_image_1.0") as IIOMetadataNode
    return metadata.takeIf { supportsMetadata(tree) }
  }

  private fun encodeAtQ85(image: BufferedImage, metadata: IIOMetadata, reader: ImageReader): ByteArray? {
    val writer = ImageIO.getImageWriter(reader) ?: return null
    return try {
      writer.addIIOWriteWarningListener { _, _, _ -> throw IIOException("JPEG writer reported a warning") }
      val result = ByteArrayOutputStream()
      MemoryCacheImageOutputStream(result).use { output ->
        writer.output = output
        val params = (writer.defaultWriteParam as JPEGImageWriteParam).apply {
          compressionMode = ImageWriteParam.MODE_EXPLICIT
          compressionQuality = 0.85f
          optimizeHuffmanTables = true
        }
        writer.write(null, IIOImage(image, null, metadata), params)
      }
      result.toByteArray()
    } finally {
      writer.dispose()
    }
  }

  internal fun withinLossLimit(source: BufferedImage, candidate: BufferedImage): Boolean {
    if (source.width != candidate.width || source.height != candidate.height || source.type != candidate.type) return false
    if (source.type != BufferedImage.TYPE_BYTE_GRAY && source.type != BufferedImage.TYPE_3BYTE_BGR) return false

    // Don't average away a small change, such as a single pencil mark on an otherwise blank page.
    val sourceRow = IntArray(source.width * source.raster.numBands)
    val candidateRow = IntArray(sourceRow.size)
    for (y in 0 until source.height) {
      source.raster.getPixels(0, y, source.width, 1, sourceRow)
      candidate.raster.getPixels(0, y, source.width, 1, candidateRow)
      for (i in sourceRow.indices) {
        if (abs(sourceRow[i] - candidateRow[i]) > MAX_SAMPLE_DELTA) return false
      }
    }
    return true
  }

  private fun supportsMetadata(tree: IIOMetadataNode): Boolean {
    val components = tree.getElementsByTagName("componentSpec")
    val isYCbCr = components.length == 3 &&
      (0..2).all {
        (components.item(it) as IIOMetadataNode).getAttribute("componentId") == (it + 1).toString()
      }
    if (components.length != 1 && !isYCbCr) return false
    if (tree.getElementsByTagName("app2ICC").length != 0 || tree.getElementsByTagName("app14Adobe").length != 0) return false

    // Opaque segments may contain a colour profile or offsets into the original file (e.g. MPO).
    val unknown = tree.getElementsByTagName("unknown")
    return (0 until unknown.length).all {
      val marker = unknown.item(it) as IIOMetadataNode
      val data = marker.userObject as? ByteArray ?: return false
      marker.getAttribute("MarkerTag") == "225" && data.size >= 6 && String(data, 0, 6, Charsets.US_ASCII) == "Exif\u0000\u0000"
    }
  }
}
