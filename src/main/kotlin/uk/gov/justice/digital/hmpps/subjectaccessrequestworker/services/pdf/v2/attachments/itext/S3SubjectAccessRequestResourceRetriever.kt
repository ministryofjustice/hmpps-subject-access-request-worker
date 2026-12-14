package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.itext

import com.itextpdf.styledxmlparser.resolver.resource.DefaultResourceRetriever
import com.microsoft.applicationinsights.TelemetryClient
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.config.trackSarEvent
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent.RESOLVE_INLINE_ATTACHMENT
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.InlineAttachmentUrlValidator
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.SubjectAccessRequestPdfResolveResourceException
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URL

class S3SubjectAccessRequestResourceRetriever(
  private val subjectAccessRequest: SubjectAccessRequest,
  private val documentStoreService: DocumentStoreService,
  private val inlineAttachmentUrlValidator: InlineAttachmentUrlValidator,
  private val telemetryClient: TelemetryClient,
) : DefaultResourceRetriever(),
  SubjectAccessRequestIResourceRetriever {

  companion object {
    private val log = LoggerFactory.getLogger(S3SubjectAccessRequestResourceRetriever::class.java)
  }

  private val errors = mutableListOf<SubjectAccessRequestPdfResolveResourceException>()

  override fun getInputStreamByUrl(url: URL?): InputStream? {
    try {
      if (inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url)) {
        log.info("resolving sar-inline-attachment image url: {}", url.toString())
        inlineAttachmentUrlValidator.validateBelongsToSubjectAccessRequest(url!!, subjectAccessRequest)
        return getAttachmentFromDocumentStore(url)
      }

      return defaultGetInputStreamByUrl(url)
    } catch (e: Exception) {
      val wrappedEx = e as? SubjectAccessRequestPdfResolveResourceException
        ?: SubjectAccessRequestPdfResolveResourceException(e, url?.toString(), subjectAccessRequest)
      errors.add(wrappedEx)
      throw wrappedEx
    }
  }

  /**
   * Eagerly read URL content into memory ensuring connection and read failures are caught and propagated before
   * returning the steam to OpenHtmlToPdf.
   *
   * OpenHtmlToPdf may silently ignore exceptions when subsequently reading a stream potentially resulting in a
   * partial Subject Access Request PDF.
   */
  private fun defaultGetInputStreamByUrl(url: URL?): InputStream? {
    log.info("resolving non sar-inline-attachment image url: {}", url.toString())
    return super.getInputStreamByUrl(url).use {
      ByteArrayInputStream(it.readAllBytes())
    }
  }

  override fun getErrors(): List<SubjectAccessRequestPdfResolveResourceException> = errors

  private fun getAttachmentFromDocumentStore(url: URL): InputStream = runBlocking {
    documentStoreService.getInlineAttachment(url.inlineAttachmentDocumentKey()).also {
      telemetryClient.trackSarEvent(
        RESOLVE_INLINE_ATTACHMENT,
        subjectAccessRequest,
        "documentKey" to url.inlineAttachmentDocumentKey(),
        "sizeBytes" to it.available().toString(),
      )
    }
  }

  private fun URL.inlineAttachmentDocumentKey(): String = this.path.removePrefix("/")
}
