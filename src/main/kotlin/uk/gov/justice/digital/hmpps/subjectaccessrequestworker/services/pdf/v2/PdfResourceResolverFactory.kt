package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2

import com.itextpdf.styledxmlparser.resolver.resource.DefaultResourceRetriever
import com.itextpdf.styledxmlparser.resolver.resource.IResourceRetriever
import com.microsoft.applicationinsights.TelemetryClient
import com.openhtmltopdf.extend.FSStreamFactory
import com.openhtmltopdf.swing.NaiveUserAgent
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService

interface PdfResourceResolverFactory {
  fun createIResourceRetrieverFor(subjectAccessRequest: SubjectAccessRequest): IResourceRetriever
  fun createFSStreamFactoryFor(subjectAccessRequest: SubjectAccessRequest): FSStreamFactory
}

/**
 * PdfResourceResolverFactory returning the default IResourceRetriever and FSStreamFactory implementations.
 */
class DefaultPdfResourceResolverFactory : PdfResourceResolverFactory {
  override fun createIResourceRetrieverFor(
    subjectAccessRequest: SubjectAccessRequest,
  ): IResourceRetriever = DefaultResourceRetriever()

  override fun createFSStreamFactoryFor(
    subjectAccessRequest: SubjectAccessRequest,
  ): FSStreamFactory = NaiveUserAgent.DefaultHttpStreamFactory()
}

/**
 * PdfResourceResolverFactory returning IResourceRetriever and FSStreamFactory implementations for resolving SAR inline
 * attachments from the S3 bucket.
 */
class S3PdfResourceResolverFactory(
  val documentStoreService: DocumentStoreService,
  val inlineAttachmentUrlValidator: InlineAttachmentUrlValidator,
  val telemetryClient: TelemetryClient,
) : PdfResourceResolverFactory {

  override fun createIResourceRetrieverFor(
    subjectAccessRequest: SubjectAccessRequest,
  ): IResourceRetriever = S3ResourceRetriever(
    inlineAttachmentUrlValidator = inlineAttachmentUrlValidator,
    subjectAccessRequest = subjectAccessRequest,
    documentStoreService = documentStoreService,
    telemetryClient = telemetryClient,
  )

  override fun createFSStreamFactoryFor(
    subjectAccessRequest: SubjectAccessRequest,
  ): FSStreamFactory = S3fsStreamFactory(
    inlineAttachmentUrlValidator = inlineAttachmentUrlValidator,
    subjectAccessRequest = subjectAccessRequest,
    documentStoreService = documentStoreService,
    delegate = NaiveUserAgent.DefaultHttpStreamFactory(),
    telemetryClient = telemetryClient,
  )
}
