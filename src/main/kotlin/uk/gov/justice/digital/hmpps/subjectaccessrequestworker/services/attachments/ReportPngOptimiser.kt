package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.attachments

import ar.com.hjg.pngj.ChunkSeqReaderPng
import ar.com.hjg.pngj.IdatChunkWriter
import ar.com.hjg.pngj.PngReaderByte
import ar.com.hjg.pngj.PngjException
import ar.com.hjg.pngj.PngjInputException
import ar.com.hjg.pngj.chunks.ChunkFactory
import ar.com.hjg.pngj.chunks.ChunkLoadBehaviour
import ar.com.hjg.pngj.chunks.ChunkRaw
import ar.com.hjg.pngj.pixels.CompressorStreamDeflater
import org.slf4j.LoggerFactory
import java.io.ByteArrayOutputStream
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

internal object ReportPngOptimiser {
  private val log = LoggerFactory.getLogger(ReportPngOptimiser::class.java)
  private const val HEADER_END = 33 // PNG signature and complete IHDR chunk
  private const val MAX_CHUNKS = 8192
  private const val CHUNK_OVERHEAD = 12 // Length, chunk type and CRC
  private const val BUFFER_SIZE = 16 * 1024
  private val supportedChunks = setOf("IHDR", "IDAT", "IEND", "gAMA", "cHRM", "sRGB", "iCCP", "sBIT", "bKGD", "pHYs", "tIME", "tEXt", "zTXt", "iTXt", "eXIf")

  fun optimise(original: ByteArray, isInline: Boolean): ByteArray {
    return try {
      val imageData = readEligibleImageData(original, isInline) ?: return original
      val candidate = recompressImageData(original, imageData) ?: return original
      if (candidate.size >= original.size) return original
      if (!samePixels(original, candidate)) {
        return keepOriginal(original, "pixel comparison did not pass")
      }
      log.info("Optimised report PNG: originalBytes={}, reportBytes={}", original.size, candidate.size)
      candidate
    } catch (e: PngjException) {
      keepOriginal(original, e.message)
    } catch (e: DataFormatException) {
      keepOriginal(original, e.message)
    }
  }

  private fun keepOriginal(original: ByteArray, reason: String?): ByteArray {
    log.warn("Leaving report PNG unchanged: {}", reason)
    return original
  }

  internal fun samePixels(original: ByteArray, candidate: ByteArray): Boolean = PngReaderByte(original.inputStream()).use { source ->
    PngReaderByte(candidate.inputStream()).use { revised ->
      if (source.imgInfo != revised.imgInfo) return false
      source.setChunkLoadBehaviour(ChunkLoadBehaviour.LOAD_CHUNK_NEVER)
      revised.setChunkLoadBehaviour(ChunkLoadBehaviour.LOAD_CHUNK_NEVER)
      repeat(source.imgInfo.rows) {
        if (!source.readRowByte().scanline.contentEquals(revised.readRowByte().scanline)) return false
      }
      true
    }
  }

  // Read raw IDATs with PNGJ's normal ordering and CRC checks; never inflate ancillary metadata.
  private class RawChunks : ChunkSeqReaderPng(false) {
    override fun isIdatKind(id: String) = false

    override fun startNewChunk(len: Int, id: String, offset: Long) {
      if (chunkCount > MAX_CHUNKS || (offset == 8L && (id != "IHDR" || len != 13)) || (id == "IEND" && len != 0)) {
        throw PngjInputException("Unsupported PNG chunk structure")
      }
      super.startNewChunk(len, id, offset)
    }
  }

  private class ImageData(
    val chunks: List<ChunkRaw>,
    val rowBytes: Int,
    val rows: Int,
    val compressedBytes: Long,
  ) {
    val start = chunks.first().offset.toInt()
    val endExclusive = chunks.last().let { it.offset.toInt() + it.len + CHUNK_OVERHEAD }
    val expectedBytes = rowBytes.toLong() * rows
  }

  private fun readEligibleImageData(original: ByteArray, isInline: Boolean): ImageData? = RawChunks().use { reader ->
    reader.setChunkFactory(ChunkFactory(false))
    reader.setMaxTotalBytesRead(original.size.toLong())
    if (original.size < HEADER_END) throw PngjInputException("Incomplete PNG header")
    reader.feedAll(original, 0, HEADER_END)
    val info = reader.imageInfo
    if (reader.isInterlaced ||
      info.bitDepth != 8 ||
      info.alpha ||
      info.indexed ||
      (info.greyscale && isInline) ||
      info.cols.toLong() * info.rows > ReportImageOptimiser.MAX_PIXELS
    ) {
      return null
    }
    val trailing = reader.feedAll(original, HEADER_END, original.size - HEADER_END)
    if (!reader.isDone || trailing != 0) throw PngjInputException("Incomplete PNG or trailing content")
    if (reader.chunks.any { it.id !in supportedChunks }) return null

    val idats = reader.chunks.filter { it.id == "IDAT" }.map { it.raw }
    if (idats.isEmpty()) throw PngjInputException("Missing PNG image data")
    ImageData(idats, info.bytesPerRow + 1, info.rows, reader.idatBytes)
  }

  private fun recompressImageData(original: ByteArray, imageData: ImageData): ByteArray? {
    val output = ByteArrayOutputStream()
    // Replace only the IDAT chunks, preserving metadata on either side byte for byte.
    output.write(original, 0, imageData.start)
    Inflater().use { inflater ->
      CompressorStreamDeflater(
        IdatChunkWriter(output),
        BUFFER_SIZE,
        imageData.expectedBytes,
        Deflater.BEST_COMPRESSION,
        Deflater.DEFAULT_STRATEGY,
      ).use { encoder ->
        if (!writeSmallerScanlines(imageData, inflater, encoder, output)) return null
      }
      // Reaching the final pixel isn't enough: don't discard truncated or trailing compressed data.
      if (!inflater.finished() || inflater.bytesWritten != imageData.expectedBytes || inflater.bytesRead != imageData.compressedBytes) {
        throw DataFormatException("Incomplete scanlines or trailing PNG image data")
      }
    }
    if (output.size() >= imageData.endExclusive) return null
    output.write(original, imageData.endExclusive, original.size - imageData.endExclusive)
    return output.toByteArray()
  }

  private fun writeSmallerScanlines(
    imageData: ImageData,
    inflater: Inflater,
    encoder: CompressorStreamDeflater,
    output: ByteArrayOutputStream,
  ): Boolean {
    val buffer = ByteArray(BUFFER_SIZE)
    var nextFilterOffset = 0L
    for (chunk in imageData.chunks) {
      if (chunk.len == 0) continue
      if (inflater.finished()) throw DataFormatException("Trailing PNG image data")
      inflater.setInput(chunk.data)
      while (!inflater.needsInput() && !inflater.finished()) {
        val bufferStart = inflater.bytesWritten
        val count = inflater.inflate(buffer)
        if ((count == 0 && !inflater.needsInput() && !inflater.finished()) || inflater.bytesWritten > imageData.expectedBytes) {
          throw DataFormatException("Invalid scanline length")
        }
        // Each scanline starts with a filter byte, even when a row spans buffers or IDAT chunks.
        while (nextFilterOffset < inflater.bytesWritten) {
          if (buffer[(nextFilterOffset - bufferStart).toInt()].toInt() !in 0..4) throw DataFormatException("Invalid scanline filter")
          nextFilterOffset += imageData.rowBytes
        }
        if (count > 0) encoder.write(buffer, 0, count)
        if (output.size() >= imageData.endExclusive) return false
      }
    }
    return true
  }
}
