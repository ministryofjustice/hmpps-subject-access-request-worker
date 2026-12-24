package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.attachments

import org.jsoup.parser.Parser
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.io.InputStream
import java.util.Base64

@Component
class ReportImageOptimiser(
  @param:Value("\${report-image.optimisation-enabled}") private val enabled: Boolean,
  @param:Value("\${report-image.minimum-bytes}") private val minimumBytes: Int,
) {
  init {
    require(minimumBytes > 0) { "report-image.minimum-bytes must be positive" }
  }

  fun forReport(contentType: String?, original: ByteArray, isInline: Boolean): ByteArray {
    if (!enabled || original.size !in minimumBytes..MAX_IMAGE_BYTES) return original
    return when {
      contentType.equals("image/jpeg", ignoreCase = true) -> ReportJpegOptimiser.optimise(original)
      contentType.equals("image/png", ignoreCase = true) -> ReportPngOptimiser.optimise(original, isInline)
      else -> original
    }
  }

  fun htmlForReport(input: InputStream, size: Long): InputStream {
    if (!enabled || size < minimumBytes || size > MAX_HTML_BYTES) return input
    val original = input.use { it.readAllBytes() }
    // Keep every byte outside the ASCII src value, even in non-UTF-8 HTML.
    val html = original.toString(Charsets.ISO_8859_1)
    if (dataUris.keys.none { html.contains(it, ignoreCase = true) }) return original.inputStream()

    val doc = Parser.htmlParser().setTrackPosition(true).parseInput(html, "")
    val replacements = doc.select("img[src]").mapNotNull { image ->
      val src = image.attr("src")
      val (prefix, type) = dataUris.entries.firstOrNull { src.startsWith(it.key, ignoreCase = true) } ?: return@mapNotNull null
      val maxDecodedSize = (src.length - prefix.length).toLong() * 3 / 4
      if (maxDecodedSize !in minimumBytes.toLong()..MAX_IMAGE_BYTES + 2L) return@mapNotNull null
      val range = image.attributes().sourceRange("src").valueRange()
      if (!range.isTracked) return@mapNotNull null
      val bytes = try {
        Base64.getDecoder().decode(src.substring(prefix.length))
      } catch (_: IllegalArgumentException) {
        log.warn("Leaving inline image unchanged: invalid base64")
        return@mapNotNull null
      }
      val revised = forReport(type, bytes, isInline = true)
      if (revised === bytes) null else range to (prefix + Base64.getEncoder().encodeToString(revised))
    }
    if (replacements.isEmpty()) return original.inputStream()
    return buildString {
      var end = 0
      for ((range, replacement) in replacements.sortedBy { it.first.startPos() }) {
        append(html, end, range.startPos()).append(replacement)
        end = range.endPos()
      }
      append(html, end, html.length)
    }.byteInputStream(Charsets.ISO_8859_1)
  }

  companion object {
    internal const val MAX_PIXELS = 32_000_000L
    private const val MAX_IMAGE_BYTES = 32 * 1024 * 1024
    private const val MAX_HTML_BYTES = 64L * 1024 * 1024
    private val dataUris = listOf("image/jpeg", "image/png").associateBy { "data:$it;base64," }
    private val log = LoggerFactory.getLogger(ReportImageOptimiser::class.java)
  }
}
