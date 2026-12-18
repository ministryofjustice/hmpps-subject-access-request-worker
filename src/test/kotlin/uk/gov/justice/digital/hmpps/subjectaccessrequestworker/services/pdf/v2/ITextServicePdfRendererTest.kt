package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2

import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor
import com.itextpdf.kernel.pdf.canvas.parser.listener.SimpleTextExtractionStrategy
import com.itextpdf.kernel.pdf.xobject.PdfImageXObject
import com.itextpdf.styledxmlparser.resolver.resource.IResourceRetriever
import com.microsoft.applicationinsights.TelemetryClient
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.kotlin.atLeast
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.config.PdfUriRetrievalStrategy
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.SubjectAccessRequestException
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.getInputStream
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.getReadablePdfDocument
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.InlineAttachmentUrlValidator
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.PdfResourceResolverFactory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.itext.SubjectAccessRequestIResourceRetriever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.itext.SubjectAccessRequestResourceRetriever
import java.io.IOException
import java.net.URI
import java.nio.file.Path

@ExtendWith(MockitoExtension::class)
class ITextServicePdfRendererTest {

  @TempDir
  lateinit var tempDir: Path

  lateinit var pdfRenderRequest: PdfRenderRequest

  private val subjectAccessRequest: SubjectAccessRequest = mock()
  private val pdfResourceResolverFactory: PdfResourceResolverFactory = mock()
  private val proxyIResourceRetriever: IResourceRetriever = mock()
  private val documentStoreService: DocumentStoreService = mock()
  private val inlineAttachmentUrlValidator: InlineAttachmentUrlValidator = mock()
  private val telemetryClient: TelemetryClient = mock()

  private val resourceRetriever: SubjectAccessRequestIResourceRetriever = SubjectAccessRequestResourceRetriever(
    proxy = proxyIResourceRetriever,
    subjectAccessRequest = subjectAccessRequest,
    documentStoreService = documentStoreService,
    inlineAttachmentUrlValidator = inlineAttachmentUrlValidator,
    pdfUriRetrievalStrategy = PdfUriRetrievalStrategy.DEFAULT,
    telemetryClient = telemetryClient,
  )

  private val renderer = ITextServicePdfRenderer(pdfResourceResolverFactory)

  @BeforeEach
  fun setup() {
    whenever(pdfResourceResolverFactory.createIResourceRetrieverFor(subjectAccessRequest))
      .thenReturn(resourceRetriever)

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

    val stats = renderer.generateServicePdf(
      pdfRenderRequest,
      outputPath,
      "<h1>Title</h1><p>one</p><p>two</p>".byteInputStream(),
    )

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

  @Test
  fun `should render image via url`() = runTest {
    val imgUrl = URI.create("http://localhost:9876/small.jpg").toURL()
    val html = """<img src="http://localhost:9876/small.jpg" width="100" height="100" style="display:block;" />"""
    val imgBytes = getImageBytes()

    val outputPath = tempDir.resolve("service.pdf")

    whenever(proxyIResourceRetriever.getByteArrayByUrl(imgUrl))
      .thenReturn(imgBytes)

    renderer.generateServicePdf(pdfRenderRequest, outputPath, html.byteInputStream())

    getReadablePdfDocument(getInputStream(outputPath)).use { pdf ->
      assertThat(pdf.numberOfPages).isEqualTo(1)
      val imageResources = pdf.getPage(1).resources.getResourceNames(PdfName.XObject)
      assertThat(imageResources).hasSize(1)

      val imageStream = pdf.getPage(1).resources
        .getResource(PdfName.XObject)
        .getAsStream(imageResources.first())

      assertThat(imageStream.getAsName(PdfName.Subtype))
        .isEqualTo(PdfName.Image)

      val imageBytes = PdfImageXObject(imageStream).imageBytes
      assertThat(imageBytes).isEqualTo(imgBytes)

      verify(proxyIResourceRetriever, times(1)).getByteArrayByUrl(imgUrl)
    }
  }

  @Test
  fun `should throw exception if resourceRetriever captures error resolving image resource`() = runTest {
    val img1Url = URI.create("http://localhost:9876/small.jpg").toURL()
    val img2Url = URI.create("http://localhost:9876/large.jpg").toURL()

    val html = """<img src="$img1Url" width="100" height="100" style="display:block;" /><img src="$img2Url" width="100" height="100" style="display:block;" />""".trimIndent()

    val getImageException = IOException("image not found")

    val outputPath = tempDir.resolve("service.pdf")

    whenever(proxyIResourceRetriever.getByteArrayByUrl(img1Url))
      .thenThrow(getImageException)
    whenever(proxyIResourceRetriever.getByteArrayByUrl(img2Url))
      .thenThrow(getImageException)

    val actual = assertThrows<SubjectAccessRequestException> {
      renderer.generateServicePdf(pdfRenderRequest, outputPath, html.byteInputStream())
    }

    assertThat(actual.message).startsWith("pdf generation failed: errors resolving resources")
    assertThat(actual.params).isNotNull
    assertThat(actual.params!!).containsKey("resources")
    assertThat(actual.params["resources"] as Set<String>).isEqualTo(setOf(img1Url.toString(), img2Url.toString()))

    verify(proxyIResourceRetriever, atLeast(1)).getByteArrayByUrl(img1Url)
    verify(proxyIResourceRetriever, atLeast(1)).getByteArrayByUrl(img2Url)
  }

  private fun pageText(
    pdf: PdfDocument,
    pageNumber: Int,
  ) = PdfTextExtractor.getTextFromPage(pdf.getPage(pageNumber), SimpleTextExtractionStrategy())

  private fun getImageBytes() = this::class.java.classLoader.getResourceAsStream(
    "integration-tests/attachments/small.jpg",
  ).readBytes()
}
