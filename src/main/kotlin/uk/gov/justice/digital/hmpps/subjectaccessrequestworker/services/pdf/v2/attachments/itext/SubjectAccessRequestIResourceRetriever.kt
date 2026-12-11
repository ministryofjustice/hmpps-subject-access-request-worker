package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.itext

import com.itextpdf.styledxmlparser.resolver.resource.IResourceRetriever
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.SubjectAccessRequestPdfResolveResourceException

interface SubjectAccessRequestIResourceRetriever : IResourceRetriever {
  fun getErrors(): List<SubjectAccessRequestPdfResolveResourceException>
}
