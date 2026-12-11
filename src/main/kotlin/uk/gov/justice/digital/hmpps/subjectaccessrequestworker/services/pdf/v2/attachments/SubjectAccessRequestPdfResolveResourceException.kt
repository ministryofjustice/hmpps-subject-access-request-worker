package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments

import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.SubjectAccessRequestException
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.errorcode.ErrorCode
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest

class SubjectAccessRequestPdfResolveResourceException(
  cause: Throwable?,
  val resourceUri: String?,
  subjectAccessRequest: SubjectAccessRequest? = null,
) : SubjectAccessRequestException(
  message = "pdf generation failed to resolve resource",
  cause = cause,
  subjectAccessRequest = subjectAccessRequest,
  params = mapOf("resourceUri" to resourceUri),
  event = ProcessingEvent.GENERATE_PDF,
  errorCode = ErrorCode.RESOLVE_INLINE_ATTACHMENT_ERROR,
)
