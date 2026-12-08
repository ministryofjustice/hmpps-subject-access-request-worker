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
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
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

  private val lockProvider: LockProvider = mock()
  private val lock: SimpleLock = mock()

  private fun alertService(cooldown: Duration = Duration.ofMinutes(15)) = InternalServiceSlackAlertService(slack.baseUrl(), "test-token", listOf("HAAR_CHANNEL"), "sar-worker", "test", cooldown, lockProvider)

  private fun lockGranted() = Optional.of(lock)

  private fun lockHeldElsewhere() = Optional.empty<SimpleLock>()

  private fun stubSlack() = slack.stubFor(post(urlEqualTo("/chat.postMessage")).willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("""{"ok":true}""")))

  @Test
  fun `should pass configured values through to the shared Slack alert sender`() {
    val requestId = UUID.randomUUID()
    whenever(lockProvider.lock(any())).thenReturn(lockGranted())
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
    whenever(lockProvider.lock(any())).thenReturn(lockGranted())
    stubSlack()

    alertService()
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
  fun `should not send Document API alert when the lock is held within the cooldown`() {
    stubSlack()
    whenever(lockProvider.lock(any())).thenReturn(lockHeldElsewhere())

    alertService().sendDocumentApiCallFailedAlert("POST /documents/{id}", UUID.randomUUID())

    slack.verify(0, postRequestedFor(urlEqualTo("/chat.postMessage")))
  }

  @Test
  fun `should request a Document API lock held for the configured cooldown that differs per operation`() {
    stubSlack()
    whenever(lockProvider.lock(any())).thenReturn(lockGranted())
    val alerts = alertService(Duration.ofMinutes(15))

    alerts.sendDocumentApiCallFailedAlert("POST /documents/{id}", UUID.randomUUID())
    alerts.sendDocumentApiCallFailedAlert("POST /documents/{id}", UUID.randomUUID())
    alerts.sendDocumentApiCallFailedAlert("GET /documents/{id}", UUID.randomUUID())

    val configs = argumentCaptor<LockConfiguration>().also { verify(lockProvider, times(3)).lock(it.capture()) }.allValues
    assertThat(configs).allSatisfy {
      assertThat(it.lockAtMostFor).isEqualTo(Duration.ofMinutes(15))
      assertThat(it.lockAtLeastFor).isEqualTo(Duration.ofMinutes(15))
    }
    assertThat(configs.map { it.name }.distinct()).hasSize(2)
  }

  @Test
  fun `should not use a lock for Document API alerts when the cooldown is zero`() {
    stubSlack()

    alertService(Duration.ZERO).sendDocumentApiCallFailedAlert("POST /documents/{id}", null)

    slack.verify(1, postRequestedFor(urlEqualTo("/chat.postMessage")))
    verifyNoInteractions(lockProvider)
  }

  @Test
  fun `should still send Document API alert when the lock cannot be acquired`() {
    stubSlack()
    whenever(lockProvider.lock(any())).thenThrow(IllegalStateException("database unavailable"))

    alertService().sendDocumentApiCallFailedAlert("POST /documents/{id}", null)

    slack.verify(1, postRequestedFor(urlEqualTo("/chat.postMessage")))
  }

  @Test
  fun `should not send the alert when the lock is held within the cooldown`() {
    stubSlack()
    whenever(lockProvider.lock(any())).thenReturn(lockHeldElsewhere())

    alertService().sendServiceCallFailedAlert("SAR HTML renderer", "render", UUID.randomUUID(), "test-service")

    slack.verify(0, postRequestedFor(urlEqualTo("/chat.postMessage")))
  }

  @Test
  fun `should request a lock held for the configured cooldown`() {
    stubSlack()
    whenever(lockProvider.lock(any())).thenReturn(lockGranted())

    alertService(Duration.ofMinutes(15)).sendServiceCallFailedAlert("SAR HTML renderer", "render", null, "test-service")

    val config = argumentCaptor<LockConfiguration>().also { verify(lockProvider).lock(it.capture()) }.firstValue
    assertThat(config.lockAtMostFor).isEqualTo(Duration.ofMinutes(15))
    assertThat(config.lockAtLeastFor).isEqualTo(Duration.ofMinutes(15))
    assertThat(config.name).hasSizeLessThanOrEqualTo(64)
  }

  @Test
  fun `should request different locks for different destinations operations and services`() {
    stubSlack()
    whenever(lockProvider.lock(any())).thenReturn(lockGranted())
    val alerts = alertService()

    alerts.sendServiceCallFailedAlert("SAR HTML renderer", "render", null, "test-service")
    alerts.sendServiceCallFailedAlert("SAR HTML renderer", "render", null, "test-service")
    alerts.sendServiceCallFailedAlert("SAR HTML renderer", "render", null, "other-service")
    alerts.sendServiceCallFailedAlert("SAR HTML renderer", "summary", null, "test-service")
    alerts.sendServiceCallFailedAlert("Document API", "render", null, "test-service")
    alerts.sendServiceCallFailedAlert("Document API", "render", null, null)

    val names = argumentCaptor<LockConfiguration>().also { verify(lockProvider, times(6)).lock(it.capture()) }.allValues.map { it.name }
    assertThat(names.distinct()).hasSize(5)
    assertThat(names[0]).isEqualTo(names[1])
  }

  @Test
  fun `should not use a lock when the cooldown is zero`() {
    stubSlack()
    val alerts = alertService(Duration.ZERO)

    alerts.sendServiceCallFailedAlert("SAR HTML renderer", "render", null, "test-service")
    alerts.sendServiceCallFailedAlert("SAR HTML renderer", "render", null, "test-service")

    slack.verify(2, postRequestedFor(urlEqualTo("/chat.postMessage")))
    verifyNoInteractions(lockProvider)
  }

  @Test
  fun `should still send the alert when the lock cannot be acquired`() {
    stubSlack()
    whenever(lockProvider.lock(any())).thenThrow(IllegalStateException("database unavailable"))

    alertService().sendServiceCallFailedAlert("SAR HTML renderer", "render", null, "test-service")

    slack.verify(1, postRequestedFor(urlEqualTo("/chat.postMessage")))
  }

  @Test
  fun `should send PDF too large alert`() {
    val requestId = UUID.randomUUID()
    slack.stubFor(post(urlEqualTo("/chat.postMessage")).willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("""{"ok":true}""")))

    alertService(Duration.ZERO)
      .sendPdfTooLargeAlert(requestId, "60MB", "50MB")

    slack.verify(
      1,
      postRequestedFor(urlEqualTo("/chat.postMessage"))
        .withRequestBody(matchingJsonPath("$.blocks[0].text.text", equalTo("Subject Access Request: PDF Too Large :warning:")))
        .withRequestBody(matchingJsonPath("$.blocks[1].text.text", equalTo("*Generated PDF exceeded the size threshold:* 60MB (threshold 50MB)"))),
    )
  }

  @Test
  fun `should send PDF generation too slow alert`() {
    val requestId = UUID.randomUUID()
    slack.stubFor(post(urlEqualTo("/chat.postMessage")).willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("""{"ok":true}""")))

    alertService(Duration.ZERO)
      .sendPdfGenerationTooSlowAlert(requestId, "PT20M", "PT15M")

    slack.verify(
      1,
      postRequestedFor(urlEqualTo("/chat.postMessage"))
        .withRequestBody(matchingJsonPath("$.blocks[0].text.text", equalTo("Subject Access Request: PDF Generation Too Slow :warning:")))
        .withRequestBody(matchingJsonPath("$.blocks[1].text.text", equalTo("*PDF generation exceeded the time threshold:* PT20M (threshold PT15M)"))),
    )
  }

  @Test
  fun `should send PDF too many objects alert`() {
    stubSlack()

    alertService(Duration.ZERO)
      .sendPdfTooManyObjectsAlert(UUID.randomUUID(), 12000, 10000)

    slack.verify(
      1,
      postRequestedFor(urlEqualTo("/chat.postMessage"))
        .withRequestBody(matchingJsonPath("$.blocks[0].text.text", equalTo("Subject Access Request: PDF Has Too Many Objects :warning:")))
        .withRequestBody(matchingJsonPath("$.blocks[1].text.text", equalTo("*Generated PDF exceeded the object count threshold:* 12000 (threshold 10000)"))),
    )
  }
}
