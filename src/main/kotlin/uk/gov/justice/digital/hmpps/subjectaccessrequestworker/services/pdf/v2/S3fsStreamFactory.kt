package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2

import com.microsoft.applicationinsights.TelemetryClient
import com.openhtmltopdf.extend.FSStream
import com.openhtmltopdf.extend.FSStreamFactory
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.config.trackSarEvent
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent.RESOLVE_INLINE_ATTACHMENT
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.net.URI
import java.net.URL

class S3fsStreamFactory(
  private val subjectAccessRequest: SubjectAccessRequest,
  private val inlineAttachmentUrlValidator: InlineAttachmentUrlValidator,
  private val delegate: FSStreamFactory,
  private val documentStoreService: DocumentStoreService,
  private val telemetryClient: TelemetryClient,
) : FSStreamFactory {

  companion object {
    private val log = LoggerFactory.getLogger(S3fsStreamFactory::class.java)
  }

  override fun getUrl(urlStr: String?): FSStream? {
    if (urlStr.isNullOrBlank()) {
      return null
    }

    val url = URI(urlStr).toURL()
    if (inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url)) {
      return handleSarInlineAttachment(url)
    }

    log.info("retrieving FSStream using default implementation, url={}", url)
    return delegate.getUrl(urlStr)
  }

  private fun handleSarInlineAttachment(url: URL): FSStream {
    log.info("retrieving FSStream SAR S3 implementation, url={}", url)
    inlineAttachmentUrlValidator.validateBelongsToSubjectAccessRequest(url, subjectAccessRequest)

    val attachmentInputStream = retrieveInlineAttachmentFromDocumentStore(url)
    return InlineAttachmentFsStream(attachmentInputStream)
  }

  private fun retrieveInlineAttachmentFromDocumentStore(url: URL): ByteArrayInputStream = runBlocking {
    try {
      documentStoreService.getInlineAttachment(url.path.removePrefix("/")).also {
        telemetryClient.trackSarEvent(
          RESOLVE_INLINE_ATTACHMENT,
          subjectAccessRequest,
          "documentKey" to url.path.removePrefix("/"),
          "sizeBytes" to it.available().toString(),
        )
      }
    } catch (ex: Exception) {
      log.error("error retrieving sar inline attachment from document store url={}", url, ex)
      throw ex
    }
  }

  class InlineAttachmentFsStream(val inputStream: InputStream) : FSStream {
    override fun getStream(): InputStream? = inputStream
    override fun getReader(): Reader? = InputStreamReader(inputStream, Charsets.UTF_8)
    override fun equals(other: Any?): Boolean {
      if (this === other) return true
      if (javaClass != other?.javaClass) return false

      other as InlineAttachmentFsStream

      return inputStream == other.inputStream
    }

    override fun hashCode(): Int = inputStream.hashCode()
  }
}
