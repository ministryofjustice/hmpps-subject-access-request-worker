package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.openhtmltopdf

import com.microsoft.applicationinsights.TelemetryClient
import com.openhtmltopdf.extend.FSStream
import com.openhtmltopdf.extend.FSStreamFactory
import com.openhtmltopdf.swing.NaiveUserAgent
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.config.PdfUriRetrievalStrategy
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.config.trackSarEvent
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent.RESOLVE_INLINE_ATTACHMENT
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.DocumentStoreService
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.InlineAttachmentUrlValidator
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.SubjectAccessRequestPdfResolveResourceException
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.net.URI
import java.net.URL
import java.net.URLConnection

class SubjectAccessRequestFSStreamFactory(
  private val subjectAccessRequest: SubjectAccessRequest,
  private val inlineAttachmentUrlValidator: InlineAttachmentUrlValidator,
  private val uriRetrievalStrategy: PdfUriRetrievalStrategy,
  private val documentStoreService: DocumentStoreService,
  private val telemetryClient: TelemetryClient,
  private val urlConnectionFactory: URLConnectionFactory = URLConnectionFactory(),
) : FSStreamFactory {

  companion object {
    private val log = LoggerFactory.getLogger(SubjectAccessRequestFSStreamFactory::class.java)
  }

  override fun getUrl(urlStr: String?): FSStream? {
    if (urlStr.isNullOrBlank()) {
      return null
    }

    try {
      val url = URI(urlStr).toURL()
      if (s3InlineAttachmentsEnabled() && inlineAttachmentUrlValidator.urlHasSarInlineAttachmentHost(url)) {
        return getS3InlineAttachment(url)
      }

      return getUrlDefault(url.toString())
    } catch (ex: Exception) {
      if (ex is SubjectAccessRequestPdfResolveResourceException) {
        throw ex
      }
      throw SubjectAccessRequestPdfResolveResourceException(ex, urlStr, subjectAccessRequest)
    }
  }

  private fun getS3InlineAttachment(url: URL): FSStream {
    log.info("retrieving FSStream with S3 handler, url={}", url)
    inlineAttachmentUrlValidator.validateBelongsToSubjectAccessRequest(url, subjectAccessRequest)

    val attachmentInputStream = retrieveInlineAttachmentFromDocumentStore(url)
    return InlineAttachmentFsStream(attachmentInputStream)
  }

  private fun getUrlDefault(uri: String): FSStream {
    log.info("retrieving FSStream with default handler, url={}", uri)
    val bytes = urlConnectionFactory.createConnection(uri).run {
      connect()
      getInputStream()?.use { it.readAllBytes() } ?: ByteArray(0)
    }
    return NaiveUserAgent.DefaultHttpStream(ByteArrayInputStream(bytes))
  }

  private fun retrieveInlineAttachmentFromDocumentStore(url: URL): ByteArrayInputStream = runBlocking {
    documentStoreService.getInlineAttachment(url.inlineAttachmentDocumentKey())
      .also {
        telemetryClient.trackSarEvent(
          RESOLVE_INLINE_ATTACHMENT,
          subjectAccessRequest,
          "documentKey" to url.inlineAttachmentDocumentKey(),
          "sizeBytes" to it.available().toString(),
        )
      }
  }

  private fun URL.inlineAttachmentDocumentKey(): String = this.path.removePrefix("/")

  private fun s3InlineAttachmentsEnabled(): Boolean = uriRetrievalStrategy == PdfUriRetrievalStrategy.S3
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

/**
 * Abstract the URL connection creation from the FSStreamFactory.
 */
class URLConnectionFactory(
  private val connectTimeout: Int,
  private val readTimeout: Int,
) {
  constructor() : this(connectTimeout = 10000, readTimeout = 30000)

  @Throws(IOException::class)
  fun createConnection(uri: String?): URLConnection = URI.create(uri ?: "").toURL().openConnection().apply {
    connectTimeout = this@URLConnectionFactory.connectTimeout
    readTimeout = this@URLConnectionFactory.readTimeout
  }
}
