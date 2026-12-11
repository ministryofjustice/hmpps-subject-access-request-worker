package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.errorcode

import org.springframework.http.HttpStatusCode

open class ErrorCode(
  private val errorPrefix: ErrorCodePrefix,
  val code: String,
) {

  constructor(
    status: HttpStatusCode,
    errorPrefix: ErrorCodePrefix,
  ) : this(errorPrefix, status.value().toString())

  constructor(
    status: Int,
    errorPrefix: ErrorCodePrefix,
  ) : this(errorPrefix, status.toString())

  fun getCodeStr(): String = "${errorPrefix.prefix}_$code"

  override fun toString(): String = getCodeStr()

  override fun equals(other: Any?): Boolean = other is ErrorCode &&
    other.code == this.code &&
    other.errorPrefix == this.errorPrefix

  override fun hashCode(): Int {
    var result = code.hashCode()
    result = 31 * result + errorPrefix.hashCode()
    return result
  }

  /**
   * Error Code range description:
   * - 10000 - 10099: Internal errors
   * - 10100 - 10199: Request details errors
   * - 10200 - 10299: Document store errors
   * - 10300 - 10399: Templating errors
   * - 10400 - 10499: S3 errors.
   * - 10500 - 10599: External API Auth errors.
   */
  companion object {
    const val DEFAULT_ERROR_CODE = "10000"

    const val EXTERNAL_API_AUTH_ERROR_CODE = "10500"

    /**
     * HTML Renderer error codes
     */
    val HTML_RENDERER_TEMPLATE_HASH_MISMATCH = ErrorCode(ErrorCodePrefix.SAR_HTML_RENDERER, "3001")

    val HTML_RENDERER_TEMPLATE_EMPTY = ErrorCode(ErrorCodePrefix.SAR_HTML_RENDERER, "3002")

    val HTML_RENDERER_TEMPLATE_NOT_FOUND = ErrorCode(ErrorCodePrefix.SAR_HTML_RENDERER, "3003")

    /**
     * Returned by the renderer when a call to an upstream service failed after retries (2000) or with a
     * non-retryable error (2001).
     */
    val HTML_RENDERER_RETRY_EXHAUSTED = ErrorCode(ErrorCodePrefix.SAR_HTML_RENDERER, "2000")

    val HTML_RENDERER_NON_RETRYABLE_ERROR = ErrorCode(ErrorCodePrefix.SAR_HTML_RENDERER, "2001")

    /**
     * Internal error codes
     */
    val INTERNAL_SERVER_ERROR = ErrorCode(ErrorCodePrefix.SAR_WORKER, DEFAULT_ERROR_CODE)

    val CONFIGURATION_ERROR = ErrorCode(ErrorCodePrefix.SAR_WORKER, "10001")

    val PRISON_SUBJECT_NAME_NOT_FOUND = ErrorCode(ErrorCodePrefix.PRISON_API, "10102")

    val PROBATION_SUBJECT_NAME_NOT_FOUND = ErrorCode(ErrorCodePrefix.PROBATION_API, "10103")

    val NO_SUBJECT_ID_PROVIDED = ErrorCode(ErrorCodePrefix.SAR_WORKER, "10104")

    val SERVICE_CONFIGURATION_SUSPENDED = ErrorCode(ErrorCodePrefix.SAR_WORKER, "10105")

    val SERVICES_NOT_RENDERED = ErrorCode(ErrorCodePrefix.SAR_WORKER, "10106")

    val REQUEST_CANCELLED = ErrorCode(ErrorCodePrefix.SAR_WORKER, "10107")

    val COMPLETE_REQUEST_UNSUCCESSFUL = ErrorCode(ErrorCodePrefix.SAR_WORKER, "10108")

    val DOCUMENT_UPLOAD_VERIFICATION_ERROR = ErrorCode(ErrorCodePrefix.SAR_WORKER, "10204")

    val DOCUMENT_STORE_CONFLICT = ErrorCode(ErrorCodePrefix.SAR_WORKER, "10205")

    val TEMPLATE_NOT_FOUND = ErrorCode(ErrorCodePrefix.SAR_WORKER, "10306")

    val TEMPLATE_HELPER_ERROR = ErrorCode(ErrorCodePrefix.SAR_WORKER, "10307")

    val S3_GET_ERROR = ErrorCode(ErrorCodePrefix.SAR_WORKER, "10408")

    val S3_LIST_ERROR = ErrorCode(ErrorCodePrefix.SAR_WORKER, "10409")

    val S3_HEAD_OBJECT_ERROR = ErrorCode(ErrorCodePrefix.SAR_WORKER, "10410")

    val INLINE_ATTACHMENT_URL_VALIDATION_ERROR = ErrorCode(ErrorCodePrefix.SAR_WORKER, "10411")

    val RESOLVE_INLINE_ATTACHMENT_ERROR = ErrorCode(ErrorCodePrefix.SAR_WORKER, "10412")

    val NOMIS_API_AUTH_ERROR = ErrorCode(ErrorCodePrefix.NOMIS_API, EXTERNAL_API_AUTH_ERROR_CODE)

    val DOCUMENT_STORE_AUTH_ERROR = ErrorCode(ErrorCodePrefix.DOCUMENT_STORE, EXTERNAL_API_AUTH_ERROR_CODE)

    val HTML_RENDERER_AUTH_ERROR = ErrorCode(ErrorCodePrefix.SAR_HTML_RENDERER, EXTERNAL_API_AUTH_ERROR_CODE)

    val PRISON_API_AUTH_ERROR = ErrorCode(ErrorCodePrefix.PRISON_API, EXTERNAL_API_AUTH_ERROR_CODE)

    val LOCATION_API_AUTH_ERROR = ErrorCode(ErrorCodePrefix.LOCATION_API, EXTERNAL_API_AUTH_ERROR_CODE)

    val PROBATION_API_AUTH_ERROR = ErrorCode(ErrorCodePrefix.PROBATION_API, EXTERNAL_API_AUTH_ERROR_CODE)

    fun defaultErrorCodeFor(prefix: ErrorCodePrefix): ErrorCode = ErrorCode(prefix, DEFAULT_ERROR_CODE)
  }
}

enum class ErrorCodePrefix(val prefix: String) {
  SAR_WORKER("sar_worker"),

  SAR_HTML_RENDERER("sar_renderer"),

  GOTENBERG_API("gotenberg_api"),

  DOCUMENT_STORE("document_store"),

  LOCATION_API("location_api"),

  NOMIS_API("nomis_api"),

  PRISON_API("prison_api"),

  PROBATION_API("probation_api"),
}
