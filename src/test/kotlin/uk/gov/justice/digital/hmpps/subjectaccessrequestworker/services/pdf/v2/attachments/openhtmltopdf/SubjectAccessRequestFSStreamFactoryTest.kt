package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.openhtmltopdf

import com.microsoft.applicationinsights.TelemetryClient
import com.openhtmltopdf.swing.NaiveUserAgent
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.NullAndEmptySource
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoMoreInteractions
import org.mockito.kotlin.whenever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.config.PdfUriRetrievalStrategy
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.SubjectAccessRequestException
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.InlineAttachmentUrlValidator
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.SubjectAccessRequestPdfResolveResourceException
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import java.net.URLConnection
import java.util.UUID

class SubjectAccessRequestFSStreamFactoryTest {

  private val documentStoreService: DocumentStoreService = mock()
  private val subjectAccessRequest: SubjectAccessRequest = mock()
  private val inlineAttachmentUrlValidator: InlineAttachmentUrlValidator = mock()
  private val telemetryClient: TelemetryClient = mock()
  private val urlConnectionFactory: URLConnectionFactory = mock()

  private fun createSubjectAccessRequestFSStreamFactory(
    uriRetrievalStrategy: PdfUriRetrievalStrategy,
  ) = SubjectAccessRequestFSStreamFactory(
    subjectAccessRequest,
    inlineAttachmentUrlValidator,
    uriRetrievalStrategy,
    documentStoreService,
    telemetryClient,
    urlConnectionFactory,
  )

  @Nested
  inner class ValidationCases {

    @ParameterizedTest
    @EnumSource(PdfUriRetrievalStrategy::class)
    fun `Should return null if url is null`(uriRetrievalStrategy: PdfUriRetrievalStrategy) {
      val fsStreamFactory = createSubjectAccessRequestFSStreamFactory(uriRetrievalStrategy)
      assertThat(fsStreamFactory.getUrl(null)).isNull()

      verifyNoMoreInteractions(inlineAttachmentUrlValidator, documentStoreService, telemetryClient, urlConnectionFactory)
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = [" ", " ", "\t", "\n"])
    fun `Should return null if url is null, empty or blank for default uriRetrievalStrategy`(url: String?) {
      val fsStreamFactory = createSubjectAccessRequestFSStreamFactory(PdfUriRetrievalStrategy.DEFAULT)
      assertThat(fsStreamFactory.getUrl(url)).isNull()

      verifyNoMoreInteractions(inlineAttachmentUrlValidator, documentStoreService, telemetryClient, urlConnectionFactory)
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = [" ", " ", "\t", "\n"])
    fun `Should return null if url is null, empty or blank for S3 uriRetrievalStrategy`(url: String?) {
      val fsStreamFactory = createSubjectAccessRequestFSStreamFactory(PdfUriRetrievalStrategy.S3)
      assertThat(fsStreamFactory.getUrl(url)).isNull()

      verifyNoMoreInteractions(inlineAttachmentUrlValidator, documentStoreService, telemetryClient, urlConnectionFactory)
    }

    @ParameterizedTest
    @EnumSource(PdfUriRetrievalStrategy::class)
    fun `Should throw exception if url is invalid`(uriRetrievalStrategy: PdfUriRetrievalStrategy) {
      val fsStreamFactory = createSubjectAccessRequestFSStreamFactory(uriRetrievalStrategy)
      val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
        fsStreamFactory.getUrl("THIS_$%^****IS_GARBAGE_${UUID.randomUUID()}")
      }
      assertThat(actual.cause).isInstanceOf(URISyntaxException::class.java)
      verifyNoMoreInteractions(inlineAttachmentUrlValidator, documentStoreService, telemetryClient, urlConnectionFactory)
    }
  }

  @Nested
  inner class GetUrlDefaultPdfRetrievalStrategy {

    private val fsStreamFactory = createSubjectAccessRequestFSStreamFactory(PdfUriRetrievalStrategy.DEFAULT)
    private val url = "http://localhost:9999/this-is-a-made-up-url"

    @Test
    fun `Should use default method when url host is not sar-inline-attachments`() {
      val conn: URLConnection = mock()
      whenever(urlConnectionFactory.createConnection(url))
        .thenReturn(conn)

      val expectedBytes = "SAR attachment here".toByteArray()
      val expectedStream = ByteArrayInputStream(expectedBytes)
      whenever(conn.getInputStream())
        .thenReturn(expectedStream)

      val actual = fsStreamFactory.getUrl(url)

      assertThat(actual).isInstanceOf(NaiveUserAgent.DefaultHttpStream::class.java)
      assertThat(actual?.stream?.readAllBytes()).isEqualTo(expectedBytes)

      verify(urlConnectionFactory, times(1))
        .createConnection(url)

      verify(conn, times(1)).connect()

      verifyNoMoreInteractions(
        urlConnectionFactory,
        inlineAttachmentUrlValidator,
        documentStoreService,
        telemetryClient,
      )
    }

    @Test
    fun `should throw SubjectAccessRequestPdfResolveResourceException when create connection throws exception`() {
      whenever(urlConnectionFactory.createConnection(url))
        .thenThrow(IOException("URI connection failure"))

      val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
        fsStreamFactory.getUrl(url)
      }

      assertThat(actual.cause).isInstanceOf(IOException::class.java)
      assertThat(actual.cause?.message).isEqualTo("URI connection failure")
      assertThat(actual.resourceUri).isEqualTo(url)

      verify(urlConnectionFactory, times(1))
        .createConnection(url)
      verifyNoMoreInteractions(
        urlConnectionFactory,
        inlineAttachmentUrlValidator,
        documentStoreService,
        telemetryClient,
      )
    }

    @Test
    fun `should return empty stream when url connection returns null`() {
      val conn: URLConnection = mock()
      whenever(urlConnectionFactory.createConnection(url))
        .thenReturn(conn)
      whenever(conn.getInputStream())
        .thenReturn(null)

      val actual = fsStreamFactory.getUrl(url)

      assertThat(actual).isInstanceOf(NaiveUserAgent.DefaultHttpStream::class.java)
      assertThat(actual?.stream?.readAllBytes()).isEmpty()

      verify(urlConnectionFactory, times(1))
        .createConnection(url)
      verify(conn, times(1)).connect()

      verifyNoMoreInteractions(
        urlConnectionFactory,
        inlineAttachmentUrlValidator,
        documentStoreService,
        telemetryClient,
      )
    }
  }

  @Nested
  inner class GetUrlS3PdfRetrievalStrategy {

    private val fsStreamFactory = createSubjectAccessRequestFSStreamFactory(PdfUriRetrievalStrategy.S3)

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
        fsStreamFactory.getUrl(inlineAttachmentUrl)
      }

      assertThat(actual.cause).isEqualTo(expectedCause)
      assertThat(actual.resourceUri).isEqualTo("http://sar-inline-attachments/$documentKey")

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verify(inlineAttachmentUrlValidator).validateBelongsToSubjectAccessRequest(url, subjectAccessRequest)
      verifyNoMoreInteractions(
        urlConnectionFactory,
        inlineAttachmentUrlValidator,
        documentStoreService,
        telemetryClient,
      )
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
        fsStreamFactory.getUrl(inlineAttachmentUrl)
      }

      assertThat(actual.cause).isEqualTo(expectedCause)
      assertThat(actual.resourceUri).isEqualTo(inlineAttachmentUrl)

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verify(inlineAttachmentUrlValidator).validateBelongsToSubjectAccessRequest(url, subjectAccessRequest)
      verify(documentStoreService).getInlineAttachment(documentKey)
      verifyNoMoreInteractions(
        urlConnectionFactory,
        inlineAttachmentUrlValidator,
        documentStoreService,
        telemetryClient,
      )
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

      val actual = fsStreamFactory.getUrl(inlineAttachmentUrl)

      assertThat(actual).isEqualTo(expected)

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verify(inlineAttachmentUrlValidator).validateBelongsToSubjectAccessRequest(url, subjectAccessRequest)
      verify(documentStoreService).getInlineAttachment(documentKey)
      verifyNoMoreInteractions(
        urlConnectionFactory,
        inlineAttachmentUrlValidator,
        documentStoreService,
      )
    }

    @Test
    fun `Should use default method when url host is not sar-inline-attachments`() {
      val url = "http://localhost:9999/this-is-a-made-up-url"
      val conn: URLConnection = mock()
      val expectedBytes = "SAR attachment here".toByteArray()
      val expectedStream = ByteArrayInputStream(expectedBytes)

      whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(URI.create(url).toURL()))
        .thenReturn(false)
      whenever(urlConnectionFactory.createConnection(url))
        .thenReturn(conn)
      whenever(conn.getInputStream())
        .thenReturn(expectedStream)

      val actual = fsStreamFactory.getUrl(url)

      assertThat(actual).isInstanceOf(NaiveUserAgent.DefaultHttpStream::class.java)
      assertThat(actual?.stream?.readAllBytes()).isEqualTo(expectedBytes)

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(URI.create(url).toURL())
      verify(urlConnectionFactory, times(1))
        .createConnection(url)

      verify(conn, times(1)).connect()

      verifyNoMoreInteractions(
        urlConnectionFactory,
        inlineAttachmentUrlValidator,
        documentStoreService,
        telemetryClient,
      )
    }
  }
}
