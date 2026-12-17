package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.itext

import com.itextpdf.styledxmlparser.resolver.resource.IResourceRetriever
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoMoreInteractions
import org.mockito.kotlin.whenever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.SubjectAccessRequestPdfResolveResourceException
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URI

class DefaultSubjectAccessRequestResourceRetrieverTest {

  private val subjectAccessRequest: SubjectAccessRequest = mock()
  private val delegate: IResourceRetriever = mock()

  private val url = URI.create("http://localhost:4321/nope-no-exist").toURL()
  private val resourceRetriever = DefaultSubjectAccessRequestResourceRetriever(subjectAccessRequest, delegate)

  @Test
  fun `should return input stream from delete`() {
    val expectedBytes = "Hello World".toByteArray()
    val expected = ByteArrayInputStream(expectedBytes)
    whenever(delegate.getInputStreamByUrl(url))
      .thenReturn(expected)

    val actual = resourceRetriever.getInputStreamByUrl(url)

    assertThat(actual).isNotNull
    assertThat(actual!!.use { it.readAllBytes() }).isEqualTo(expectedBytes)
    assertThat(resourceRetriever.getErrors()).isEmpty()

    verify(delegate, times(1)).getInputStreamByUrl(url)
    verifyNoMoreInteractions(delegate)
  }

  @Test
  fun `should capture error thrown by getInputStreamByUrl`() {
    whenever(delegate.getInputStreamByUrl(url))
      .thenThrow(IOException::class.java)

    val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
      resourceRetriever.getInputStreamByUrl(url)
    }

    assertThat(actual.cause).isInstanceOf(IOException::class.java)
    assertThat(actual.resourceUri).isEqualTo("http://localhost:4321/nope-no-exist")

    assertThat(resourceRetriever.getErrors()).hasSize(1)
    assertThat(resourceRetriever.getErrors().first().cause).isInstanceOf(IOException::class.java)
    assertThat(resourceRetriever.getErrors().first().resourceUri).isEqualTo("http://localhost:4321/nope-no-exist")
    assertThat(resourceRetriever.getErrors().first().subjectAccessRequest).isEqualTo(subjectAccessRequest)

    verify(delegate, times(1)).getInputStreamByUrl(url)
    verifyNoMoreInteractions(delegate)
  }

  @Test
  fun `should capture error thrown by getByteArrayByUrl`() {
    whenever(delegate.getByteArrayByUrl(url))
      .thenThrow(IOException::class.java)

    val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
      resourceRetriever.getByteArrayByUrl(url)
    }

    assertThat(actual.cause).isInstanceOf(IOException::class.java)
    assertThat(actual.resourceUri).isEqualTo("http://localhost:4321/nope-no-exist")

    assertThat(resourceRetriever.getErrors()).hasSize(1)
    assertThat(resourceRetriever.getErrors().first().cause).isInstanceOf(IOException::class.java)
    assertThat(resourceRetriever.getErrors().first().resourceUri).isEqualTo("http://localhost:4321/nope-no-exist")
    assertThat(resourceRetriever.getErrors().first().subjectAccessRequest).isEqualTo(subjectAccessRequest)

    verify(delegate, times(1)).getByteArrayByUrl(url)
    verifyNoMoreInteractions(delegate)
  }
}
