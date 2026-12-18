package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.config

import com.microsoft.applicationinsights.TelemetryClient
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.TempDirectoryService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.ITextServicePdfRenderer
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.OpenHtmlServicePdfRenderer
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.ServicePdfRenderer
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.InlineAttachmentUrlValidator
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.PdfResourceResolverFactory

@Configuration
class RenderConfig {

  companion object {
    private val log = LoggerFactory.getLogger(this::class.java)
  }

  @Bean
  fun servicePdfRenderer(
    applicationProperties: ApplicationProperties,
    tempDirectoryService: TempDirectoryService,
    pdfResourceResolverFactory: PdfResourceResolverFactory,
  ): ServicePdfRenderer = when (applicationProperties.serviceRenderer) {
    ServiceRenderer.ITEXT -> ITextServicePdfRenderer(pdfResourceResolverFactory)
    ServiceRenderer.OPENHTMLTOPDF -> OpenHtmlServicePdfRenderer(tempDirectoryService, pdfResourceResolverFactory)
  }

  @Bean
  fun pdfResourceResolverFactory(
    applicationProperties: ApplicationProperties,
    documentStoreService: DocumentStoreService,
    inlineAttachmentUrlValidator: InlineAttachmentUrlValidator,
    telemetryClient: TelemetryClient,
  ): PdfResourceResolverFactory = PdfResourceResolverFactory(
    documentStoreService = documentStoreService,
    inlineAttachmentUrlValidator = inlineAttachmentUrlValidator,
    telemetryClient = telemetryClient,
    pdfUriRetrievalStrategy = applicationProperties.pdfUriRetrievalStrategy,
  ).also {
    log.info(
      "configured application-pdf-uri-retrieval-strategy: {}",
      applicationProperties.pdfUriRetrievalStrategy.name,
    )
  }

  @Bean
  fun inlineAttachmentUrlValidator() = InlineAttachmentUrlValidator()
}

enum class ServiceRenderer {
  ITEXT,
  OPENHTMLTOPDF,
}

enum class PdfUriRetrievalStrategy {
  DEFAULT,
  S3,
}
