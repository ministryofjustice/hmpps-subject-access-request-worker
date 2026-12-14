package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.openhtmltopdf

import com.openhtmltopdf.swing.NaiveUserAgent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.ArgumentMatchers.anyString
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.SubjectAccessRequestPdfResolveResourceException
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URLConnection

class DefaultSubjectAccessRequestHttpStreamFactoryTest {

  private val urlConnectionFactory: URLConnectionFactory = mock()
  private val subjectAccessRequest: SubjectAccessRequest = mock()
  private val factory = DefaultSubjectAccessRequestHttpStreamFactory(subjectAccessRequest, urlConnectionFactory)

  @Test
  fun `should throw SubjectAccessRequestPdfResolveResourceException`() {
    whenever(urlConnectionFactory.createConnection(anyString()))
      .thenThrow(IOException("URI connection failure"))

    val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
      factory.getUrl("http://localhost:9999/this-is-a-made-up-url")
    }

    assertThat(actual.cause).isInstanceOf(IOException::class.java)
    assertThat(actual.cause?.message).isEqualTo("URI connection failure")
    assertThat(actual.resourceUri).isEqualTo("http://localhost:9999/this-is-a-made-up-url")
    assertThat(actual.resourceUri).isEqualTo("http://localhost:9999/this-is-a-made-up-url")

    verify(urlConnectionFactory, times(1))
      .createConnection("http://localhost:9999/this-is-a-made-up-url")
  }

  @Test
  fun `should return HttpStream instance`() {
    val conn: URLConnection = mock()
    whenever(urlConnectionFactory.createConnection(anyString()))
      .thenReturn(conn)

    val expectedBytes = "SAR attachment here".toByteArray()
    val expectedStream = ByteArrayInputStream(expectedBytes)
    whenever(conn.getInputStream())
      .thenReturn(expectedStream)

    val actual = factory.getUrl("http://localhost:9999/this-is-a-made-up-url")

    assertThat(actual).isInstanceOf(NaiveUserAgent.DefaultHttpStream::class.java)
    assertThat(actual?.stream?.readAllBytes()).isEqualTo(expectedBytes)

    verify(urlConnectionFactory, times(1))
      .createConnection("http://localhost:9999/this-is-a-made-up-url")

    verify(conn, times(1)).connect()
  }
}
