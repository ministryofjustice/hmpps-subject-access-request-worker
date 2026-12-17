package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments

import com.itextpdf.styledxmlparser.resolver.resource.DefaultResourceRetriever
import com.microsoft.applicationinsights.TelemetryClient
import com.openhtmltopdf.extend.FSStreamFactory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.itext.DefaultSubjectAccessRequestResourceRetriever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.itext.S3SubjectAccessRequestResourceRetriever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.itext.SubjectAccessRequestIResourceRetriever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.openhtmltopdf.DefaultSubjectAccessRequestHttpStreamFactory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.openhtmltopdf.S3SubjectAccessRequestFSStreamFactory

interface PdfResourceResolverFactory {
  fun createIResourceRetrieverFor(subjectAccessRequest: SubjectAccessRequest): SubjectAccessRequestIResourceRetriever
  fun createFSStreamFactoryFor(subjectAccessRequest: SubjectAccessRequest): FSStreamFactory
}

/**
 * PdfResourceResolverFactory returning the default IResourceRetriever and FSStreamFactory implementations.
 */
class DefaultPdfResourceResolverFactory : PdfResourceResolverFactory {
  override fun createIResourceRetrieverFor(
    subjectAccessRequest: SubjectAccessRequest,
  ): SubjectAccessRequestIResourceRetriever = DefaultSubjectAccessRequestResourceRetriever(
    subjectAccessRequest = subjectAccessRequest,
    proxy = DefaultResourceRetriever(),
  )

  override fun createFSStreamFactoryFor(
    subjectAccessRequest: SubjectAccessRequest,
  ): FSStreamFactory = DefaultSubjectAccessRequestHttpStreamFactory(subjectAccessRequest)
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
  ): SubjectAccessRequestIResourceRetriever = S3SubjectAccessRequestResourceRetriever(
    proxy = DefaultSubjectAccessRequestResourceRetriever(
      subjectAccessRequest = subjectAccessRequest,
      proxy = DefaultResourceRetriever(),
    ),
    inlineAttachmentUrlValidator = inlineAttachmentUrlValidator,
    subjectAccessRequest = subjectAccessRequest,
    documentStoreService = documentStoreService,
    telemetryClient = telemetryClient,
  )

  override fun createFSStreamFactoryFor(
    subjectAccessRequest: SubjectAccessRequest,
  ): FSStreamFactory = S3SubjectAccessRequestFSStreamFactory(
    inlineAttachmentUrlValidator = inlineAttachmentUrlValidator,
    subjectAccessRequest = subjectAccessRequest,
    documentStoreService = documentStoreService,
    delegate = DefaultSubjectAccessRequestHttpStreamFactory(subjectAccessRequest),
    telemetryClient = telemetryClient,
  )
}
