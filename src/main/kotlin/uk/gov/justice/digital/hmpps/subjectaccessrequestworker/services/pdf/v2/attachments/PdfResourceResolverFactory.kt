package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments

import com.itextpdf.styledxmlparser.resolver.resource.DefaultResourceRetriever
import com.microsoft.applicationinsights.TelemetryClient
import com.openhtmltopdf.extend.FSStreamFactory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.config.PdfUriRetrievalStrategy
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.itext.SubjectAccessRequestIResourceRetriever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.itext.SubjectAccessRequestResourceRetriever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.openhtmltopdf.SubjectAccessRequestFSStreamFactory

class PdfResourceResolverFactory(
  private val documentStoreService: DocumentStoreService,
  private val inlineAttachmentUrlValidator: InlineAttachmentUrlValidator,
  private val telemetryClient: TelemetryClient,
  private val pdfUriRetrievalStrategy: PdfUriRetrievalStrategy,
) {

  fun createIResourceRetrieverFor(
    subjectAccessRequest: SubjectAccessRequest,
  ): SubjectAccessRequestIResourceRetriever = SubjectAccessRequestResourceRetriever(
    proxy = DefaultResourceRetriever(),
    subjectAccessRequest = subjectAccessRequest,
    documentStoreService = documentStoreService,
    pdfUriRetrievalStrategy = pdfUriRetrievalStrategy,
    inlineAttachmentUrlValidator = inlineAttachmentUrlValidator,
    telemetryClient = telemetryClient,
  )

  fun createFSStreamFactoryFor(
    subjectAccessRequest: SubjectAccessRequest,
  ): FSStreamFactory = SubjectAccessRequestFSStreamFactory(
    inlineAttachmentUrlValidator = inlineAttachmentUrlValidator,
    subjectAccessRequest = subjectAccessRequest,
    documentStoreService = documentStoreService,
    telemetryClient = telemetryClient,
    uriRetrievalStrategy = pdfUriRetrievalStrategy,
  )
}
