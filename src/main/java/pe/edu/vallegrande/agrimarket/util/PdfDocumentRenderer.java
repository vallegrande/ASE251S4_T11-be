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
            throw new PdfGenerationException(describeFailure(exception), exception);
        }
    }

    private static String describeFailure(Exception exception) {
        String causeMessage = exception.getMessage();
        String causeDetails = exception.getClass().getSimpleName()
                + (causeMessage == null || causeMessage.isBlank() ? "" : ": " + causeMessage);
        return "No se pudo generar el documento PDF. Causa: " + causeDetails;
    }
}
