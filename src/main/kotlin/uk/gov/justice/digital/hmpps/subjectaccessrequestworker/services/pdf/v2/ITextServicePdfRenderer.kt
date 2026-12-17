package uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2

import com.itextpdf.html2pdf.ConverterProperties
import com.itextpdf.html2pdf.HtmlConverter
import com.itextpdf.html2pdf.attach.impl.layout.HtmlPageBreak
import com.itextpdf.kernel.pdf.event.PdfDocumentEvent
import com.itextpdf.layout.element.AreaBreak
import com.itextpdf.layout.element.IBlockElement
import com.itextpdf.layout.element.Image
import com.itextpdf.layout.properties.AreaBreakType
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.events.ProcessingEvent
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.SubjectAccessRequestException
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.exception.errorcode.ErrorCode
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.createWritablePdfDocument
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.events.SubjectAccessRequestHeaderAndFooterEventHandler
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.newDocument
import uk.gov.justice.digital.hmpps.subjectaccessrequestworker.services.pdf.v2.attachments.PdfResourceResolverFactory
import java.io.InputStream
import java.nio.file.Path

class ITextServicePdfRenderer(
  private val pdfResourceResolverFactory: PdfResourceResolverFactory,
) : ServicePdfRenderer {

  override suspend fun generateServicePdf(
    pdfRenderRequest: PdfRenderRequest,
    servicePdfPath: Path,
    serviceHtml: InputStream,
  ): ServiceHtmlStats {
    val sarResourceRetriever = pdfResourceResolverFactory.createIResourceRetrieverFor(
      subjectAccessRequest = pdfRenderRequest.subjectAccessRequest,
    )
    val converterProperties = ConverterProperties().apply { resourceRetriever = sarResourceRetriever }

    return createWritablePdfDocument(output = servicePdfPath).use { pdf ->
      newDocument(pdf).use { document ->
        pdf.addEventHandler(
          PdfDocumentEvent.END_PAGE,
          SubjectAccessRequestHeaderAndFooterEventHandler(
            document = document,
            subjectName = pdfRenderRequest.subjectName,
            nomisId = pdfRenderRequest.subjectAccessRequest.nomisId,
            ndeliusCaseReferenceId = pdfRenderRequest.subjectAccessRequest.ndeliusCaseReferenceId,
          ),
        )

        val elements = HtmlConverter.convertToElements(serviceHtml, converterProperties)
        val resourceErrors = sarResourceRetriever.getErrors()
        if (resourceErrors.isNotEmpty()) {
          throw SubjectAccessRequestException(
            message = "pdf generation failed: errors resolving resources",
            subjectAccessRequest = pdfRenderRequest.subjectAccessRequest,
            event = ProcessingEvent.GENERATE_PDF,
            errorCode = ErrorCode.RESOLVE_INLINE_ATTACHMENT_ERROR,
            params = mapOf(
              "resources" to resourceErrors.map { it.resourceUri ?: "N/A" }.toSet(),
            ),
          )
        }

        elements.forEach { element ->
          when (element) {
            is IBlockElement -> document.add(element)
            is Image -> document.add(element)
            is HtmlPageBreak -> document.add(AreaBreak(AreaBreakType.NEXT_PAGE))
            else -> {
              throw SubjectAccessRequestException(
                "Unsupported element type found ${element.javaClass}, SAR ${pdfRenderRequest.subjectAccessRequest.id}",
              )
            }
          }
        }
        ServiceHtmlStats(elementCount = elements.size)
      }
    }
  }
}
