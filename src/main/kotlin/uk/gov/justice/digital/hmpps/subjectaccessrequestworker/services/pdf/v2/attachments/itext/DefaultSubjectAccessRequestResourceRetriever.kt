package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.itext

import com.itextpdf.styledxmlparser.resolver.resource.DefaultResourceRetriever
import org.slf4j.LoggerFactory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.SubjectAccessRequestPdfResolveResourceException
import java.io.InputStream
import java.net.URL

class DefaultSubjectAccessRequestResourceRetriever(
  private val subjectAccessRequest: SubjectAccessRequest,
) : DefaultResourceRetriever(),
  SubjectAccessRequestIResourceRetriever {

  companion object {
    private val log = LoggerFactory.getLogger(DefaultSubjectAccessRequestResourceRetriever::class.java)
  }

  private val errors: MutableList<SubjectAccessRequestPdfResolveResourceException> = mutableListOf()

  override fun getInputStreamByUrl(url: URL?): InputStream? = try {
    super.getInputStreamByUrl(url)
  } catch (ex: Exception) {
    log.error("error resolving pdf resource by url, {}", url, ex)
    val wrappedEx = ex as? SubjectAccessRequestPdfResolveResourceException
      ?: SubjectAccessRequestPdfResolveResourceException(
        cause = ex,
        resourceUri = url?.toString(),
        subjectAccessRequest = subjectAccessRequest,
      )
    errors.add(wrappedEx)
    throw wrappedEx
  }

  override fun getErrors(): List<SubjectAccessRequestPdfResolveResourceException> = errors
}
