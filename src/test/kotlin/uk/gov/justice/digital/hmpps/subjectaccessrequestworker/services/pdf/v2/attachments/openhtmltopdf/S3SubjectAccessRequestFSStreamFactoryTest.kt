package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.openhtmltopdf

import com.microsoft.applicationinsights.TelemetryClient
import com.openhtmltopdf.extend.FSStream
import com.openhtmltopdf.extend.FSStreamFactory
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullAndEmptySource
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.SubjectAccessRequestException
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.InlineAttachmentUrlValidator
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.SubjectAccessRequestPdfResolveResourceException
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.URISyntaxException
import java.util.UUID

class S3SubjectAccessRequestFSStreamFactoryTest {

  private val delegate: FSStreamFactory = mock()
  private val documentStoreService: DocumentStoreService = mock()
  private val subjectAccessRequest: SubjectAccessRequest = mock()
  private val inlineAttachmentUrlValidator: InlineAttachmentUrlValidator = mock()
  private val telemetryClient: TelemetryClient = mock()

  private val s3SubjectAccessRequestFsStreamFactory = S3SubjectAccessRequestFSStreamFactory(
    subjectAccessRequest,
    inlineAttachmentUrlValidator,
    delegate,
    documentStoreService,
    telemetryClient,
  )

  @Test
  fun `Should return null if url is null`() {
    assertThat(s3SubjectAccessRequestFsStreamFactory.getUrl(null)).isNull()

    verifyNoInteractions(documentStoreService, delegate)
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = [" ", " ", "\t", "\n"])
  fun `Should return null if url is null, empty or blank`(url: String?) {
    assertThat(s3SubjectAccessRequestFsStreamFactory.getUrl(url)).isNull()

    verifyNoInteractions(documentStoreService, delegate)
  }

  @Test
  fun `Should throw exception if url is invalid`() {
    val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
      s3SubjectAccessRequestFsStreamFactory.getUrl("THIS_$%^****IS_GARBAGE_${UUID.randomUUID()}")
    }
    assertThat(actual.cause).isInstanceOf(URISyntaxException::class.java)
    verifyNoInteractions(documentStoreService, delegate)
  }

  @Test
  fun `Should call delegate when url host is not sar-inline-attachments`() {
    val fsStream: FSStream = mock()

    whenever(delegate.getUrl("http://localhost:8080/some-url-here"))
      .thenReturn(fsStream)

    val actual = s3SubjectAccessRequestFsStreamFactory.getUrl("http://localhost:8080/some-url-here")

    assertThat(actual).isEqualTo(fsStream)
    verify(delegate).getUrl("http://localhost:8080/some-url-here")
    verifyNoInteractions(documentStoreService)
  }

  @Test
  fun `Should propagate exception from delegate`() {
    val expected = RuntimeException("BOOM!")

    whenever(delegate.getUrl("http://localhost:8080/some-url-here"))
      .thenThrow(expected)

    val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
      s3SubjectAccessRequestFsStreamFactory.getUrl("http://localhost:8080/some-url-here")
    }

    assertThat(actual.cause).isEqualTo(expected)
    assertThat(actual.resourceUri).isEqualTo("http://localhost:8080/some-url-here")
    verify(delegate).getUrl("http://localhost:8080/some-url-here")
    verifyNoInteractions(documentStoreService)
  }

  @Test
  fun `Should return null if delegate returns null`() {
    whenever(delegate.getUrl("http://localhost:8080/some-url-here"))
      .thenReturn(null)

    assertThat(s3SubjectAccessRequestFsStreamFactory.getUrl("http://localhost:8080/some-url-here")).isNull()

    verify(delegate).getUrl("http://localhost:8080/some-url-here")
    verifyNoInteractions(documentStoreService)
  }

  @Test
  fun `Should propagate exception thrown from inlineAttachmentUrlValidator`() = runTest {
    val documentKey = "sar-image/${UUID.randomUUID()}.jpg"
    val inlineAttachmentUrl = "http://sar-inline-attachments/$documentKey"
    val url = URI.create(inlineAttachmentUrl).toURL()
    val expectedCause = SubjectAccessRequestException("validate url failure")

    whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
      .thenReturn(true)

    whenever(inlineAttachmentUrlValidator.validateBelongsToSubjectAccessRequest(url, subjectAccessRequest))
      .thenThrow(expectedCause)

    val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
      s3SubjectAccessRequestFsStreamFactory.getUrl(inlineAttachmentUrl)
    }

    assertThat(actual.cause).isEqualTo(expectedCause)
    assertThat(actual.resourceUri).isEqualTo("http://sar-inline-attachments/$documentKey")

    verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
    verify(inlineAttachmentUrlValidator).validateBelongsToSubjectAccessRequest(url, subjectAccessRequest)
    verifyNoInteractions(delegate)
  }

  @Test
  fun `Should propagate exception thrown from document store`() = runTest {
    val documentKey = "sar-image/${UUID.randomUUID()}.jpg"
    val inlineAttachmentUrl = "http://sar-inline-attachments$/$documentKey"
    val url = URI.create(inlineAttachmentUrl).toURL()
    val expectedCause = SubjectAccessRequestException("failed to get document")

    whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
      .thenReturn(true)

    whenever(documentStoreService.getInlineAttachment(documentKey))
      .thenThrow(expectedCause)

    val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
      s3SubjectAccessRequestFsStreamFactory.getUrl(inlineAttachmentUrl)
    }

    assertThat(actual.cause).isEqualTo(expectedCause)
    assertThat(actual.resourceUri).isEqualTo("/$documentKey")

    verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
    verify(inlineAttachmentUrlValidator).validateBelongsToSubjectAccessRequest(url, subjectAccessRequest)
    verify(documentStoreService).getInlineAttachment(documentKey)
    verifyNoInteractions(delegate)
  }

  @Test
  fun `Should return FSStream for inline attachment`() = runTest {
    val documentKey = "/sar-image/${UUID.randomUUID()}.jpg"
    val inlineAttachmentUrl = "http://sar-inline-attachments/$documentKey"
    val url = URI.create(inlineAttachmentUrl).toURL()
    val attachmentInputStream = ByteArrayInputStream("$documentKey image data here".toByteArray())
    val expected = InlineAttachmentFsStream(attachmentInputStream)

    whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
      .thenReturn(true)

    whenever(documentStoreService.getInlineAttachment(documentKey))
      .thenReturn(attachmentInputStream)

    val actual = s3SubjectAccessRequestFsStreamFactory.getUrl(inlineAttachmentUrl)

    assertThat(actual).isEqualTo(expected)

    verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
    verify(inlineAttachmentUrlValidator).validateBelongsToSubjectAccessRequest(url, subjectAccessRequest)
    verify(documentStoreService).getInlineAttachment(documentKey)
    verifyNoInteractions(delegate)
  }
}
