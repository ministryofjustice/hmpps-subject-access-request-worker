package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.config

import com.microsoft.applicationinsights.TelemetryClient
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.TempDirectoryService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.ITextServicePdfRenderer
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.OpenHtmlServicePdfRenderer
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.ServicePdfRenderer
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.DefaultPdfResourceResolverFactory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.InlineAttachmentUrlValidator
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.PdfResourceResolverFactory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.S3PdfResourceResolverFactory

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
  @ConditionalOnProperty(
    prefix = "application",
    name = ["pdf-uri-retriever"],
    havingValue = "default",
    matchIfMissing = true,
  )
  fun defaultPdfResourceResolverFactory(
    documentStoreService: DocumentStoreService,
    inlineAttachmentUrlValidator: InlineAttachmentUrlValidator,
    telemetryClient: TelemetryClient,
  ): PdfResourceResolverFactory = DefaultPdfResourceResolverFactory(
    documentStoreService,
    inlineAttachmentUrlValidator,
    telemetryClient,
  ).also {
    log.info("configured application-pdf-uri-retriever: {}", it::class.simpleName)
  }

  @Bean
  @ConditionalOnProperty(
    prefix = "application",
    name = ["pdf-uri-retriever"],
    havingValue = "s3",
    matchIfMissing = false,
  )
  fun s3PdfResourceResolverFactory(
    documentStoreService: DocumentStoreService,
    inlineAttachmentUrlValidator: InlineAttachmentUrlValidator,
    telemetryClient: TelemetryClient,
  ): PdfResourceResolverFactory = S3PdfResourceResolverFactory(
    documentStoreService,
    inlineAttachmentUrlValidator,
    telemetryClient,
  ).also {
    log.info("configured application-pdf-uri-retriever: {}", it::class.simpleName)
  }

  @Bean
  fun inlineAttachmentUrlValidator() = InlineAttachmentUrlValidator()
}

enum class ServiceRenderer {
  ITEXT,
  OPENHTMLTOPDF,
}
