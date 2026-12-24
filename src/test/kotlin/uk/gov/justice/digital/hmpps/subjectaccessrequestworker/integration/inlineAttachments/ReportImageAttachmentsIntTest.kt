package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.integration.inlineAttachments

import com.itextpdf.io.image.ImageDataFactory
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.xobject.PdfImageXObject
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.test.context.TestPropertySource
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.client.HtmlRendererApiClient.HtmlRenderRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.integration.S3TestUtils
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.mockservers.DocumentApiExtension.Companion.documentApi
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.mockservers.HmppsAuthApiExtension.Companion.hmppsAuth
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.mockservers.HtmlRendererApiExtension.Companion.htmlRendererApi
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.mockservers.PrisonApiExtension.Companion.prisonApi
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.Status
import java.util.Base64

@TestPropertySource(
  properties = [
    "application.service-renderer=openhtmltopdf",
    "application.pdf-uri-retrieval-strategy=s3",
    "report-image.optimisation-enabled=true",
    "report-image.minimum-bytes=1024",
  ],
)
class ReportImageAttachmentsIntTest : BaseProcessorInlineAttachmentsIntTest() {
  @ParameterizedTest
  @CsvSource(
    "hmpps-managing-prisoner-apps-api,smooth-gradient.jpg,image/jpeg,true",
    "hmpps-managing-prisoner-apps-api,q97-sample.jpg,image/jpeg,false",
    "other-service,q97-sample.jpg,image/jpeg,false",
    "other-service,opaque-sample.png,image/png,true",
  )
  fun `checks image fidelity for embedded, S3 inline and standalone report images from any service`(
    serviceName: String,
    filename: String,
    contentType: String,
    expectSmaller: Boolean,
  ) = runBlocking {
    val service = createServiceConfiguration(serviceName, "Test service")
    createTemplateVersion(service, fileHash = "12345")
    val sar = insertSubjectAccessRequest(service, Status.Pending)
    val render = HtmlRenderRequest(subjectAccessRequest = sar, serviceConfigurationId = service.id)
    val original = getAttachmentBytes(filename)
    addInlineAttachmentsToS3Bucket(InlineAttachment(service, filename, filename, contentType))
    addAttachmentsToS3Bucket(Attachment(service, filename, filename, contentType, attachmentNumber = 1))
    val html = """
      <img src="data:$contentType;base64,${Base64.getEncoder().encodeToString(original)}"/>
      <p class="page-break">Second image</p>
      <img src="https://sar-inline-attachments/${sar.id}/$serviceName/inline-attachments/$filename"/>
    """.trimIndent()
    val htmlKey = htmlDocumentKey(sar, serviceName)
    s3TestUtil.putFile(S3TestUtils.S3File(htmlKey, html))
    hmppsAuth.stubGrantToken()
    htmlRendererApi.stubRenderResponsesWith(render, rendererSuccessResponse(htmlKey, "1"))
    prisonApi.stubGetOffenderDetails(sar.nomisId!!)
    documentApi.stubUploadFileSuccess(sar)

    sarProcessor.execute()
    assertSubjectAccessRequestHasStatus(sar, Status.Completed)
    documentApi.verifyStoreDocumentIsCalled(1, sar.id.toString())
    val uploaded = documentApi.serveEvents.requests.single().request.getPart("file").body.asBytes()
    pdfDocumentFromInputStream(uploaded.inputStream()).use { pdf ->
      val images = (1..pdf.numberOfPages).flatMap { page ->
        pdf.getPage(page).resources.getResource(PdfName.XObject)?.values().orEmpty()
          .filterIsInstance<PdfStream>()
          .filter { it.getAsName(PdfName.Subtype) == PdfName.Image }
          .map(::PdfImageXObject)
      }.filter { it.width == 192f && it.height == 128f }
      assertThat(images).hasSize(3)
      val baseline = PdfImageXObject(ImageDataFactory.create(original)).pdfObject.getBytes(false)
      val streams = images.map { it.pdfObject.getBytes(false) }
      streams.forEach { stream ->
        if (expectSmaller) {
          assertThat(stream.size).isLessThan(baseline.size)
        } else {
          assertThat(stream).isEqualTo(original)
        }
        assertThat(stream).isEqualTo(streams.first())
      }
    }
  }
}
