package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.itext

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.mock
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.SubjectAccessRequestPdfResolveResourceException
import java.net.ConnectException
import java.net.URI

class DefaultSubjectAccessRequestResourceRetrieverTest {

  private val subjectAccessRequest: SubjectAccessRequest = mock()
  private val resourceRetriever = DefaultSubjectAccessRequestResourceRetriever(subjectAccessRequest)

  @Test
  fun `should capture error`() {
    val actual = assertThrows<SubjectAccessRequestPdfResolveResourceException> {
      resourceRetriever.getInputStreamByUrl(URI.create("http://localhost:4321/nope-no-exist").toURL())
    }

    assertThat(actual.cause).isInstanceOf(ConnectException::class.java)
    assertThat(actual.resourceUri).isEqualTo("http://localhost:4321/nope-no-exist")

    assertThat(resourceRetriever.getErrors()).hasSize(1)
    assertThat(resourceRetriever.getErrors().first().cause).isInstanceOf(ConnectException::class.java)
    assertThat(resourceRetriever.getErrors().first().resourceUri).isEqualTo("http://localhost:4321/nope-no-exist")
    assertThat(resourceRetriever.getErrors().first().subjectAccessRequest).isEqualTo(subjectAccessRequest)
  }
}
