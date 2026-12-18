package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.integration.inlineAttachments

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.mockito.kotlin.whenever
import org.springframework.test.context.TestPropertySource
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.client.HtmlRendererApiClient.HtmlRenderRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.integration.REFERENCE_PDF_BASE_DIR
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.mockservers.DocumentApiExtension.Companion.documentApi
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.mockservers.HmppsAuthApiExtension.Companion.hmppsAuth
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.mockservers.HtmlRendererApiExtension.Companion.htmlRendererApi
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Test verifies expected PDF is generated when OpenHtmlToPdf service renderer is configured and the S3 URL retriever is
 * configured. Inline attachments with url host 'sar-inline-attachments' will be retrieved from the S3 bucket. HTML
 * embedded images should continue to be rendered.
 */
@TestPropertySource(
  properties = [
    "application.service-renderer=openhtmltopdf",
    "application.pdf-uri-retrieval-strategy=s3",
  ],
)
class OpenHtmlToPdfInlineAttachmentsS3UrlResolverIntTest : BaseProcessorInlineAttachmentsIntTest() {
  override val referencePdfBaseDir: String = "${REFERENCE_PDF_BASE_DIR}/openhtmltopdf"

  @Test
  fun `should render the expected PDF using the S3 PDF URI retriever when HTML contains embedded inline attachments`() {
    whenever(dateService.reportGenerationDate())
      .thenReturn("25 November 2026")

    val serviceConfig = createServiceConfiguration(
      serviceName = "mock-service-openhtmltopdf-embedded-inline-attachments",
      label = "Wiremock Test Service",
    )

    val templateVersion = createTemplateVersion(
      serviceConfiguration = serviceConfig,
      fileHash = "cebd3e5ba1d6da7fdda3a20a0eaea1e8886df69b6c95db5b0c877730ec87842f",
      version = 13,
    )

    val sar = createSarWithServiceDetails(
      serviceConfiguration = serviceConfig,
      templateVersion = templateVersion,
      nomisId = "A1234AA",
      dateFrom = null,
      dateTo = LocalDate.of(2026, 11, 25),
      sarCaseReferenceNumber = "DL",
      requestDateTime = LocalDateTime.of(2026, 11, 25, 12, 0, 0),
    )

    val htmlRenderRequest = HtmlRenderRequest(
      subjectAccessRequest = sar,
      serviceConfigurationId = serviceConfig.id,
    )

    executeTest(htmlRenderRequest, serviceConfig, sar, 13)

    assertSuccessful(htmlRenderRequest, sar, serviceConfig, 13)
  }

  @Test
  fun `should render the expected PDF using the S3 PDF URI retriever when HTML contains S3 inline attachments URLs`() {
    whenever(dateService.reportGenerationDate())
      .thenReturn("25 November 2026")

    val serviceConfig = createServiceConfiguration(
      serviceName = "mock-service-openhtmltopdf-s3-inline-attachments",
      label = "Wiremock Test Service",
    )

    val templateVersion = createTemplateVersion(
      serviceConfiguration = serviceConfig,
      fileHash = "cebd3e5ba1d6da7fdda3a20a0eaea1e8886df69b6c95db5b0c877730ec87842f",
      version = 13,
    )

    whenever(dateService.reportGenerationDate())
      .thenReturn("26 November 2026")

    addInlineAttachmentsToS3Bucket(
      InlineAttachment(
        serviceConfig = serviceConfig,
        filename = "map.jpg",
        attachmentFilename = "35eab234-d32f-4008-9ad7-9af5aef7e985.jpg",
      ),

      InlineAttachment(
        serviceConfig = serviceConfig,
        filename = "image.png",
        attachmentFilename = "d3e0ace5-3bd5-4f88-bf33-4343c15fd89e.png",
      ),

      InlineAttachment(
        serviceConfig = serviceConfig,
        filename = "map.gif",
        attachmentFilename = "d856863c-067a-4489-adaf-1463b40a3e89.gif",
      ),
    )

    addAttachmentsToS3Bucket(
      Attachment(
        serviceConfig = serviceConfig,
        filename = "map.jpg",
        attachmentFilename = "Map image",
        contentType = "image/jpeg",
        attachmentNumber = 1,
      ),
      Attachment(
        serviceConfig = serviceConfig,
        filename = "doc1.pdf",
        attachmentFilename = "Test document",
        contentType = "application/pdf",
        attachmentNumber = 2,
      ),
      Attachment(
        serviceConfig = serviceConfig,
        filename = "test.mp4",
        attachmentFilename = "Video recording",
        contentType = "video/mp4",
        attachmentNumber = 3,
      ),
      Attachment(
        serviceConfig = serviceConfig,
        filename = "doc1.docx",
        attachmentFilename = "Word document",
        contentType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        attachmentNumber = 4,
      ),
    )

    val sar = createSarWithServiceDetails(
      serviceConfiguration = serviceConfig,
      templateVersion = templateVersion,
      dateFrom = null,
      dateTo = LocalDate.of(2026, 11, 26),
      nomisId = "A1234AA",
      sarCaseReferenceNumber = "Test1",
      requestDateTime = LocalDateTime.of(2026, 11, 26, 12, 0, 0),
    )

    val htmlRenderRequest = HtmlRenderRequest(
      subjectAccessRequest = sar,
      serviceConfigurationId = serviceConfig.id,
    )

    executeTest(htmlRenderRequest, serviceConfig, sar, 13)

    assertSuccessful(htmlRenderRequest, sar, serviceConfig, 13)
  }

  @Test
  fun `should not generate report when resolving inline attachment resource fails`() = runTest {
    val serviceConfig = createServiceConfiguration(
      serviceName = "mock-service-openhtmltopdf-s3-inline-attachments",
      label = "Mock Service Openhtmltopdf S3 Inline Attachments",
      templateMigrated = false,
    )

    val sar = createSarWithServiceDetails(
      serviceConfiguration = serviceConfig,
      templateVersion = null,
      dateFrom = LocalDate.of(2024, 1, 1),
      dateTo = LocalDate.of(2025, 1, 1),
      sarCaseReferenceNumber = "666",
      nomisId = "nomis-666",
      requestDateTime = LocalDateTime.of(2025, 1, 1, 12, 0, 0),
    )

    val htmlRenderRequest = HtmlRenderRequest(
      subjectAccessRequest = sar,
      serviceConfigurationId = serviceConfig.id,
    )

    assertSubjectAccessRequestUnclaimed(sar)

    executeTest(htmlRenderRequest, serviceConfig, sar, null)

    assertSubjectAccessRequestClaimed(sar)

    hmppsAuth.verifyCalledOnce()
    htmlRendererApi.verifyRenderCalled(1, htmlRenderRequest)
    documentApi.verifyNeverCalled()

    assertOpenHtmlToPdfFailedToResolveResourceUris(
      sar = sar,
      expectedResourceUri = "https://sar-inline-attachments/83f1f9af-1036-4273-8252-633f6c7cc1d6/mock-service-openhtmltopdf-s3-inline-attachments/inline-attachments/35eab234-d32f-4008-9ad7-9af5aef7e985.jpg",
    )
  }
}
