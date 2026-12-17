package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.itext

import com.itextpdf.styledxmlparser.resolver.resource.IResourceRetriever
import org.slf4j.LoggerFactory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.SubjectAccessRequestPdfResolveResourceException
import java.io.InputStream
import java.net.URL

class DefaultSubjectAccessRequestResourceRetriever(
  private val subjectAccessRequest: SubjectAccessRequest,
  private val proxy: IResourceRetriever,
) : SubjectAccessRequestIResourceRetriever {

  companion object {
    private val log = LoggerFactory.getLogger(DefaultSubjectAccessRequestResourceRetriever::class.java)
  }

  private val errors: MutableList<SubjectAccessRequestPdfResolveResourceException> = mutableListOf()

  /**
   * Eagerly read URL content into memory ensuring connection and read failures are caught and propagated before
   * returning the steam to Itext.
   *
   * Itext may silently ignore exceptions when subsequently reading a stream potentially resulting in a partial
   * Subject Access Request PDF.
   */
  override fun getInputStreamByUrl(url: URL?): InputStream? = try {
    proxy.getInputStreamByUrl(url).use { it.readAllBytes().inputStream() }
  } catch (ex: Exception) {
    throw captureError(ex, url)
  }

  override fun getByteArrayByUrl(url: URL?): ByteArray? = try {
    proxy.getByteArrayByUrl(url)
  } catch (ex: Exception) {
    throw captureError(ex, url)
  }

  private fun captureError(ex: Exception, url: URL?): SubjectAccessRequestPdfResolveResourceException {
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
