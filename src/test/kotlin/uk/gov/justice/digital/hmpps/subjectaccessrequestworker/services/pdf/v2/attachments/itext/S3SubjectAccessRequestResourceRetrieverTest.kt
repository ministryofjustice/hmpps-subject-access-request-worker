package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.itext

import com.itextpdf.styledxmlparser.resolver.resource.IResourceRetriever
import com.microsoft.applicationinsights.TelemetryClient
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Nested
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
import org.mockito.kotlin.verifyNoMoreInteractions
import org.mockito.kotlin.whenever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent.GET_ATTACHMENT
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent.RESOLVE_INLINE_ATTACHMENT
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.SubjectAccessRequestException
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.errorcode.ErrorCode.Companion.S3_GET_ERROR
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.InlineAttachmentUrlValidator
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.SubjectAccessRequestPdfResolveResourceException
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStreamReader
import java.net.URI
import java.util.UUID

class S3SubjectAccessRequestResourceRetrieverTest {

  private val documentStoreService: DocumentStoreService = mock()
  private val subjectAccessRequest: SubjectAccessRequest = mock()
  private val inlineAttachmentUrlValidator: InlineAttachmentUrlValidator = mock()
  private val telemetryClient: TelemetryClient = mock()
  private val proxy: IResourceRetriever = mock()

  private val s3ResourceRetriever = S3SubjectAccessRequestResourceRetriever(
    proxy,
    subjectAccessRequest,
    documentStoreService,
    inlineAttachmentUrlValidator,
    telemetryClient,
  )
  private val documentKey = "${UUID.randomUUID()}/wiremock-test-service/image1234.jpg"
  private val url = URI("http://sar-inline-attachments/$documentKey").toURL()

  @Nested
  inner class GetInputStreamByUrl {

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
      verifyNoMoreInteractions(proxy)
    }

    @Test
    fun `should propagate exception thrown by inlineAttachmentUrlValidator`() {
      val expected = SubjectAccessRequestException("Validate inline attachment url failure")

      whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
        .thenReturn(true)
      whenever(inlineAttachmentUrlValidator.validateBelongsToSubjectAccessRequest(url, subjectAccessRequest))
        .thenThrow(expected)

      val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
        s3ResourceRetriever.getInputStreamByUrl(url)?.use { inputStream ->
          fail("expected test failure")
        }
      }

      assertThat(actual.cause).isEqualTo(expected)
      assertThat(s3ResourceRetriever.getErrors()).hasSize(1)
      assertThat(s3ResourceRetriever.getErrors().first().cause).isEqualTo(expected)
      assertThat(s3ResourceRetriever.getErrors().first().resourceUri).isEqualTo(url.toString())

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verify(inlineAttachmentUrlValidator).validateBelongsToSubjectAccessRequest(url, subjectAccessRequest)
      verifyNoInteractions(documentStoreService, telemetryClient, proxy)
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

      val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
        s3ResourceRetriever.getInputStreamByUrl(url)
      }

      assertThat(actual.cause).isEqualTo(expected)
      assertThat(actual.resourceUri).isEqualTo(url.toString())
      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verifyNoInteractions(telemetryClient, proxy)
    }

    @Test
    fun `should capture and propagate exception thrown by proxy`() {
      val url = URI("http://some-hmpps-service.com/documents/$documentKey").toURL()

      whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
        .thenReturn(false)

      val expected = IOException("failed to get attachment from source")
      whenever(proxy.getInputStreamByUrl(url)).thenThrow(expected)

      val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
        s3ResourceRetriever.getInputStreamByUrl(url)?.use { inputStream ->
          fail("expected test failure")
        }
      }

      assertThat(actual.cause).isEqualTo(expected)
      assertThat(s3ResourceRetriever.getErrors()).hasSize(1)
      assertThat(s3ResourceRetriever.getErrors().first().cause).isEqualTo(expected)
      assertThat(s3ResourceRetriever.getErrors().first().resourceUri).isEqualTo(url.toString())

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verify(proxy, times(1)).getInputStreamByUrl(url)
      verifyNoMoreInteractions(inlineAttachmentUrlValidator, documentStoreService, telemetryClient, proxy)
    }

    @Test
    fun `should return data from proxy successfully`() {
      val url = URI("http://some-hmpps-service.com/documents/$documentKey").toURL()

      whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
        .thenReturn(false)

      val expected = "Proxy data here".toByteArray()
      whenever(proxy.getInputStreamByUrl(url)).thenReturn(ByteArrayInputStream(expected))

      val actual = s3ResourceRetriever.getInputStreamByUrl(url)

      assertThat(actual).isNotNull
      assertThat(actual!!.use { it.readAllBytes() }).isEqualTo(expected)

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verify(proxy, times(1)).getInputStreamByUrl(url)
      verifyNoMoreInteractions(inlineAttachmentUrlValidator, documentStoreService, telemetryClient, proxy)
    }
  }

  @Nested
  inner class GetByteArrayByUrl {

    @Test
    fun `should retrieve resource from document store when url with sar inline attachment host`() = runTest {
      val expectedBytes = ByteArrayInputStream("Hello world!".toByteArray())

      whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
        .thenReturn(true)

      whenever(documentStoreService.getInlineAttachment(documentKey))
        .thenReturn(expectedBytes)

      val actual = s3ResourceRetriever.getByteArrayByUrl(url)
      assertThat(actual).isNotNull
      assertThat(actual).isEqualTo("Hello world!".toByteArray())

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verify(documentStoreService, times(1)).getInlineAttachment(documentKey)
      verify(telemetryClient).trackEvent(
        eq(RESOLVE_INLINE_ATTACHMENT.name),
        argThat<Map<String, String>> { this["documentKey"] == documentKey && this["sizeBytes"] == "12" },
        isNull(),
      )
      verifyNoMoreInteractions(proxy)
    }

    @Test
    fun `should propagate exception thrown by inlineAttachmentUrlValidator`() {
      val expected = SubjectAccessRequestException("Validate inline attachment url failure")

      whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
        .thenReturn(true)

      whenever(inlineAttachmentUrlValidator.validateBelongsToSubjectAccessRequest(url, subjectAccessRequest))
        .thenThrow(expected)

      val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
        s3ResourceRetriever.getByteArrayByUrl(url)
      }

      assertThat(actual.cause).isEqualTo(expected)
      assertThat(s3ResourceRetriever.getErrors()).hasSize(1)
      assertThat(s3ResourceRetriever.getErrors().first().cause).isEqualTo(expected)
      assertThat(s3ResourceRetriever.getErrors().first().resourceUri).isEqualTo(url.toString())

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verify(inlineAttachmentUrlValidator).validateBelongsToSubjectAccessRequest(url, subjectAccessRequest)
      verifyNoInteractions(documentStoreService, telemetryClient, proxy)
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

      val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
        s3ResourceRetriever.getByteArrayByUrl(url)
      }

      assertThat(actual.cause).isEqualTo(expected)
      assertThat(actual.resourceUri).isEqualTo(url.toString())
      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verifyNoInteractions(telemetryClient, proxy)
    }

    @Test
    fun `should capture and propagate exception thrown by proxy`() {
      val url = URI("http://some-hmpps-service.com/documents/$documentKey").toURL()

      whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
        .thenReturn(false)

      val expected = IOException("failed to get attachment from source")
      whenever(proxy.getByteArrayByUrl(url)).thenThrow(expected)

      val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
        s3ResourceRetriever.getByteArrayByUrl(url)
      }

      assertThat(actual.cause).isEqualTo(expected)
      assertThat(s3ResourceRetriever.getErrors()).hasSize(1)
      assertThat(s3ResourceRetriever.getErrors().first().cause).isEqualTo(expected)
      assertThat(s3ResourceRetriever.getErrors().first().resourceUri).isEqualTo(url.toString())

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verify(proxy, times(1)).getByteArrayByUrl(url)
      verifyNoMoreInteractions(inlineAttachmentUrlValidator, documentStoreService, telemetryClient, proxy)
    }

    @Test
    fun `should return data from proxy successfully`() {
      val url = URI("http://some-hmpps-service.com/documents/$documentKey").toURL()

      whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
        .thenReturn(false)

      val expected = "Proxy data here".toByteArray()
      whenever(proxy.getByteArrayByUrl(url)).thenReturn(expected)

      val actual = s3ResourceRetriever.getByteArrayByUrl(url)

      assertThat(actual).isNotNull
      assertThat(actual).isEqualTo(expected)

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verify(proxy, times(1)).getByteArrayByUrl(url)
      verifyNoMoreInteractions(inlineAttachmentUrlValidator, documentStoreService, telemetryClient, proxy)
    }
  }
}
