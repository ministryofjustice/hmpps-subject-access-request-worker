package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.openhtmltopdf

import com.openhtmltopdf.extend.FSStream
import com.openhtmltopdf.extend.FSStreamFactory
import com.openhtmltopdf.swing.NaiveUserAgent
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.models.SubjectAccessRequest
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.SubjectAccessRequestPdfResolveResourceException
import java.io.IOException
import java.net.URI
import java.net.URLConnection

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

/**
 * DefaultSubjectAccessRequestHttpStreamFactory replicates functionality in [NaiveUserAgent.DefaultHttpStream] but
 * propagates any exceptions thrown in order to halt the report generation.
 */
class DefaultSubjectAccessRequestHttpStreamFactory(
  private val subjectAccessRequest: SubjectAccessRequest,
  private val urlConnectionFactory: URLConnectionFactory = URLConnectionFactory(),
) : FSStreamFactory {

  override fun getUrl(uri: String?): FSStream? {
    return try {
      val conn = urlConnectionFactory.createConnection(uri)
      conn.connect()
      NaiveUserAgent.DefaultHttpStream(conn.getInputStream())
    } catch (ex: Exception) {
      throw SubjectAccessRequestPdfResolveResourceException(ex, uri, subjectAccessRequest)
    }
  }
}
