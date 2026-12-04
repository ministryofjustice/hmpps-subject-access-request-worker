package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.client

import com.fasterxml.jackson.annotation.JsonFormat
import org.slf4j.LoggerFactory
import org.springframework.http.ResponseEntity
import org.springframework.security.oauth2.client.ClientAuthorizationException
import org.springframework.stereotype.Service
import org.springframework.web.reactive.function.client.WebClient
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.alerting.InternalServiceSlackAlertService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent.ACQUIRE_AUTH_TOKEN
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent.HTML_RENDERER_REQUEST
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.FatalSubjectAccessRequestException
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.SubjectAccessRequestException
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.errorcode.ErrorCode.Companion.HTML_RENDERER_AUTH_ERROR
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.errorcode.ErrorCode.Companion.HTML_RENDERER_NON_RETRYABLE_ERROR
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.errorcode.ErrorCode.Companion.HTML_RENDERER_RETRY_EXHAUSTED
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.errorcode.ErrorCodePrefix
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.ServiceConfiguration
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.utils.WebClientRetriesSpec
import java.time.LocalDate
import java.util.UUID

@Service
class HtmlRendererApiClient(
  private val sarHtmlRendererApiWebClient: WebClient,
  private val webClientRetriesSpec: WebClientRetriesSpec,
  private val internalServiceSlackAlertService: InternalServiceSlackAlertService,
) {

  private companion object {
    private val log = LoggerFactory.getLogger(this::class.java)

    // Heuristic: these generic renderer codes usually mean the renderer already alerted via the API, but that is not guaranteed.
    private val RENDERER_REPORTED_ERROR_CODES = setOf(HTML_RENDERER_RETRY_EXHAUSTED, HTML_RENDERER_NON_RETRYABLE_ERROR)
  }

  fun submitRenderRequest(
    subjectAccessRequest: SubjectAccessRequest,
    serviceConfiguration: ServiceConfiguration,
  ): HtmlRenderResponse = try {
    sarHtmlRendererApiWebClient.post()
      .uri("/subject-access-request/render")
      .bodyValue(
        HtmlRenderRequest(
          subjectAccessRequest,
          serviceConfiguration.id,
        ),
      )
      .retrieve()
      .onStatus(
        webClientRetriesSpec.is4xxStatus(),
        webClientRetriesSpec.throw4xxStatusFatalError(
          subjectAccessRequest = subjectAccessRequest,
          event = HTML_RENDERER_REQUEST,
          errorCodePrefix = ErrorCodePrefix.SAR_HTML_RENDERER,
          params = mapOf(
            "serviceName" to serviceConfiguration.serviceName,
            "serviceUrl" to serviceConfiguration.url,
          ),
        ),
      )
      .bodyToMono(HtmlRenderResponse::class.java)
      .retryWhen(
        webClientRetriesSpec.retryHtmlRenderer5xxAndClientRequestErrors(
          subjectAccessRequest,
          serviceConfiguration,
        ),
      )
      .block()!!
  } catch (ex: Exception) {
    if (isReportedByRenderer(ex)) {
      log.debug(
        "not alerting dev channel, renderer has reported the upstream service failure: requestId={}, serviceName={}",
        subjectAccessRequest.id,
        serviceConfiguration.serviceName,
      )
    } else {
      internalServiceSlackAlertService.sendServiceCallFailedAlert(
        destination = "SAR HTML renderer",
        operation = "POST /subject-access-request/render",
        requestId = subjectAccessRequest.id,
        serviceName = serviceConfiguration.serviceName,
      )
    }
    if (ex is ClientAuthorizationException) {
      throw FatalSubjectAccessRequestException(
        message = "sarHtmlRendererApiClient error authorization exception",
        cause = ex,
        event = ACQUIRE_AUTH_TOKEN,
        errorCode = HTML_RENDERER_AUTH_ERROR,
        params = mapOf(
          "cause" to ex.cause?.message,
        ),
      )
    }
    throw ex
  }

  /**
   * The renderer notifies the SAR API of failures calling upstream services, and the SAR API alerts the owning team,
   * so a dev channel alert would duplicate it.
   */
  private fun isReportedByRenderer(ex: Exception) = ex is SubjectAccessRequestException &&
    ex.errorCode in RENDERER_REPORTED_ERROR_CODES

  fun getServiceSummary(
    subjectDataHeldRequest: SubjectDataHeldRequest,
  ): ResponseEntity<SubjectDataHeldResponse>? = try {
    sarHtmlRendererApiWebClient
      .post()
      .uri("/subject-access-request/subject-data-held-summary")
      .bodyValue(subjectDataHeldRequest)
      .retrieve()
      .toEntity(SubjectDataHeldResponse::class.java)
      .block()
  } catch (ex: Exception) {
    internalServiceSlackAlertService.sendServiceCallFailedAlert(
      destination = "SAR HTML renderer",
      operation = "POST /subject-access-request/subject-data-held-summary",
      requestId = null,
      serviceName = subjectDataHeldRequest.serviceName,
    )
    throw ex
  }

  data class SubjectDataHeldRequest(
    val nomisId: String? = null,
    val ndeliusId: String? = null,
    @param:JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
    val dateFrom: LocalDate? = null,
    @param:JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
    val dateTo: LocalDate? = null,
    val serviceName: String? = null,
    val serviceUrl: String? = null,
  ) {
    constructor() : this("", "", null, null, null)
  }

  data class SubjectDataHeldResponse(
    val nomisId: String?,
    val ndeliusId: String?,
    val dataHeld: Boolean,
    val serviceName: String?,
  )

  data class HtmlRenderRequest(
    val id: UUID,
    val nomisId: String?,
    val ndeliusId: String?,
    @param:JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
    val dateFrom: LocalDate?,
    @param:JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
    val dateTo: LocalDate?,
    val sarCaseReferenceNumber: String?,
    val serviceConfigurationId: UUID,
  ) {
    constructor(subjectAccessRequest: SubjectAccessRequest, serviceConfigurationId: UUID) : this(
      id = subjectAccessRequest.id,
      nomisId = subjectAccessRequest.nomisId,
      ndeliusId = subjectAccessRequest.ndeliusCaseReferenceId,
      dateFrom = subjectAccessRequest.dateFrom,
      dateTo = subjectAccessRequest.dateTo,
      sarCaseReferenceNumber = subjectAccessRequest.sarCaseReferenceNumber,
      serviceConfigurationId = serviceConfigurationId,
    )
  }

  data class HtmlRenderResponse(val documentKey: String?, val templateVersion: String?)
}
