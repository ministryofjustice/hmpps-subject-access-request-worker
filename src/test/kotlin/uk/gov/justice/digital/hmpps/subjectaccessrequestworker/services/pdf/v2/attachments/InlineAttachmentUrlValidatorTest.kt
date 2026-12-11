package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito.mock
import org.mockito.kotlin.whenever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.SubjectAccessRequestException
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.errorcode.ErrorCode
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import java.net.URI
import java.util.*

class InlineAttachmentUrlValidatorTest {

  private val subjectAccessRequest: SubjectAccessRequest = mock()
  private val validator = InlineAttachmentUrlValidator()
  private val sarId = UUID.randomUUID()

  @BeforeEach
  fun setup() {
    whenever(subjectAccessRequest.id).thenReturn(sarId)
  }

  @Nested
  inner class UrlHasSarInlineAttachmentHost {
    @Test
    fun `should return false when url is null`() {
      assertThat(validator.urlHasSarInlineAttachmentHost(null)).isFalse
    }

    @Test
    fun `should return false when url host is not sar inline-attachment`() {
      assertThat(
        validator.urlHasSarInlineAttachmentHost(
          URI.create("https://uk.gov.justice.digital/${UUID.randomUUID()}").toURL(),
        ),
      ).isFalse
    }

    @Test
    fun `should return true when url host is sar inline-attachment`() {
      assertThat(
        validator.urlHasSarInlineAttachmentHost(
          URI.create("https://sar-inline-attachments/${UUID.randomUUID()}").toURL(),
        ),
      ).isTrue
    }
  }

  @Nested
  inner class ValidateBelongsToSubjectAccessRequest {
    @Test
    fun `should throw exception if host is not sar inline-attachment`() {
      val actual = assertThrows<SubjectAccessRequestException> {
        validator.validateBelongsToSubjectAccessRequest(
          url = URI.create("https://uk.gov.justice.digital/${UUID.randomUUID()}").toURL(),
          subjectAccessRequest = subjectAccessRequest,
        )
      }

      assertThat(actual.message).startsWith("inline attachment url unexpected host")
      assertThat(actual.subjectAccessRequest).isEqualTo(subjectAccessRequest)
      assertThat(actual.event).isEqualTo(ProcessingEvent.RESOLVE_INLINE_ATTACHMENT)
      assertThat(actual.errorCode).isEqualTo(ErrorCode.INLINE_ATTACHMENT_URL_VALIDATION_ERROR)
      assertThat(actual.params).containsExactlyInAnyOrderEntriesOf(
        mapOf(
          "expectedHost" to "sar-inline-attachments",
          "actualHost" to "uk.gov.justice.digital",
        ),
      )
    }
  }

  @Test
  fun `should throw exception when url path does not start with the expected subject access request id`() {
    val incorrectUrl = URI.create("https://sar-inline-attachments/${UUID.randomUUID()}/test-service").toURL()
    val actual = assertThrows<SubjectAccessRequestException> {
      validator.validateBelongsToSubjectAccessRequest(incorrectUrl, subjectAccessRequest)
    }

    assertThat(actual.message).startsWith("inline attachment url references incorrect SAR ID")
    assertThat(actual.subjectAccessRequest).isEqualTo(subjectAccessRequest)
    assertThat(actual.event).isEqualTo(ProcessingEvent.RESOLVE_INLINE_ATTACHMENT)
    assertThat(actual.errorCode).isEqualTo(ErrorCode.INLINE_ATTACHMENT_URL_VALIDATION_ERROR)
    assertThat(actual.params).containsExactlyInAnyOrderEntriesOf(
      mapOf(
        "expectedPathRoot" to "/$sarId",
        "actualPath" to "${incorrectUrl.path}",
      ),
    )
  }

  @Test
  fun `should not throw exception when url contains expected path value`() {
    validator.validateBelongsToSubjectAccessRequest(
      url = URI.create("https://sar-inline-attachments/$sarId/test-service").toURL(),
      subjectAccessRequest = subjectAccessRequest,
    )
  }
}
