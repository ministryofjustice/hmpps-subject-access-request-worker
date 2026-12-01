package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.alerting

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import net.javacrumbs.shedlock.core.LockConfiguration
import net.javacrumbs.shedlock.core.LockProvider
import net.javacrumbs.shedlock.core.SimpleLock
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.Optional
import java.util.UUID

/**
 * Sender behaviour is tested in hmpps-subject-access-request-lib; this only verifies the adapter wiring.
 */
class InternalServiceSlackAlertServiceTest {
  private val slack = WireMockServer(options().dynamicPort())

  @BeforeEach
  fun start() {
    slack.start()
  }

  @AfterEach
  fun stop() {
    slack.stop()
  }

  // Locks are held until they expire, like the JDBC provider shared between pods.
  private class InMemoryLockProvider : LockProvider {
    private val held = mutableSetOf<String>()
    override fun lock(lockConfiguration: LockConfiguration): Optional<SimpleLock> = if (held.add(lockConfiguration.name)) {
      Optional.of(SimpleLock { })
    } else {
      Optional.empty()
    }
  }

  private fun alertService(
    cooldown: Duration = Duration.ofMinutes(15),
    lockProvider: LockProvider = InMemoryLockProvider(),
  ) = InternalServiceSlackAlertService(slack.baseUrl(), "test-token", listOf("HAAR_CHANNEL"), "sar-worker", "test", cooldown, lockProvider)

  private fun stubSlack() = slack.stubFor(post(urlEqualTo("/chat.postMessage")).willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("""{"ok":true}""")))

  @Test
  fun `should pass configured values through to the shared Slack alert sender`() {
    val requestId = UUID.randomUUID()
    slack.stubFor(post(urlEqualTo("/chat.postMessage")).willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("""{"ok":true}""")))

    alertService().sendServiceCallFailedAlert("SAR HTML renderer", "render", requestId, "test-service")

    slack.verify(
      1,
      postRequestedFor(urlEqualTo("/chat.postMessage"))
        .withHeader("Authorization", equalTo("Bearer test-token"))
        .withRequestBody(matchingJsonPath("$.channel", equalTo("HAAR_CHANNEL")))
        .withRequestBody(
          matchingJsonPath(
            "$.text",
            equalTo(
              "Subject Access Request: Internal Service Call Failed\nCall to SAR HTML renderer failed: render\nEnvironment: test\nSource: sar-worker\n" +
                "Destination: SAR HTML renderer\nOperation: render\nSAR ID: $requestId\nService: test-service\n" +
                "Please investigate the service logs.",
            ),
          ),
        ),
    )
  }

  @Test
  fun `should send Document API alert`() {
    val requestId = UUID.randomUUID()
    slack.stubFor(post(urlEqualTo("/chat.postMessage")).willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("""{"ok":true}""")))

    InternalServiceSlackAlertService(slack.baseUrl(), "test-token", listOf("HAAR_CHANNEL"), "sar-worker", "test")
      .sendDocumentApiCallFailedAlert("POST /documents/{id}", requestId)

    slack.verify(
      1,
      postRequestedFor(urlEqualTo("/chat.postMessage"))
        .withRequestBody(matchingJsonPath("$.channel", equalTo("HAAR_CHANNEL")))
        .withRequestBody(matchingJsonPath("$.blocks[0].text.text", equalTo("Subject Access Request: Document API Call Failed :warning:")))
        .withRequestBody(matchingJsonPath("$.blocks[1].text.text", equalTo("*Call to Document API failed:* POST /documents/{id}")))
        .withRequestBody(matchingJsonPath("$.blocks[1].fields[3].text", equalTo("*SAR ID*\n$requestId"))),
    )
  }

  @Test
  fun `should send only one alert for the same failure within the cooldown`() {
    stubSlack()
    val alerts = alertService()

    alerts.sendServiceCallFailedAlert("SAR HTML renderer", "render", UUID.randomUUID(), "test-service")
    alerts.sendServiceCallFailedAlert("SAR HTML renderer", "render", UUID.randomUUID(), "test-service")

    slack.verify(1, postRequestedFor(urlEqualTo("/chat.postMessage")))
  }

  @Test
  fun `should send separate alerts for different destinations operations and services`() {
    stubSlack()
    val alerts = alertService()

    alerts.sendServiceCallFailedAlert("SAR HTML renderer", "render", null, "test-service")
    alerts.sendServiceCallFailedAlert("SAR HTML renderer", "render", null, "other-service")
    alerts.sendServiceCallFailedAlert("SAR HTML renderer", "summary", null, "test-service")
    alerts.sendServiceCallFailedAlert("Document API", "render", null, "test-service")
    alerts.sendServiceCallFailedAlert("Document API", "render", null, null)

    slack.verify(5, postRequestedFor(urlEqualTo("/chat.postMessage")))
  }

  @Test
  fun `should not limit alerts when the cooldown is zero`() {
    stubSlack()
    val alerts = alertService(Duration.ZERO)

    alerts.sendServiceCallFailedAlert("SAR HTML renderer", "render", null, "test-service")
    alerts.sendServiceCallFailedAlert("SAR HTML renderer", "render", null, "test-service")

    slack.verify(2, postRequestedFor(urlEqualTo("/chat.postMessage")))
  }

  @Test
  fun `should share the cooldown between instances using the same lock provider`() {
    stubSlack()
    val lockProvider = InMemoryLockProvider()

    alertService(lockProvider = lockProvider).sendServiceCallFailedAlert("SAR HTML renderer", "render", null, "test-service")
    alertService(lockProvider = lockProvider).sendServiceCallFailedAlert("SAR HTML renderer", "render", null, "test-service")

    slack.verify(1, postRequestedFor(urlEqualTo("/chat.postMessage")))
  }

  @Test
  fun `should still send the alert when the lock cannot be acquired`() {
    stubSlack()
    val failingLockProvider = LockProvider { throw IllegalStateException("database unavailable") }

    alertService(lockProvider = failingLockProvider).sendServiceCallFailedAlert("SAR HTML renderer", "render", null, "test-service")

    slack.verify(1, postRequestedFor(urlEqualTo("/chat.postMessage")))
  }
}
