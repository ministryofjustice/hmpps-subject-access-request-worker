package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.config

import com.itextpdf.styledxmlparser.resolver.resource.DefaultResourceRetriever
import com.itextpdf.styledxmlparser.resolver.resource.IResourceRetriever
import com.openhtmltopdf.extend.FSStreamFactory
import com.openhtmltopdf.swing.NaiveUserAgent
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.TempDirectoryService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.ITextServicePdfRenderer
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.OpenHtmlServicePdfRenderer
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.S3ResourceRetriever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.S3fsStreamFactory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.ServicePdfRenderer

@Configuration
class RenderConfig {

  @Bean
  fun servicePdfRenderer(
    applicationProperties: ApplicationProperties,
    tempDirectoryService: TempDirectoryService,
    iResourceRetriever: IResourceRetriever,
    fsStreamFactory: FSStreamFactory,
  ): ServicePdfRenderer = when (applicationProperties.serviceRenderer) {
    ServiceRenderer.ITEXT -> ITextServicePdfRenderer(iResourceRetriever)
    ServiceRenderer.OPENHTMLTOPDF -> OpenHtmlServicePdfRenderer(tempDirectoryService, fsStreamFactory)
  }
}

@Configuration
@ConditionalOnProperty(
  prefix = "application",
  name = ["pdf-uri-retriever"],
  havingValue = "default",
  matchIfMissing = true,
)
class DefaultResourceRetrieverConfig {

  @Bean
  fun defaultResourceRetriever(): IResourceRetriever = DefaultResourceRetriever()

  @Bean
  fun defaultFSStreamFactory(): FSStreamFactory = NaiveUserAgent.DefaultHttpStreamFactory()
}

@Configuration
@ConditionalOnProperty(
  prefix = "application",
  name = ["pdf-uri-retriever"],
  havingValue = "s3",
  matchIfMissing = false,
)
class S3ResourceRetrieverConfig {

  @Bean
  fun s3FSStreamFactory(
    documentStoreService: DocumentStoreService,
  ): FSStreamFactory = S3fsStreamFactory(
    delegate = NaiveUserAgent.DefaultHttpStreamFactory(),
    documentStoreService = documentStoreService,
  )

  @Bean
  fun s3ResourceRetriever(
    documentStoreService: DocumentStoreService,
  ): IResourceRetriever = S3ResourceRetriever(documentStoreService)
}

enum class ServiceRenderer {
  ITEXT,
  OPENHTMLTOPDF,
}
