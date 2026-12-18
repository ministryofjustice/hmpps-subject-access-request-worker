package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.itext

import com.itextpdf.styledxmlparser.resolver.resource.IResourceRetriever
import com.microsoft.applicationinsights.TelemetryClient
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.config.PdfUriRetrievalStrategy
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.config.trackSarEvent
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent.RESOLVE_INLINE_ATTACHMENT
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.InlineAttachmentUrlValidator
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.SubjectAccessRequestPdfResolveResourceException
import java.io.InputStream
import java.net.URL

/**
 * Retrieves the URL content and eagerly read into memory ensuring connection and read failures are caught and
 * propagated before returning the stream to Itext.
 *
 * Itext may silently ignore exceptions when subsequently reading a stream potentially resulting in a partial Subject
 * Access Request PDF. Any exception are caught and added to the errors list - the caller should check errors is empty
 * after the PDF generation has completed to determine if processing should halt or continue.
 */
class SubjectAccessRequestResourceRetriever(
  private val proxy: IResourceRetriever,
  private val subjectAccessRequest: SubjectAccessRequest,
  private val documentStoreService: DocumentStoreService,
  private val inlineAttachmentUrlValidator: InlineAttachmentUrlValidator,
  private val pdfUriRetrievalStrategy: PdfUriRetrievalStrategy,
  private val telemetryClient: TelemetryClient,
) : SubjectAccessRequestIResourceRetriever {

  companion object {
    private val log = LoggerFactory.getLogger(SubjectAccessRequestResourceRetriever::class.java)
  }

  private val errors: MutableList<SubjectAccessRequestPdfResolveResourceException> = mutableListOf()

  override fun getErrors(): List<SubjectAccessRequestPdfResolveResourceException> = errors

  override fun getInputStreamByUrl(url: URL?): InputStream? = getResourceBytes(url)?.inputStream()

  override fun getByteArrayByUrl(url: URL?): ByteArray? = getResourceBytes(url)

  private fun getResourceBytes(url: URL?): ByteArray? {
    try {
      if (s3InlineAttachmentsEnabled() && inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url)) {
        log.info("s3 inline attachments enabled processing url: {} with SAR S3 url retriever", url.toString())

        inlineAttachmentUrlValidator.validateBelongsToSubjectAccessRequest(url!!, subjectAccessRequest)
        return getAttachmentFromDocumentStore(url)
      }

      log.info("processing url: {} with default url retriever", url.toString())
      return proxy.getByteArrayByUrl(url)
    } catch (ex: Exception) {
      throw captureAndWrapException(ex, url)
    }
  }

  private fun getAttachmentFromDocumentStore(url: URL): ByteArray = runBlocking {
    val documentKey = url.inlineAttachmentDocumentKey()
    documentStoreService.getInlineAttachment(documentKey).use {
      it.readAllBytes()
    }.also {
      telemetryClient.trackSarEvent(
        RESOLVE_INLINE_ATTACHMENT,
        subjectAccessRequest,
        "documentKey" to documentKey,
        "sizeBytes" to it.size.toString(),
      )
    }
  }

  private fun captureAndWrapException(ex: Exception, url: URL?): SubjectAccessRequestPdfResolveResourceException {
    log.error("error resolving pdf resource by url, {}", url, ex)
    val wrappedEx = ex as? SubjectAccessRequestPdfResolveResourceException
      ?: SubjectAccessRequestPdfResolveResourceException(
        cause = ex,
        resourceUri = url?.toString(),
        subjectAccessRequest = subjectAccessRequest,
      )
    errors.add(wrappedEx)
    return wrappedEx
  }

  private fun URL.inlineAttachmentDocumentKey(): String = this.path.removePrefix("/")

  private fun s3InlineAttachmentsEnabled(): Boolean = pdfUriRetrievalStrategy == PdfUriRetrievalStrategy.S3
}
