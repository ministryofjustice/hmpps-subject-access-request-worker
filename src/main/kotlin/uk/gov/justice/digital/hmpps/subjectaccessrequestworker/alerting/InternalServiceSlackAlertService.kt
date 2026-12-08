package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.alerting

import net.javacrumbs.shedlock.core.LockConfiguration
import net.javacrumbs.shedlock.core.LockProvider
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import uk.gov.justice.digital.hmpps.subjectaccessrequest.alerting.InternalServiceSlackAlertSender
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.UUID

@Service
class InternalServiceSlackAlertService(
  @Value("\${slack.api-url}") apiUrl: String,
  @Value("\${slack.bot.auth}") token: String,
  @Value("\${slack.bot.dev-help-channel-id}") channelIds: List<String>,
  @Value("\${spring.application.name}") private val applicationName: String,
  @Value("\${slack.environment}") private val environment: String,
  @Value("\${slack.bot.notification-cooldown.service-call-failed}") private val cooldown: Duration,
  private val lockProvider: LockProvider,
) {
  private val sender = InternalServiceSlackAlertSender(apiUrl, token, channelIds, applicationName, environment)

  /**
   * Alerts are limited to one per destination, operation and service per cooldown period, across all worker pods, so an
   * outage affecting many requests does not flood the channel. A zero cooldown disables the limit.
   */
  fun sendServiceCallFailedAlert(destination: String, operation: String, requestId: UUID?, serviceName: String?) {
    if (!shouldSend(destination, operation, serviceName)) {
      log.debug(
        "suppressing service call failed alert within cooldown {}: destination={}, operation={}, serviceName={}, requestId={}",
        cooldown,
        destination,
        operation,
        serviceName,
        requestId,
      )
      return
    }
    sender.sendServiceCallFailedAlert(destination, operation, requestId, serviceName)
  }

  /**
   * Limited to one per operation per cooldown period, across all worker pods, in the same way as
   * [sendServiceCallFailedAlert].
   */
  fun sendDocumentApiCallFailedAlert(operation: String, requestId: UUID?) {
    if (!shouldSend(DOCUMENT_API_DESTINATION, operation, null)) {
      log.debug(
        "suppressing document api call failed alert within cooldown {}: operation={}, requestId={}",
        cooldown,
        operation,
        requestId,
      )
      return
    }
    sender.sendAlert(
      title = "Subject Access Request: Document API Call Failed",
      icon = ":warning:",
      description = "*Call to Document API failed:* $operation",
      fields = listOfNotNull(
        "Operation" to operation,
        requestId?.let { "SAR ID" to it.toString() },
      ).toMap(),
      footer = "Please investigate the Document API and service logs.",
    )
  }

  private fun shouldSend(destination: String, operation: String, serviceName: String?): Boolean {
    if (cooldown.isZero || cooldown.isNegative) {
      return true
    }
    return try {
      // The lock is deliberately never released so it expires after the cooldown.
      lockProvider.lock(
        LockConfiguration(Instant.now(), lockName(destination, operation, serviceName), cooldown, cooldown),
      ).isPresent
    } catch (e: Exception) {
      log.warn("failed to acquire alert cooldown lock, sending alert anyway", e)
      true
    }
  }

  private fun lockName(destination: String, operation: String, serviceName: String?): String {
    val hash = MessageDigest.getInstance("SHA-256")
      .digest("$destination|$operation|${serviceName.orEmpty()}".toByteArray())
      .joinToString("") { "%02x".format(it) }
    return "$LOCK_NAME_PREFIX${hash.take(SHEDLOCK_NAME_MAX_LENGTH - LOCK_NAME_PREFIX.length)}"
  }

  private companion object {
    private const val LOCK_NAME_PREFIX = "worker-service-call-failed-"
    private const val SHEDLOCK_NAME_MAX_LENGTH = 64
    private const val DOCUMENT_API_DESTINATION = "Document API"
    private val log = LoggerFactory.getLogger(InternalServiceSlackAlertService::class.java)
  }

  fun sendPdfTooLargeAlert(requestId: UUID?, size: String, threshold: String) {
    sendPdfAlert(
      title = "Subject Access Request: PDF Too Large",
      description = "*Generated PDF exceeded the size threshold:* $size (threshold $threshold)",
      requestId = requestId,
      fields = mapOf("Size" to size, "Threshold" to threshold),
    )
  }

  fun sendPdfGenerationTooSlowAlert(requestId: UUID?, duration: String, threshold: String) {
    sendPdfAlert(
      title = "Subject Access Request: PDF Generation Too Slow",
      description = "*PDF generation exceeded the time threshold:* $duration (threshold $threshold)",
      requestId = requestId,
      fields = mapOf("Duration" to duration, "Threshold" to threshold),
    )
  }

  fun sendPdfTooManyObjectsAlert(requestId: UUID?, objectCount: Int, threshold: Int) {
    sendPdfAlert(
      title = "Subject Access Request: PDF Has Too Many Objects",
      description = "*Generated PDF exceeded the object count threshold:* $objectCount (threshold $threshold)",
      requestId = requestId,
      fields = mapOf("Object count" to objectCount.toString(), "Threshold" to threshold.toString()),
    )
  }

  private fun sendPdfAlert(title: String, description: String, requestId: UUID?, fields: Map<String, String>) {
    sender.sendAlert(
      title = title,
      icon = ":warning:",
      description = description,
      fields = listOfNotNull(requestId?.let { "SAR ID" to it.toString() }).toMap() + fields,
      footer = "Please check the PDF generation logs.",
    )
  }
}
