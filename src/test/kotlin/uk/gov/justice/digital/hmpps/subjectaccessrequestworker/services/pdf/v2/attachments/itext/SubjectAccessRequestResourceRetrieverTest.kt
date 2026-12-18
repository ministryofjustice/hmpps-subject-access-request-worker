package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.itext

import com.itextpdf.styledxmlparser.resolver.resource.IResourceRetriever
import com.microsoft.applicationinsights.TelemetryClient
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.argThat
import org.mockito.kotlin.eq
import org.mockito.kotlin.isNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoMoreInteractions
import org.mockito.kotlin.whenever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.config.PdfUriRetrievalStrategy
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent.RESOLVE_INLINE_ATTACHMENT
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.InlineAttachmentUrlValidator
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.SubjectAccessRequestPdfResolveResourceException
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URI
import java.util.UUID

class SubjectAccessRequestResourceRetrieverTest {

  private val documentStoreService: DocumentStoreService = mock()
  private val subjectAccessRequest: SubjectAccessRequest = mock()
  private val inlineAttachmentUrlValidator: InlineAttachmentUrlValidator = mock()
  private val telemetryClient: TelemetryClient = mock()
  private val proxy: IResourceRetriever = mock()

  private val url = URI.create("http://localhost:4321/nope-no-exist").toURL()

  private fun getSarResourceRetriever(
    pdfUriRetrievalStrategy: PdfUriRetrievalStrategy,
  ): SubjectAccessRequestResourceRetriever = SubjectAccessRequestResourceRetriever(
    proxy,
    subjectAccessRequest,
    documentStoreService,
    inlineAttachmentUrlValidator,
    pdfUriRetrievalStrategy,
    telemetryClient,
  )

  @Nested
  inner class GetByteArrayByUrlDefaultPdfUriRetrievalStrategy {
    private val resourceRetriever = getSarResourceRetriever(PdfUriRetrievalStrategy.DEFAULT)

    @Test
    fun `should return byte array from proxy`() {
      val expected = "Hello World".toByteArray()
      whenever(proxy.getByteArrayByUrl(url))
        .thenReturn(expected)

      val actual = resourceRetriever.getByteArrayByUrl(url)

      assertThat(actual).isNotNull
      assertThat(actual).isEqualTo(expected)
      assertThat(resourceRetriever.getErrors()).isEmpty()

      verify(proxy, times(1)).getByteArrayByUrl(url)
      verifyNoMoreInteractions(proxy, documentStoreService, inlineAttachmentUrlValidator, telemetryClient)
    }

    @Test
    fun `should capture exception thrown by proxy`() {
      val expectedCause = IOException("Some error")
      whenever(proxy.getByteArrayByUrl(url))
        .thenThrow(expectedCause)

      val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
        resourceRetriever.getByteArrayByUrl(url)
      }

      assertThat(actual.cause).isInstanceOf(IOException::class.java)
      assertThat(actual.resourceUri).isEqualTo(url.toString())

      assertThat(resourceRetriever.getErrors()).hasSize(1)
      assertThat(resourceRetriever.getErrors().first().cause).isEqualTo(expectedCause)
      assertThat(resourceRetriever.getErrors().first().resourceUri).isEqualTo(url.toString())
      assertThat(resourceRetriever.getErrors().first().subjectAccessRequest).isEqualTo(subjectAccessRequest)

      verify(proxy, times(1)).getByteArrayByUrl(url)
      verifyNoMoreInteractions(proxy, documentStoreService, inlineAttachmentUrlValidator, telemetryClient)
    }
  }

  @Nested
  inner class GetInputStreamByUrlDefaultPdfUriRetrievalStrategy {
    private val resourceRetriever = getSarResourceRetriever(PdfUriRetrievalStrategy.DEFAULT)

    @Test
    fun `should return byte array from proxy`() {
      val expected = "Hello World".toByteArray()

      whenever(proxy.getByteArrayByUrl(url))
        .thenReturn(expected)

      val actual = resourceRetriever.getInputStreamByUrl(url)

      assertThat(actual).isNotNull
      assertThat(actual.use { it!!.readAllBytes() }).isEqualTo(expected)
      assertThat(resourceRetriever.getErrors()).isEmpty()

      verify(proxy, times(1)).getByteArrayByUrl(url)
      verifyNoMoreInteractions(proxy, documentStoreService, inlineAttachmentUrlValidator, telemetryClient)
    }

    @Test
    fun `should capture exception thrown by proxy`() {
      val expectedCause = IOException("Some error")
      whenever(proxy.getByteArrayByUrl(url))
        .thenThrow(expectedCause)

      val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
        resourceRetriever.getInputStreamByUrl(url)
      }

      assertThat(actual.cause).isInstanceOf(IOException::class.java)
      assertThat(actual.resourceUri).isEqualTo(url.toString())

      assertThat(resourceRetriever.getErrors()).hasSize(1)
      assertThat(resourceRetriever.getErrors().first().cause).isEqualTo(expectedCause)
      assertThat(resourceRetriever.getErrors().first().resourceUri).isEqualTo(url.toString())
      assertThat(resourceRetriever.getErrors().first().subjectAccessRequest).isEqualTo(subjectAccessRequest)

      verify(proxy, times(1)).getByteArrayByUrl(url)
      verifyNoMoreInteractions(proxy, documentStoreService, inlineAttachmentUrlValidator, telemetryClient)
    }
  }

  @Nested
  inner class GetByteArrayByUrlS3PdfUriRetrievalStrategy {

    private val resourceRetriever = getSarResourceRetriever(PdfUriRetrievalStrategy.S3)
    private val documentKey = "${UUID.randomUUID()}/wiremock-test-service/image1234.jpg"
    private val url = URI("http://sar-inline-attachments/$documentKey").toURL()

    @Test
    fun `should retrieve resource from document store when url with sar inline attachment host`() = runTest {
      val expectedBytes = ByteArrayInputStream("Hello world!".toByteArray())

      whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
        .thenReturn(true)

      whenever(documentStoreService.getInlineAttachment(documentKey))
        .thenReturn(expectedBytes)

      val actual = resourceRetriever.getByteArrayByUrl(url)

      assertThat(actual).isNotNull
      assertThat(actual).isEqualTo("Hello world!".toByteArray())

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verify(inlineAttachmentUrlValidator).validateBelongsToSubjectAccessRequest(url, subjectAccessRequest)
      verify(documentStoreService, times(1)).getInlineAttachment(documentKey)
      verify(telemetryClient).trackEvent(
        eq(RESOLVE_INLINE_ATTACHMENT.name),
        argThat<Map<String, String>> { this["documentKey"] == documentKey && this["sizeBytes"] == "12" },
        isNull(),
      )
      verifyNoMoreInteractions(proxy, documentStoreService, inlineAttachmentUrlValidator, telemetryClient)
    }

    @Test
    fun `should capture exception thrown by document store`() = runTest {
      val expectedCause = RuntimeException("Some error")

      whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
        .thenReturn(true)
      whenever(documentStoreService.getInlineAttachment(documentKey))
        .thenThrow(expectedCause)

      val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
        resourceRetriever.getByteArrayByUrl(url)
      }

      assertThat(actual.cause).isInstanceOf(RuntimeException::class.java)
      assertThat(actual.resourceUri).isEqualTo(url.toString())

      assertThat(resourceRetriever.getErrors()).hasSize(1)
      assertThat(resourceRetriever.getErrors().first().cause).isEqualTo(expectedCause)
      assertThat(resourceRetriever.getErrors().first().resourceUri).isEqualTo(url.toString())
      assertThat(resourceRetriever.getErrors().first().subjectAccessRequest).isEqualTo(subjectAccessRequest)

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verify(inlineAttachmentUrlValidator).validateBelongsToSubjectAccessRequest(url, subjectAccessRequest)
      verify(documentStoreService, times(1)).getInlineAttachment(documentKey)

      verifyNoMoreInteractions(proxy, documentStoreService, inlineAttachmentUrlValidator, telemetryClient)
    }

    @Test
    fun `should retrieve resource from proxy when url is not sar inline attachment host`() {
      val url = URI("http://some-hmpps-service/$documentKey").toURL()
      val expected = "Hello world!".toByteArray()

      whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
        .thenReturn(false)

      whenever(proxy.getByteArrayByUrl(url))
        .thenReturn(expected)

      val actual = resourceRetriever.getByteArrayByUrl(url)

      assertThat(actual).isNotNull
      assertThat(actual).isEqualTo("Hello world!".toByteArray())

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verify(proxy, times(1)).getByteArrayByUrl(url)
      verifyNoMoreInteractions(proxy, documentStoreService, inlineAttachmentUrlValidator, telemetryClient)
    }

    @Test
    fun `should capture exception thrown by proxy`() {
      val url = URI("http://some-hmpps-service/$documentKey").toURL()
      val expectedCause = RuntimeException("Some error")

      whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
        .thenReturn(false)
      whenever(proxy.getByteArrayByUrl(url))
        .thenThrow(expectedCause)

      val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
        resourceRetriever.getByteArrayByUrl(url)
      }

      assertThat(actual.cause).isInstanceOf(RuntimeException::class.java)
      assertThat(actual.resourceUri).isEqualTo(url.toString())

      assertThat(resourceRetriever.getErrors()).hasSize(1)
      assertThat(resourceRetriever.getErrors().first().cause).isEqualTo(expectedCause)
      assertThat(resourceRetriever.getErrors().first().resourceUri).isEqualTo(url.toString())
      assertThat(resourceRetriever.getErrors().first().subjectAccessRequest).isEqualTo(subjectAccessRequest)

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verify(proxy, times(1)).getByteArrayByUrl(url)

      verifyNoMoreInteractions(proxy, documentStoreService, inlineAttachmentUrlValidator, telemetryClient)
    }
  }

  @Nested
  inner class GetInputStreamByUrlS3PdfUriRetrievalStrategy {

    private val resourceRetriever = getSarResourceRetriever(PdfUriRetrievalStrategy.S3)
    private val documentKey = "${UUID.randomUUID()}/wiremock-test-service/image1234.jpg"
    private val url = URI("http://sar-inline-attachments/$documentKey").toURL()

    @Test
    fun `should retrieve resource from document store when url with sar inline attachment host`() = runTest {
      val expectedBytes = ByteArrayInputStream("Hello world!".toByteArray())

      whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
        .thenReturn(true)

      whenever(documentStoreService.getInlineAttachment(documentKey))
        .thenReturn(expectedBytes)

      val actual = resourceRetriever.getInputStreamByUrl(url)

      assertThat(actual).isNotNull
      assertThat(actual.use { it!!.readAllBytes() }).isEqualTo("Hello world!".toByteArray())

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verify(inlineAttachmentUrlValidator).validateBelongsToSubjectAccessRequest(url, subjectAccessRequest)
      verify(documentStoreService, times(1)).getInlineAttachment(documentKey)
      verify(telemetryClient).trackEvent(
        eq(RESOLVE_INLINE_ATTACHMENT.name),
        argThat<Map<String, String>> { this["documentKey"] == documentKey && this["sizeBytes"] == "12" },
        isNull(),
      )
      verifyNoMoreInteractions(proxy, documentStoreService, inlineAttachmentUrlValidator, telemetryClient)
    }

    @Test
    fun `should capture exception thrown by document store`() = runTest {
      val expectedCause = RuntimeException("Some error")

      whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
        .thenReturn(true)
      whenever(documentStoreService.getInlineAttachment(documentKey))
        .thenThrow(expectedCause)

      val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
        resourceRetriever.getInputStreamByUrl(url)
      }

      assertThat(actual.cause).isInstanceOf(RuntimeException::class.java)
      assertThat(actual.resourceUri).isEqualTo(url.toString())

      assertThat(resourceRetriever.getErrors()).hasSize(1)
      assertThat(resourceRetriever.getErrors().first().cause).isEqualTo(expectedCause)
      assertThat(resourceRetriever.getErrors().first().resourceUri).isEqualTo(url.toString())
      assertThat(resourceRetriever.getErrors().first().subjectAccessRequest).isEqualTo(subjectAccessRequest)

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verify(inlineAttachmentUrlValidator).validateBelongsToSubjectAccessRequest(url, subjectAccessRequest)
      verify(documentStoreService, times(1)).getInlineAttachment(documentKey)

      verifyNoMoreInteractions(proxy, documentStoreService, inlineAttachmentUrlValidator, telemetryClient)
    }

    @Test
    fun `should retrieve resource from proxy when url is not sar inline attachment host`() {
      val url = URI("http://some-hmpps-service/$documentKey").toURL()
      val expected = "Hello world!".toByteArray()

      whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
        .thenReturn(false)

      whenever(proxy.getByteArrayByUrl(url))
        .thenReturn(expected)

      val actual = resourceRetriever.getInputStreamByUrl(url)

      assertThat(actual).isNotNull
      assertThat(actual.use { it!!.readAllBytes() }).isEqualTo("Hello world!".toByteArray())

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verify(proxy, times(1)).getByteArrayByUrl(url)
      verifyNoMoreInteractions(proxy, documentStoreService, inlineAttachmentUrlValidator, telemetryClient)
    }

    @Test
    fun `should capture exception thrown by proxy`() {
      val url = URI("http://some-hmpps-service/$documentKey").toURL()
      val expectedCause = RuntimeException("Some error")

      whenever(inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url))
        .thenReturn(false)
      whenever(proxy.getByteArrayByUrl(url))
        .thenThrow(expectedCause)

      val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
        resourceRetriever.getInputStreamByUrl(url)
      }

      assertThat(actual.cause).isInstanceOf(RuntimeException::class.java)
      assertThat(actual.resourceUri).isEqualTo(url.toString())

      assertThat(resourceRetriever.getErrors()).hasSize(1)
      assertThat(resourceRetriever.getErrors().first().cause).isEqualTo(expectedCause)
      assertThat(resourceRetriever.getErrors().first().resourceUri).isEqualTo(url.toString())
      assertThat(resourceRetriever.getErrors().first().subjectAccessRequest).isEqualTo(subjectAccessRequest)

      verify(inlineAttachmentUrlValidator).urlHasSarInlineAttachmentHost(url)
      verify(proxy, times(1)).getByteArrayByUrl(url)

      verifyNoMoreInteractions(proxy, documentStoreService, inlineAttachmentUrlValidator, telemetryClient)
    }
  }
}
