package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2

import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor
import com.itextpdf.kernel.pdf.canvas.parser.listener.SimpleTextExtractionStrategy
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.kotlin.mock
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.getInputStream
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.getReadablePdfDocument
import java.nio.file.Path

@ExtendWith(MockitoExtension::class)
class ITextServicePdfRendererTest {

  @TempDir
  lateinit var tempDir: Path

  lateinit var pdfRenderRequest: PdfRenderRequest

  private val subjectAccessRequest: SubjectAccessRequest = mock()
  private val pdfResourceResolverFactory: PdfResourceResolverFactory = mock()

  private val renderer = ITextServicePdfRenderer(pdfResourceResolverFactory)

  @BeforeEach
  fun setup() {
    pdfRenderRequest = PdfRenderRequest(
      subjectName = "Barny Gumble",
      subjectAccessRequest = subjectAccessRequest,
      reportDir = tempDir,
    )
  }

  @Test
  fun `should render html content to a valid pdf`() = runTest {
    val outputPath = tempDir.resolve("service.pdf")

    renderer.generateServicePdf(pdfRenderRequest, outputPath, "<h1>Test Service Report</h1>".byteInputStream())

    assertThat(outputPath).exists()
    getReadablePdfDocument(getInputStream(outputPath)).use { pdf ->
      assertThat(pdf.numberOfPages).isEqualTo(1)
      assertThat(pageText(pdf, 1)).contains("Test Service Report")
    }
  }

  @Test
  fun `should return the number of converted elements and no image count`() = runTest {
    val outputPath = tempDir.resolve("service.pdf")

    val stats = renderer.generateServicePdf(pdfRenderRequest, outputPath, "<h1>Title</h1><p>one</p><p>two</p>".byteInputStream())

    assertThat(stats).isEqualTo(ServiceHtmlStats(elementCount = 3, imageCount = null))
  }

  @Test
  fun `should start a new page when the html contains a page break`() = runTest {
    val html = """
      <h1>Page one</h1>
      <div style="page-break-before: always;"></div>
      <h1>Page two</h1>
    """.trimIndent()
    val outputPath = tempDir.resolve("service.pdf")

    renderer.generateServicePdf(pdfRenderRequest, outputPath, html.byteInputStream())

    getReadablePdfDocument(getInputStream(outputPath)).use { pdf ->
      assertThat(pdf.numberOfPages).isEqualTo(2)
      assertThat(pageText(pdf, 1)).contains("Page one")
      assertThat(pageText(pdf, 2)).contains("Page two")
    }
  }

  @Test
  fun `should render an encoded image element to the pdf`() = runTest {
    val base64Png = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="
    val html = """<img src="data:image/png;base64,$base64Png" style="display:block;" />"""
    val outputPath = tempDir.resolve("service.pdf")

    renderer.generateServicePdf(pdfRenderRequest, outputPath, html.byteInputStream())

    getReadablePdfDocument(getInputStream(outputPath)).use { pdf ->
      assertThat(pdf.numberOfPages).isEqualTo(1)
      val imageResources = pdf.getPage(1).resources.getResourceNames(PdfName.XObject)
      assertThat(imageResources).isNotEmpty()
    }
  }

  private fun pageText(
    pdf: PdfDocument,
    pageNumber: Int,
  ) = PdfTextExtractor.getTextFromPage(pdf.getPage(pageNumber), SimpleTextExtractionStrategy())
}
