package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.poc

import com.itextpdf.io.font.constants.StandardFonts
import com.itextpdf.io.image.ImageDataFactory
import com.itextpdf.kernel.font.PdfFontFactory
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.createWritablePdfDocument
import java.nio.file.Path
import kotlin.io.path.fileSize
import kotlin.random.Random

class PdfVolumePocTest {
  @TempDir
  lateinit var dir: Path

  private fun source(name: String, labels: List<String>, images: Boolean = false): Path = dir.resolve("$name.pdf").also { path ->
    createWritablePdfDocument(path).use { pdf ->
      val font = PdfFontFactory.createFont(StandardFonts.HELVETICA)
      for (label in labels) {
        val canvas = PdfCanvas(pdf.addNewPage())
        canvas.beginText().setFontAndSize(font, 12f).moveText(20.0, 750.0).showText(label).endText()
        if (images) {
          val pixels = Random(label.hashCode()).nextBytes(64 * 64 * 3)
          val image = ImageDataFactory.create(64, 64, 3, 8, pixels, null)
          canvas.addImageWithTransformationMatrix(image, 64f, 0f, 0f, 64f, 20f, 20f, false)
        }
      }
    }
  }

  private fun labels(paths: List<Path>) = paths.flatMap { path ->
    PdfDocument(PdfReader(path.toFile())).use { pdf ->
      (1..pdf.numberOfPages).map { PdfTextExtractor.getTextFromPage(pdf.getPage(it)) }
    }
  }

  @Test
  fun `conditionally merges the same chunks below the threshold but not at equality`() {
    val labels = (1..4).map { "MPA attachment $it" }
    val attachment = source("mpa", labels, images = true)
    val chunkBytes = 20_000L
    val chunks = assemblePdfVolumes(dir.resolve("parts"), chunkBytes, chunkBytes, sequenceOf(attachment))
    assertThat(chunks.map { it.fileName.toString() }).containsExactly("part-001.pdf", "part-002.pdf", "part-003.pdf", "part-004.pdf")
    assertThat(chunks.all { it.fileSize() <= chunkBytes }).isTrue()
    assertThat(labels(chunks)).isEqualTo(labels)
    val total = chunks.sumOf { it.fileSize() }

    val equal = assemblePdfVolumes(dir.resolve("equal"), chunkBytes, total, sequenceOf(attachment))
    assertThat(labels(equal)).isEqualTo(labels)
    assertThat(equal).hasSize(4)
    assertThat(dir.resolve("equal/report.pdf")).doesNotExist()

    val scanned = mutableListOf<String>()
    val merged = assemblePdfVolumes(dir.resolve("merged"), chunkBytes, total + 10_000, sequenceOf(attachment)) {
      scanned.add(it.fileName.toString())
    }
    assertThat(scanned).containsExactlyElementsOf(chunks.map { it.fileName.toString() } + "report.pdf")
    assertThat(merged).containsExactly(dir.resolve("merged/report.pdf"))
    assertThat(merged.single().fileSize()).isBetween(chunkBytes + 1, total + 9_999)
    assertThat(labels(merged)).isEqualTo(labels)
    assertThat(dir.resolve("merged/part-001.pdf")).doesNotExist()
  }

  @Test
  fun `packs small no data services in one report`() {
    val labels = (1..40).map { "Service $it - No Data" }
    val inputs = labels.mapIndexed { i, label -> source("service-$i", listOf(label)) }
    val result = assemblePdfVolumes(dir.resolve("small"), 200_000, 200_000, inputs.asSequence())
    assertThat(result).containsExactly(dir.resolve("small/report.pdf"))
    assertThat(labels(result)).isEqualTo(labels)
  }

  @Test
  fun `unsplittable page fails without leaving a partial report`() {
    val text = source("text", listOf("small service"))
    val image = source("image", listOf("large attachment page"), images = true)
    val error = assertThrows<IllegalArgumentException> {
      assemblePdfVolumes(dir.resolve("out"), 5_000, 10_000, sequenceOf(text, image))
    }
    assertThat(error).hasMessageContaining("Page 1 of $image cannot fit")
    assertThat(dir.toFile().list()).containsExactlyInAnyOrder("text.pdf", "image.pdf")
  }

  @Test
  fun `failed scan of final merge does not release even the previously cleared parts`() {
    val image = source("attachment", listOf("page 1", "page 2"), images = true)
    val error = assertThrows<IllegalStateException> {
      assemblePdfVolumes(dir.resolve("out"), 20_000, 50_000, sequenceOf(image)) {
        check(it.fileName.toString() != "report.pdf") { "scan failed" }
      }
    }
    assertThat(error).hasMessage("scan failed")
    assertThat(dir.toFile().list()).containsExactly("attachment.pdf")
  }
}
