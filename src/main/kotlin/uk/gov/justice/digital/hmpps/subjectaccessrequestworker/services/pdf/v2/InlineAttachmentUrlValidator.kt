package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2

import org.springframework.stereotype.Service
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.SubjectAccessRequestException
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.errorcode.ErrorCode
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import java.net.URL

@Service
class InlineAttachmentUrlValidator {

  companion object {
    private const val SAR_INLINE_ATTACHMENTS_HOST = "sar-inline-attachments"
  }

  fun urlHasSarInlineAttachmentHost(url: URL?): Boolean = SAR_INLINE_ATTACHMENTS_HOST == url?.host

  fun validateBelongsToSubjectAccessRequest(
    url: URL,
    subjectAccessRequest: SubjectAccessRequest,
  ) {
    if (SAR_INLINE_ATTACHMENTS_HOST != url.host) {
      throw hostMismatchException(subjectAccessRequest, url)
    }

    val actualSarId = url.path.removePrefix("/")
      .split("/")
      .firstOrNull()

    if (actualSarId != subjectAccessRequest.id.toString()) {
      throw sarIdMismatchException(subjectAccessRequest, url)
    }
  }

  private fun hostMismatchException(
    subjectAccessRequest: SubjectAccessRequest,
    url: URL,
  ) = SubjectAccessRequestException(
    message = "inline attachment url unexpected host",
    subjectAccessRequest = subjectAccessRequest,
    event = ProcessingEvent.RESOLVE_INLINE_ATTACHMENT,
    errorCode = ErrorCode.INLINE_ATTACHMENT_URL_VALIDATION_ERROR,
    params = mapOf(
      "expectedHost" to SAR_INLINE_ATTACHMENTS_HOST,
      "actualHost" to url.host,
    ),
  )

  private fun sarIdMismatchException(
    subjectAccessRequest: SubjectAccessRequest,
    url: URL,
  ) = SubjectAccessRequestException(
    message = "inline attachment url references incorrect SAR ID",
    subjectAccessRequest = subjectAccessRequest,
    event = ProcessingEvent.RESOLVE_INLINE_ATTACHMENT,
    errorCode = ErrorCode.INLINE_ATTACHMENT_URL_VALIDATION_ERROR,
    params = mapOf(
      "expectedPathRoot" to "/${subjectAccessRequest.id}",
      "actualPath" to url.path,
    ),
  )
}
