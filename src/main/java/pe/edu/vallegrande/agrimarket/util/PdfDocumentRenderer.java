package pe.edu.vallegrande.agrimarket.util;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import pe.edu.vallegrande.agrimarket.exception.PdfGenerationException;

import java.io.ByteArrayOutputStream;

final class PdfDocumentRenderer {

    private PdfDocumentRenderer() {
    }

    static byte[] render(String html) {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            new PdfRendererBuilder()
                    .useFastMode()
                    .withHtmlContent(html, null)
                    .toStream(output)
                    .run();
            return output.toByteArray();
        } catch (Exception exception) {
            throw new PdfGenerationException("No se pudo generar el documento PDF", exception);
        }
    }
}
