package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2

import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor
import com.itextpdf.kernel.pdf.canvas.parser.listener.SimpleTextExtractionStrategy
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.TempDirectoryService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.getInputStream
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.getReadablePdfDocument
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.PdfResourceResolverFactory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.SubjectAccessRequestPdfResolveResourceException
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.openhtmltopdf.DefaultSubjectAccessRequestHttpStreamFactory
import java.nio.file.Path
import java.util.UUID

class OpenHtmlServicePdfRendererTest {

  @TempDir
  lateinit var tempDir: Path

  private lateinit var renderer: OpenHtmlServicePdfRenderer

  private val subjectAccessRequest: SubjectAccessRequest = mock()
  private val pdfResourceResolverFactory: PdfResourceResolverFactory = mock()
  private val fsStreamFactory: DefaultSubjectAccessRequestHttpStreamFactory = mock()
  private lateinit var tempDirectoryService: TempDirectoryService

  lateinit var pdfRenderRequest: PdfRenderRequest

  @BeforeEach
  fun setup() {
    tempDirectoryService = TempDirectoryService(tempDir)
    whenever(pdfResourceResolverFactory.createFSStreamFactoryFor(any()))
      .thenReturn(fsStreamFactory)
    renderer = OpenHtmlServicePdfRenderer(tempDirectoryService, pdfResourceResolverFactory)
    whenever(subjectAccessRequest.id).thenReturn(UUID.randomUUID())
    whenever(subjectAccessRequest.nomisId).thenReturn("A1234BC")

    pdfRenderRequest = PdfRenderRequest(
      subjectName = "Test User",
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
      val page1 = pageText(pdf, 1)
      assertThat(page1).contains("Test Service Report")
      assertContainsHeaderAndFooter(page1)
    }
  }

  @Test
  fun `should start a new page when the html contains a page break`() = runTest {
    val html = """
      <h1>Page one</h1>
      <div class="page-break"></div>
      <h1>Page two</h1>
    """.trimIndent()
    val outputPath = tempDir.resolve("service.pdf")

    renderer.generateServicePdf(pdfRenderRequest, outputPath, html.byteInputStream())

    getReadablePdfDocument(getInputStream(outputPath)).use { pdf ->
      assertThat(pdf.numberOfPages).isEqualTo(2)
      val page1 = pageText(pdf, 1)
      val page2 = pageText(pdf, 2)
      assertThat(page1).contains("Page one")
      assertThat(page2).contains("Page two")
      assertContainsHeaderAndFooter(page1)
      assertContainsHeaderAndFooter(page2)
    }
  }

  @Test
  fun `should strip style tags from the html and apply them as css rather than rendering their raw content`() = runTest {
    val html = """
      <style>p { color: #ff0000; }</style>
      <h1>Test Service Report</h1>
    """.trimIndent()
    val outputPath = tempDir.resolve("service.pdf")

    renderer.generateServicePdf(pdfRenderRequest, outputPath, html.byteInputStream())

    getReadablePdfDocument(getInputStream(outputPath)).use { pdf ->
      assertThat(pdf.numberOfPages).isEqualTo(1)
      val text = pageText(pdf, 1)
      assertThat(text).contains("Test Service Report")
      assertThat(text).doesNotContain("color")
      assertContainsHeaderAndFooter(text)
    }
  }

  @Test
  fun `should fail PDF generation if fsStreamFactory throws exception`() = runTest {
    val outputPath = tempDir.resolve("service.pdf")

    whenever(fsStreamFactory.getUrl(any()))
      .thenThrow(
        SubjectAccessRequestPdfResolveResourceException(
          cause = null,
          resourceUri = "/resource-does-not-exist"
        )
      )

    val html = """
      <h1>Page one</h1>
      <img src="http://localhost:8080/resource-does-not-exist" width="100" height="100"/>
      <h1>Page two</h1>
    """.trimIndent()

    val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
      renderer.generateServicePdf(pdfRenderRequest, outputPath, html.byteInputStream())
    }

    assertThat(actual.message).startsWith("pdf generation failed to resolve resource")
    assertThat(actual.resourceUri).isEqualTo("/resource-does-not-exist")
  }

  private fun assertContainsHeaderAndFooter(pageText: String) {
    assertThat(pageText).contains("Name: Test User")
    assertThat(pageText).contains("NOMIS ID: A1234BC")
    assertThat(pageText).contains("Official Sensitive")
  }

  private fun pageText(pdf: PdfDocument, pageNumber: Int) = PdfTextExtractor.getTextFromPage(pdf.getPage(pageNumber), SimpleTextExtractionStrategy())
}
