package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.poc

import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.utils.PdfMerger
import java.io.FilterOutputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.fileSize

fun main(args: Array<String>) {
  val scan = args.firstOrNull() == "--scan"
  val options = if (scan) args.drop(1) else args.toList()
  require(options.size >= 4) { "Usage: [--scan] <new-output-dir> <max-part-bytes> <merge-below-bytes> <ordered-input.pdf>..." }
  if (!scan) println("Local POC: outputs will not be virus-scanned.")
  val outputs = assemblePdfVolumes(
    Path.of(options[0]),
    options[1].toLong(),
    options[2].toLong(),
    options.drop(3).asSequence().map(Path::of),
    if (scan) ::scanWithClamAv else null,
  )
  outputs.forEach { println("${it.fileName}: ${it.fileSize()} bytes ($it)") }
}

private fun scanWithClamAv(path: Path) {
  val status = ProcessBuilder("clamdscan", "--fdpass", path.toString()).inheritIO().start().waitFor()
  check(status == 0) { "ClamAV did not clear ${path.fileName} (exit $status); no output published" }
}

private data class Pages(val path: Path, val first: Int, val last: Int)

private fun allPages(path: Path): Pages = PdfDocument(PdfReader(path.toFile())).use {
  require(it.numberOfPages > 0) { "Empty input PDF: $path" }
  Pages(path, 1, it.numberOfPages)
}

internal fun assemblePdfVolumes(
  output: Path,
  maxPartBytes: Long,
  mergeBelowBytes: Long,
  inputs: Sequence<Path>,
  scan: ((Path) -> Unit)? = null,
): List<Path> {
  require(maxPartBytes > 0 && mergeBelowBytes > 0) { "Both limits must be positive byte counts" }
  val destination = output.toAbsolutePath().normalize()
  require(!Files.exists(destination)) { "Output already exists: $destination" }
  val work = Files.createTempDirectory(Files.createDirectories(destination.parent), ".pdf-volume-")
  val parts = mutableListOf<Path>()
  val trial = work.resolve("candidate.tmp")

  fun writePart(ranges: List<Pages>) {
    if (writeIfFits(trial, ranges, maxPartBytes)) {
      val part = work.resolve("part-%03d.pdf".format(parts.size + 1))
      Files.move(trial, part)
      scan?.invoke(part)
      parts.add(part)
    } else if (ranges.size > 1) {
      val cut = ranges.size / 2
      writePart(ranges.take(cut))
      writePart(ranges.drop(cut))
    } else {
      val pages = ranges.single()
      require(pages.first < pages.last) { "Page ${pages.first} of ${pages.path} cannot fit in $maxPartBytes bytes" }
      val cut = pages.first + (pages.last - pages.first) / 2
      writePart(listOf(pages.copy(last = cut)))
      writePart(listOf(pages.copy(first = cut + 1)))
    }
  }

  try {
    val pending = mutableListOf<Pages>()
    var estimatedBytes = 0L
    for (source in inputs) {
      val size = source.fileSize()
      if (pending.isNotEmpty() && size > maxPartBytes - estimatedBytes) {
        writePart(pending)
        pending.clear()
        estimatedBytes = 0
      }
      val pages = allPages(source)
      if (size >= maxPartBytes) {
        // Avoid trying the entire large input first. Actual closed size still decides every cut.
        val perPart = (pages.last * (maxPartBytes.toDouble() / size)).toInt().coerceAtLeast(1)
        for (first in 1..pages.last step perPart) {
          val last = minOf(pages.last.toLong(), first.toLong() + perPart - 1).toInt()
          writePart(listOf(pages.copy(first = first, last = last)))
        }
      } else {
        pending.add(pages)
        estimatedBytes += size
      }
    }
    if (pending.isNotEmpty()) writePart(pending)
    require(parts.isNotEmpty()) { "At least one input PDF is required" }

    val report = work.resolve("report.pdf")
    val deliverables = when {
      parts.size == 1 -> listOf(Files.move(parts.single(), report))
      parts.sumOf { it.fileSize() } < mergeBelowBytes && writeIfFits(trial, parts.map(::allPages), mergeBelowBytes - 1) -> {
        Files.move(trial, report)
        scan?.invoke(report)
        parts.forEach(Files::delete)
        listOf(report)
      }
      else -> parts
    }
    Files.move(work, destination)
    return deliverables.map { destination.resolve(it.fileName) }
  } finally {
    if (Files.exists(work)) {
      Files.newDirectoryStream(work).use { files -> files.forEach(Files::delete) }
      Files.delete(work)
    }
  }
}

private fun writeIfFits(trial: Path, ranges: List<Pages>, limit: Long): Boolean {
  val fits = LimitedOutputStream(Files.newOutputStream(trial), limit).use { output ->
    PdfDocument(PdfWriter(output)).use { pdf ->
      val merger = PdfMerger(pdf)
      for (pages in ranges) {
        PdfDocument(PdfReader(pages.path.toFile())).use { source ->
          merger.merge(source, pages.first, pages.last)
          pdf.flushCopiedObjects(source)
        }
        if (output.exceeded) break
      }
    }
    if (!output.exceeded) check(trial.fileSize() == output.written) { "Incomplete PDF candidate: $trial" }
    !output.exceeded
  }
  if (!fits) Files.delete(trial)
  return fits
}

// iText writes its trailer on close. Never let an oversized trial fill the filesystem,
// including when that final write crosses the limit. Discard the incomplete file afterwards.
private class LimitedOutputStream(out: OutputStream, private val limit: Long) : FilterOutputStream(out) {
  var exceeded = false
    private set
  var written = 0L
    private set

  override fun write(bytes: ByteArray, offset: Int, length: Int) {
    if (reserve(length)) out.write(bytes, offset, length)
  }

  override fun write(value: Int) {
    if (reserve(1)) out.write(value)
  }

  private fun reserve(length: Int): Boolean {
    if (length > limit - written) exceeded = true
    if (exceeded) return false
    written += length
    return true
  }
}
