package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.config

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.TempDirectoryService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.DefaultPdfResourceResolverFactory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.ITextServicePdfRenderer
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.InlineAttachmentUrlValidator
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.OpenHtmlServicePdfRenderer
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.PdfResourceResolverFactory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.S3PdfResourceResolverFactory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.ServicePdfRenderer

@Configuration
class RenderConfig {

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
  fun defaultPdfResourceResolverFactory(): PdfResourceResolverFactory = DefaultPdfResourceResolverFactory()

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
  ): PdfResourceResolverFactory = S3PdfResourceResolverFactory(documentStoreService, inlineAttachmentUrlValidator)

  @Bean
  fun inlineAttachmentUrlValidator() = InlineAttachmentUrlValidator()
}

enum class ServiceRenderer {
  ITEXT,
  OPENHTMLTOPDF,
}
