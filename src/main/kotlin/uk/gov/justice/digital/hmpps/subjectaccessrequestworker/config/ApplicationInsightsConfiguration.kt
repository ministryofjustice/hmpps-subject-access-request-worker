package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.config

import com.microsoft.applicationinsights.TelemetryClient
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.PdfRenderRequest

/**
 * TelemetryClient gets altered at runtime by the java agent and so is a no-op otherwise
 */
@Configuration
class ApplicationInsightsConfiguration {
  @Bean
  fun telemetryClient(): TelemetryClient = TelemetryClient()
}

const val UNKNOWN_PLACEHOLDER = "unknown"

fun SubjectAccessRequest.dateRangeProperties(): Array<Pair<String, String>> = arrayOf(
  "dateFrom" to (dateFrom?.toString() ?: UNKNOWN_PLACEHOLDER),
  "dateTo" to (dateTo?.toString() ?: UNKNOWN_PLACEHOLDER),
)

fun TelemetryClient.trackPdfSarEvent(
  event: ProcessingEvent,
  pdfRenderRequest: PdfRenderRequest,
  vararg kvpairs: Pair<String, String>,
) {
  this.trackSarEvent(event, pdfRenderRequest.subjectAccessRequest, *kvpairs)
}

fun TelemetryClient.trackSarEvent(
  event: ProcessingEvent,
  subjectAccessRequest: SubjectAccessRequest?,
  vararg kvpairs: Pair<String, String>,
) {
  this.trackSarEvent(event.name, subjectAccessRequest, *kvpairs)
}

fun TelemetryClient.trackSarEvent(
  event: String,
  subjectAccessRequest: SubjectAccessRequest?,
  vararg kvpairs: Pair<String, String>,
) {
  val id = subjectAccessRequest?.sarCaseReferenceNumber ?: UNKNOWN_PLACEHOLDER
  val contextId = subjectAccessRequest?.contextId.toString()

  this.trackEvent(
    event,
    mapOf(
      "sarId" to id,
      "UUID" to subjectAccessRequest?.id.toString(),
      "contextId" to contextId,
      *kvpairs,
    ),
    null,
  )
}

fun TelemetryClient.trackSarException(
  ex: Exception,
  subjectAccessRequest: SubjectAccessRequest?,
  vararg params: Pair<String, String>,
) {
  val id = subjectAccessRequest?.sarCaseReferenceNumber ?: UNKNOWN_PLACEHOLDER
  val contextId = subjectAccessRequest?.contextId.toString()

  this.trackException(
    ex,
    mapOf(
      "sarId" to id,
      "UUID" to subjectAccessRequest?.id.toString(),
      "contextId" to contextId,
      *params,
    ),
    null,
  )
}
