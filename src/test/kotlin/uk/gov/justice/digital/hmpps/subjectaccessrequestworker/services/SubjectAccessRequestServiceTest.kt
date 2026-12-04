package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.ArgumentCaptor
import org.mockito.Captor
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.firstValue
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoMoreInteractions
import org.mockito.kotlin.whenever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent.GENERATE_REPORT_RENDER_ALL_COMPLETED
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent.UPDATE_SAR_SERVICE_RENDER_STATUS
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.FatalSubjectAccessRequestException
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.SubjectAccessRequestException
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.errorcode.ErrorCode
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.errorcode.ErrorCode.Companion.INTERNAL_SERVER_ERROR
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.errorcode.ErrorCode.Companion.SERVICES_NOT_RENDERED
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.RenderStatus
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.RenderStatus.COMPLETE
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.RenderStatus.ERRORED
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.RenderStatus.SUSPENDED
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.RequestServiceDetail
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.ServiceCategory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.ServiceConfiguration
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.Status
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.TemplateVersion
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.repository.SubjectAccessRequestRepository
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.repository.TemplateVersionRepository
import java.util.*

@ExtendWith(MockitoExtension::class)
class SubjectAccessRequestServiceTest {

  private val subjectAccessRequestRepository: SubjectAccessRequestRepository = mock()
  private val templateVersionRepository: TemplateVersionRepository = mock()

  private val service = SubjectAccessRequestService(subjectAccessRequestRepository, templateVersionRepository, 30)

  @Captor
  private val sarCaptor: ArgumentCaptor<SubjectAccessRequest> = ArgumentCaptor.forClass(SubjectAccessRequest::class.java)

  private val serviceConfig = ServiceConfiguration(
    serviceName = "my-service",
    label = "My service",
    url = "http://url",
    enabled = true,
    templateMigrated = true,
    category = ServiceCategory.PRISON,
  )
  private val serviceConfigNotMigrated = ServiceConfiguration(
    serviceName = "my-service-two",
    label = "My service two",
    url = "http://url-two",
    enabled = true,
    templateMigrated = false,
    category = ServiceCategory.PRISON,
  )
  private val sar = SubjectAccessRequest(id = UUID.randomUUID())
  private val cancelledSar = SubjectAccessRequest(id = UUID.randomUUID(), status = Status.Cancelled)
  private val templateVersion = TemplateVersion(version = 1)

  @BeforeEach
  fun setup() {
    sar.services.clear()
    sar.services.addAll(
      listOf(
        RequestServiceDetail(
          subjectAccessRequest = sar,
          serviceConfiguration = serviceConfig,
          renderStatus = RenderStatus.PENDING,
        ),
        RequestServiceDetail(
          subjectAccessRequest = sar,
          serviceConfiguration = serviceConfigNotMigrated,
          renderStatus = RenderStatus.PENDING,
        ),
      ),
    )
  }

  @AfterEach
  fun afterEach() {
    verifyNoMoreInteractions(subjectAccessRequestRepository, templateVersionRepository)
  }

  @Nested
  inner class UpdateServiceStatusSuccess {

    @Test
    fun `should throw exception when update as success and request does not exist`() {
      whenever(subjectAccessRequestRepository.findById(sar.id)).thenReturn(Optional.empty())

      val exception = assertThrows<SubjectAccessRequestException> { service.updateServiceStatusSuccess(sar.id, serviceConfig.serviceName, "1") }

      verify(subjectAccessRequestRepository).findById(sar.id)
      assertThat(exception)
        .hasMessageStartingWith("Subject access request with id ${sar.id} not found")
        .returns(UPDATE_SAR_SERVICE_RENDER_STATUS, SubjectAccessRequestException::event)
        .returns(INTERNAL_SERVER_ERROR, SubjectAccessRequestException::errorCode)
    }

    @Test
    fun `should throw exception when update as success and service does not exist`() {
      whenever(subjectAccessRequestRepository.findById(sar.id)).thenReturn(Optional.of(sar))

      val exception = assertThrows<SubjectAccessRequestException> { service.updateServiceStatusSuccess(sar.id, "other-name", "1") }

      verify(subjectAccessRequestRepository).findById(sar.id)
      assertThat(exception)
        .hasMessageStartingWith("Subject access request service not found")
        .returns(UPDATE_SAR_SERVICE_RENDER_STATUS, SubjectAccessRequestException::event)
        .returns(INTERNAL_SERVER_ERROR, SubjectAccessRequestException::errorCode)
        .returns(sar, SubjectAccessRequestException::subjectAccessRequest)
        .returns(mapOf("service" to "other-name"), SubjectAccessRequestException::params)
    }

    @Test
    fun `should throw exception when update as success and template version does not exist`() {
      whenever(subjectAccessRequestRepository.findById(sar.id)).thenReturn(Optional.of(sar))

      val exception = assertThrows<SubjectAccessRequestException> { service.updateServiceStatusSuccess(sar.id, serviceConfig.serviceName, "2") }

      verify(subjectAccessRequestRepository).findById(sar.id)
      verify(templateVersionRepository).findByServiceConfigurationIdAndVersion(serviceConfig.id, 2)
      assertThat(exception)
        .hasMessageStartingWith("Could not find template version for service")
        .returns(UPDATE_SAR_SERVICE_RENDER_STATUS, SubjectAccessRequestException::event)
        .returns(INTERNAL_SERVER_ERROR, SubjectAccessRequestException::errorCode)
        .returns(sar, SubjectAccessRequestException::subjectAccessRequest)
        .returns(mapOf("version" to "2", "service" to "my-service"), SubjectAccessRequestException::params)
    }

    @Test
    fun `should update service status and template version`() {
      whenever(subjectAccessRequestRepository.findById(sar.id)).thenReturn(Optional.of(sar))
      whenever(templateVersionRepository.findByServiceConfigurationIdAndVersion(serviceConfig.id, 1)).thenReturn(
        templateVersion,
      )

      service.updateServiceStatusSuccess(sar.id, serviceConfig.serviceName, "1")

      verify(subjectAccessRequestRepository).findById(sar.id)
      verify(templateVersionRepository).findByServiceConfigurationIdAndVersion(serviceConfig.id, 1)
      verify(subjectAccessRequestRepository).save(sarCaptor.capture())
      assertThat(sarCaptor.firstValue.services[0])
        .returns(COMPLETE, RequestServiceDetail::renderStatus)
        .returns(templateVersion, RequestServiceDetail::templateVersion)
    }

    @Test
    fun `should update service status only when not migrated`() {
      whenever(subjectAccessRequestRepository.findById(sar.id)).thenReturn(Optional.of(sar))

      service.updateServiceStatusSuccess(sar.id, serviceConfigNotMigrated.serviceName, "1")

      verify(subjectAccessRequestRepository).findById(sar.id)
      verify(subjectAccessRequestRepository).save(sarCaptor.capture())
      assertThat(sarCaptor.firstValue.services[1])
        .returns(COMPLETE, RequestServiceDetail::renderStatus)
        .returns(null, RequestServiceDetail::templateVersion)
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = ["", "legacy"])
    fun `should update service status only when non numeric version`(version: String?) {
      whenever(subjectAccessRequestRepository.findById(sar.id)).thenReturn(Optional.of(sar))

      service.updateServiceStatusSuccess(sar.id, serviceConfig.serviceName, version)

      verify(subjectAccessRequestRepository).findById(sar.id)
      verify(subjectAccessRequestRepository).save(sarCaptor.capture())
      assertThat(sarCaptor.firstValue.services[0])
        .returns(COMPLETE, RequestServiceDetail::renderStatus)
        .returns(null, RequestServiceDetail::templateVersion)
    }
  }

  @Nested
  inner class UpdateServiceStatusFailure {

    @Test
    fun `should throw exception when update as failed and request does not exist`() {
      whenever(subjectAccessRequestRepository.findById(sar.id)).thenReturn(Optional.empty())

      val exception = assertThrows<SubjectAccessRequestException> { service.updateServiceStatusFailed(sar.id, serviceConfig.serviceName) }

      verify(subjectAccessRequestRepository).findById(sar.id)
      assertThat(exception)
        .hasMessageStartingWith("Subject access request with id ${sar.id} not found")
        .returns(UPDATE_SAR_SERVICE_RENDER_STATUS, SubjectAccessRequestException::event)
        .returns(INTERNAL_SERVER_ERROR, SubjectAccessRequestException::errorCode)
    }

    @Test
    fun `should throw exception when update as failed and service does not exist`() {
      whenever(subjectAccessRequestRepository.findById(sar.id)).thenReturn(Optional.of(sar))

      val exception = assertThrows<SubjectAccessRequestException> { service.updateServiceStatusFailed(sar.id, "other-name") }

      verify(subjectAccessRequestRepository).findById(sar.id)
      assertThat(exception)
        .hasMessageStartingWith("Subject access request service not found")
        .returns(UPDATE_SAR_SERVICE_RENDER_STATUS, SubjectAccessRequestException::event)
        .returns(INTERNAL_SERVER_ERROR, SubjectAccessRequestException::errorCode)
        .returns(sar, SubjectAccessRequestException::subjectAccessRequest)
        .returns(mapOf("service" to "other-name"), SubjectAccessRequestException::params)
    }

    @Test
    fun `should update service status only when failed`() {
      whenever(subjectAccessRequestRepository.findById(sar.id)).thenReturn(Optional.of(sar))
      whenever(templateVersionRepository.findByServiceConfigurationIdAndVersion(serviceConfig.id, 1)).thenReturn(
        templateVersion,
      )

      service.updateServiceStatusFailed(sar.id, serviceConfig.serviceName)

      verify(subjectAccessRequestRepository).findById(sar.id)
      verify(subjectAccessRequestRepository).save(sarCaptor.capture())
      assertThat(sarCaptor.firstValue.services[0])
        .returns(ERRORED, RequestServiceDetail::renderStatus)
        .returns(null, RequestServiceDetail::templateVersion)
    }
  }

  @Nested
  inner class UpdateServiceStatusSuspended {

    @Test
    fun `should throw exception when update as suspended and request does not exist`() {
      whenever(subjectAccessRequestRepository.findById(sar.id)).thenReturn(Optional.empty())

      val exception = assertThrows<SubjectAccessRequestException> { service.updateServiceStatusSuspended(sar.id, serviceConfig.serviceName) }

      verify(subjectAccessRequestRepository).findById(sar.id)
      assertThat(exception)
        .hasMessageStartingWith("Subject access request with id ${sar.id} not found")
        .returns(UPDATE_SAR_SERVICE_RENDER_STATUS, SubjectAccessRequestException::event)
        .returns(INTERNAL_SERVER_ERROR, SubjectAccessRequestException::errorCode)
    }

    @Test
    fun `should throw exception when update as suspended and service does not exist`() {
      whenever(subjectAccessRequestRepository.findById(sar.id)).thenReturn(Optional.of(sar))

      val exception = assertThrows<SubjectAccessRequestException> { service.updateServiceStatusSuspended(sar.id, "other-name") }

      verify(subjectAccessRequestRepository).findById(sar.id)
      assertThat(exception)
        .hasMessageStartingWith("Subject access request service not found")
        .returns(UPDATE_SAR_SERVICE_RENDER_STATUS, SubjectAccessRequestException::event)
        .returns(INTERNAL_SERVER_ERROR, SubjectAccessRequestException::errorCode)
        .returns(sar, SubjectAccessRequestException::subjectAccessRequest)
        .returns(mapOf("service" to "other-name"), SubjectAccessRequestException::params)
    }

    @Test
    fun `should update service status only when suspended`() {
      whenever(subjectAccessRequestRepository.findById(sar.id)).thenReturn(Optional.of(sar))
      whenever(templateVersionRepository.findByServiceConfigurationIdAndVersion(serviceConfig.id, 1)).thenReturn(
        templateVersion,
      )

      service.updateServiceStatusSuspended(sar.id, serviceConfig.serviceName)

      verify(subjectAccessRequestRepository).findById(sar.id)
      verify(subjectAccessRequestRepository).save(sarCaptor.capture())
      assertThat(sarCaptor.firstValue.services[0])
        .returns(SUSPENDED, RequestServiceDetail::renderStatus)
        .returns(null, RequestServiceDetail::templateVersion)
    }
  }

  @Nested
  inner class ValidateAllServicesRendered {

    @Test
    fun `should throw exception when validate and request does not exist`() {
      whenever(subjectAccessRequestRepository.findById(sar.id)).thenReturn(Optional.empty())

      val exception = assertThrows<SubjectAccessRequestException> { service.validateAllServicesRendered(sar.id) }

      verify(subjectAccessRequestRepository).findById(sar.id)
      assertThat(exception)
        .hasMessageStartingWith("Subject access request with id ${sar.id} not found")
        .returns(GENERATE_REPORT_RENDER_ALL_COMPLETED, SubjectAccessRequestException::event)
        .returns(SERVICES_NOT_RENDERED, SubjectAccessRequestException::errorCode)
    }

    @ParameterizedTest
    @EnumSource(names = ["ERRORED", "PENDING", "SUSPENDED"])
    fun `should throw exception when validate and unrendered service`(renderStatus: RenderStatus) {
      sar.services.clear()
      sar.services.addAll(listOf(service("one", COMPLETE), service("two", renderStatus)))
      whenever(subjectAccessRequestRepository.findById(sar.id)).thenReturn(Optional.of(sar))

      val exception = assertThrows<SubjectAccessRequestException> { service.validateAllServicesRendered(sar.id) }

      verify(subjectAccessRequestRepository).findById(sar.id)
      assertThat(exception)
        .hasMessageStartingWith("Unable to process request as not all services were successfully rendered")
        .returns(GENERATE_REPORT_RENDER_ALL_COMPLETED, SubjectAccessRequestException::event)
        .returns(SERVICES_NOT_RENDERED, SubjectAccessRequestException::errorCode)
        .returns(mapOf("services" to mapOf("two" to renderStatus)), SubjectAccessRequestException::params)
    }

    @Test
    fun `should validate successfully when no services`() {
      sar.services.clear()
      whenever(subjectAccessRequestRepository.findById(sar.id)).thenReturn(Optional.of(sar))

      service.validateAllServicesRendered(sar.id)

      verify(subjectAccessRequestRepository).findById(sar.id)
    }

    @Test
    fun `should validate successfully when all services completed`() {
      sar.services.clear()
      sar.services.addAll(listOf(service("one", COMPLETE), service("two", COMPLETE), service("three", COMPLETE)))
      whenever(subjectAccessRequestRepository.findById(sar.id)).thenReturn(Optional.of(sar))

      service.validateAllServicesRendered(sar.id)

      verify(subjectAccessRequestRepository).findById(sar.id)
    }

    private fun service(serviceName: String, renderStatus: RenderStatus) = RequestServiceDetail(
      subjectAccessRequest = sar,
      serviceConfiguration = ServiceConfiguration(
        serviceName = serviceName,
        label = serviceName,
        url = "http://localhost",
        enabled = true,
        templateMigrated = true,
        category = ServiceCategory.PRISON,
      ),
      renderStatus = renderStatus,
    )
  }

  @Nested
  inner class CompleteRequest {

    @Test
    fun `should complete request successfully`() {
      whenever(subjectAccessRequestRepository.completeSubjectAccessRequest(sar.id)).thenReturn(1)

      service.completeRequest(sar)

      verify(subjectAccessRequestRepository, times(1)).completeSubjectAccessRequest(sar.id)
      verifyNoMoreInteractions(subjectAccessRequestRepository, templateVersionRepository)
    }

    @Test
    fun `should throw exception if sar has status cancelled`() {
      whenever(subjectAccessRequestRepository.completeSubjectAccessRequest(cancelledSar.id))
        .thenReturn(0)

      whenever(subjectAccessRequestRepository.findById(cancelledSar.id))
        .thenReturn(Optional.of(cancelledSar))

      val actual = assertThrows<FatalSubjectAccessRequestException> {
        service.completeRequest(cancelledSar)
      }

      assertThat(actual.message).contains("subject access request could not be completed due to invalid status")
      assertThat(actual.event).isEqualTo(ProcessingEvent.REQUEST_COMPLETED)
      assertThat(actual.errorCode).isEqualTo(ErrorCode.COMPLETE_REQUEST_UNSUCCESSFUL)
      assertThat(actual.subjectAccessRequest).isEqualTo(cancelledSar)
      assertThat(actual.params).containsEntry("status", "Cancelled")

      verify(subjectAccessRequestRepository, times(1)).completeSubjectAccessRequest(cancelledSar.id)
      verify(subjectAccessRequestRepository, times(1)).findById(cancelledSar.id)
      verifyNoMoreInteractions(subjectAccessRequestRepository, templateVersionRepository)
    }

    @Test
    fun `should throw exception if sar not found`() {
      whenever(subjectAccessRequestRepository.completeSubjectAccessRequest(cancelledSar.id))
        .thenReturn(0)

      whenever(subjectAccessRequestRepository.findById(cancelledSar.id))
        .thenReturn(Optional.empty())

      val actual = assertThrows<FatalSubjectAccessRequestException> {
        service.completeRequest(cancelledSar)
      }

      assertThat(actual.message).contains("subject access request not found")
      assertThat(actual.event).isEqualTo(ProcessingEvent.REQUEST_COMPLETED)
      assertThat(actual.errorCode).isEqualTo(ErrorCode.INTERNAL_SERVER_ERROR)
      assertThat(actual.subjectAccessRequest).isEqualTo(cancelledSar)

      verify(subjectAccessRequestRepository, times(1)).completeSubjectAccessRequest(cancelledSar.id)
      verify(subjectAccessRequestRepository, times(1)).findById(cancelledSar.id)
      verifyNoMoreInteractions(subjectAccessRequestRepository, templateVersionRepository)
    }
  }

  @Nested
  inner class RequireSubjectAccessRequestNotCancelled {

    @Test
    fun `should do nothing is request status is not cancelled`() {
      whenever(subjectAccessRequestRepository.findById(sar.id))
        .thenReturn(Optional.of(sar))

      service.requireSubjectAccessRequestNotCancelled(
        subjectAccessRequest = sar,
        event = ProcessingEvent.GENERATE_PDF_SERVICE_DATA_ADDED,
      )

      verify(subjectAccessRequestRepository, times(1)).findById(sar.id)
      verifyNoMoreInteractions(subjectAccessRequestRepository)
    }

    @Test
    fun `should throw exception if SAR has status cancelled`() {
      whenever(subjectAccessRequestRepository.findById(cancelledSar.id))
        .thenReturn(Optional.of(cancelledSar))

      val actual = assertThrows<FatalSubjectAccessRequestException> {
        service.requireSubjectAccessRequestNotCancelled(
          subjectAccessRequest = cancelledSar,
          event = ProcessingEvent.GENERATE_PDF_SERVICE_DATA_ADDED,
        )
      }

      assertThat(actual.message).contains("subject access request has status cancelled")
      assertThat(actual.event).isEqualTo(ProcessingEvent.GENERATE_PDF_SERVICE_DATA_ADDED)
      assertThat(actual.errorCode).isEqualTo(ErrorCode.REQUEST_CANCELLED)
      assertThat(actual.subjectAccessRequest).isEqualTo(cancelledSar)

      verify(subjectAccessRequestRepository, times(1)).findById(cancelledSar.id)
      verifyNoMoreInteractions(subjectAccessRequestRepository)
    }

    @Test
    fun `should throw exception if SAR not found`() {
      whenever(subjectAccessRequestRepository.findById(sar.id))
        .thenReturn(Optional.empty())

      val actual = assertThrows<FatalSubjectAccessRequestException> {
        service.requireSubjectAccessRequestNotCancelled(
          subjectAccessRequest = sar,
          event = ProcessingEvent.GENERATE_PDF_SERVICE_DATA_ADDED,
        )
      }

      assertThat(actual.message).contains("subject access request not found")
      assertThat(actual.event).isEqualTo(ProcessingEvent.GENERATE_PDF_SERVICE_DATA_ADDED)
      assertThat(actual.errorCode).isEqualTo(INTERNAL_SERVER_ERROR)
      assertThat(actual.subjectAccessRequest).isEqualTo(sar)

      verify(subjectAccessRequestRepository, times(1)).findById(sar.id)
      verifyNoMoreInteractions(subjectAccessRequestRepository)
    }
  }

  @Nested
  inner class UpdateClaimDateTimeAndClaimAttemptsIfBeforeThreshold {

    @ParameterizedTest
    @CsvSource(
      value = [
        "0  | false",
        "-1 | false",
        "1  | true",
        "99 | false",
      ],
      delimiter = '|',
    )
    fun `should return expected claimed response`(count: Int, success: Boolean) {
      val id = UUID.randomUUID()
      whenever(
        subjectAccessRequestRepository.updateClaimDateTimeAndClaimAttemptsIfBeforeThreshold(
          id = eq(id),
          releaseThreshold = any(),
          currentTime = any(),
        ),
      ).thenReturn(count)

      val actual = service.updateClaimDateTimeAndClaimAttemptsIfBeforeThreshold(id)
      assertThat(actual).isEqualTo(success)

      verify(subjectAccessRequestRepository, times(1))
        .updateClaimDateTimeAndClaimAttemptsIfBeforeThreshold(
          id = eq(id),
          releaseThreshold = any(),
          currentTime = any(),
        )
    }
  }
}
