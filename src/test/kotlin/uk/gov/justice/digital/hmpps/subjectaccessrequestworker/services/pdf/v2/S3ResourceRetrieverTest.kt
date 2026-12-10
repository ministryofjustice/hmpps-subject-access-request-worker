package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2

import com.microsoft.applicationinsights.TelemetryClient
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.fail
import org.mockito.kotlin.argThat
import org.mockito.kotlin.eq
import org.mockito.kotlin.isNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent.GET_ATTACHMENT
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent.RESOLVE_INLINE_ATTACHMENT
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.SubjectAccessRequestException
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.errorcode.ErrorCode.Companion.S3_GET_ERROR
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.net.URI
import java.util.UUID

class S3ResourceRetrieverTest {

  private val documentStoreService: DocumentStoreService = mock()
  private val subjectAccessRequest: SubjectAccessRequest = mock()
  private val inlineAttachmentUrlValidator: InlineAttachmentUrlValidator = mock()
  private val telemetryClient: TelemetryClient = mock()
  private val s3ResourceRetriever = S3ResourceRetriever(
    subjectAccessRequest,
    documentStoreService,
    inlineAttachmentUrlValidator,
    telemetryClient,
  )
  private val documentKey = "${UUID.randomUUID()}/wiremock-test-service/image1234.jpg"
  private val url = URI("http://sar-inline-attachments/$documentKey").toURL()

  @Test
  fun `should retrieve resource from document store when url with sar inline attachment host`() = runTest {
    val expectedBytes = ByteArrayInputStream("Hello world!".toByteArray())

    whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
      .thenReturn(true)

    whenever(documentStoreService.getInlineAttachment(documentKey))
      .thenReturn(expectedBytes)

    s3ResourceRetriever.getInputStreamByUrl(url)?.use { inputStream ->
      BufferedReader(InputStreamReader(inputStream)).use { reader ->
        assertThat(reader.readText()).isEqualTo("Hello world!")
      }
    }

    verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
    verify(documentStoreService, times(1)).getInlineAttachment(documentKey)
    verify(telemetryClient).trackEvent(
      eq(RESOLVE_INLINE_ATTACHMENT.name),
      argThat<Map<String, String>> { this["documentKey"] == documentKey && this["sizeBytes"] == "12" },
      isNull(),
    )
  }

  @Test
  fun `should propagate exception thrown by inlineAttachmentUrlValidator`() {
    val expected = SubjectAccessRequestException("Validate inline attachment url failure")

    whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
      .thenReturn(true)
    whenever(inlineAttachmentUrlValidator.validateBelongsToSubjectAccessRequest(url, subjectAccessRequest))
      .thenThrow(expected)

    val actual = assertThrows<SubjectAccessRequestException> {
      s3ResourceRetriever.getInputStreamByUrl(url)?.use { inputStream ->
        fail("expected test failure")
      }
    }

    assertThat(actual).isEqualTo(expected)
    verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
    verify(inlineAttachmentUrlValidator).validateBelongsToSubjectAccessRequest(url, subjectAccessRequest)
    verifyNoInteractions(documentStoreService, telemetryClient)
  }

  @Test
  fun `should propagate exception thrown by documentStoreService getInlineAttachment`() = runTest {
    val expected = SubjectAccessRequestException(
      message = "failed to get inline-attachment from bucket",
      event = GET_ATTACHMENT,
      errorCode = S3_GET_ERROR,
      params = mapOf(
        "inlineAttachment" to documentKey,
      ),
    )
    whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
      .thenReturn(true)

    whenever(documentStoreService.getInlineAttachment(documentKey))
      .thenThrow(expected)

    val actual = assertThrows<Exception> { s3ResourceRetriever.getInputStreamByUrl(url) }

    assertThat(actual).isEqualTo(expected)
    verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
    verifyNoInteractions(telemetryClient)
  }
}
