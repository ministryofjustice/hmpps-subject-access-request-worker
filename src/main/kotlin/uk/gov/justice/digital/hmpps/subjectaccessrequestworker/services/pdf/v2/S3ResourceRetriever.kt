package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2

import com.itextpdf.styledxmlparser.resolver.resource.DefaultResourceRetriever
import com.microsoft.applicationinsights.TelemetryClient
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.config.trackSarEvent
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent.RESOLVE_INLINE_ATTACHMENT
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService
import java.io.InputStream
import java.net.URL

class S3ResourceRetriever(
  private val subjectAccessRequest: SubjectAccessRequest,
  private val documentStoreService: DocumentStoreService,
  private val inlineAttachmentUrlValidator: InlineAttachmentUrlValidator,
  private val telemetryClient: TelemetryClient,
) : DefaultResourceRetriever() {

  companion object {
    private val log = LoggerFactory.getLogger(S3ResourceRetriever::class.java)
  }

  override fun getInputStreamByUrl(url: URL?): InputStream? {
    if (inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url)) {
      log.info("resolving sar-inline-attachment image url: {}", url.toString())
      inlineAttachmentUrlValidator.validateBelongsToSubjectAccessRequest(url!!, subjectAccessRequest)
      return getAttachmentFromDocumentStore(url)
    }

    log.info("resolving non sar-inline-attachment image url: {}", url.toString())
    return super.getInputStreamByUrl(url)
  }

  private fun getAttachmentFromDocumentStore(url: URL): InputStream = runBlocking {
    log.info("get attachment from store blocking: {}", url.path)
    try {
      documentStoreService.getInlineAttachment(url.inlineAttachmentDocumentKey()).also {
        telemetryClient.trackSarEvent(
          RESOLVE_INLINE_ATTACHMENT,
          subjectAccessRequest,
          "documentKey" to url.inlineAttachmentDocumentKey(),
          "sizeBytes" to it.available().toString(),
        )
      }
    } catch (ex: Exception) {
      log.error("error getting attachment from store: {}", url.toString(), ex)
      throw ex
    }
  }

  private fun URL.inlineAttachmentDocumentKey(): String = this.path.removePrefix("/")
}
