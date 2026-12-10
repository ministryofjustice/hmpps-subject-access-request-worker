package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2

import java.io.InputStream
import java.nio.file.Path

interface ServicePdfRenderer {
  suspend fun generateServicePdf(
    pdfRenderRequest: PdfRenderRequest,
    servicePdfPath: Path,
    serviceHtml: InputStream,
  ): ServiceHtmlStats
}

/**
 * Size information gathered by a renderer while processing a service's html. The element count is renderer specific
 * (html elements for OpenHtmlToPdf, iText layout elements for iText) and imageCount is null when the renderer cannot
 * determine it.
 */
data class ServiceHtmlStats(
  val elementCount: Int,
  val imageCount: Int? = null,
)
