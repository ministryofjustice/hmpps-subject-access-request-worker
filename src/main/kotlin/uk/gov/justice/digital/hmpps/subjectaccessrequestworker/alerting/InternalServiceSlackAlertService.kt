package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.alerting

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import uk.gov.justice.digital.hmpps.subjectaccessrequest.alerting.InternalServiceSlackAlertSender
import java.time.Duration
import java.util.UUID

@Service
class InternalServiceSlackAlertService(
  @Value("\${slack.api-url}") apiUrl: String,
  @Value("\${slack.bot.auth}") token: String,
  @Value("\${slack.bot.dev-help-channel-id}") channelIds: List<String>,
  @Value("\${spring.application.name}") private val applicationName: String,
  @Value("\${slack.environment}") private val environment: String,
  @Value("\${slack.bot.notification-cooldown.service-call-failed}") private val cooldown: Duration,
) {
  private val sender = InternalServiceSlackAlertSender(apiUrl, token, channelIds, applicationName, environment)

  // Per instance, so each pod may send one alert per cooldown period.
  private val recentAlerts: Cache<String, Boolean> = Caffeine.newBuilder()
    .expireAfterWrite(cooldown.coerceAtLeast(Duration.ofMillis(1)))
    .build()

  /**
   * Alerts are limited to one per destination, operation and service per cooldown period so an outage affecting many
   * requests does not flood the channel. A zero cooldown disables the limit.
   */
  fun sendServiceCallFailedAlert(destination: String, operation: String, requestId: UUID?, serviceName: String?) {
    if (!shouldSend(destination, operation, serviceName)) {
      log.info(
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

  fun sendDocumentApiCallFailedAlert(operation: String, requestId: UUID?) {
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
    return recentAlerts.asMap().putIfAbsent("$destination|$operation|${serviceName.orEmpty()}", true) == null
  }

  private companion object {
    private val log = LoggerFactory.getLogger(InternalServiceSlackAlertService::class.java)
  }
}
