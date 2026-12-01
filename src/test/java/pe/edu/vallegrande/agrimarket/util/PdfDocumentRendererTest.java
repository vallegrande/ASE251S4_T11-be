package pe.edu.vallegrande.agrimarket.util;

import org.junit.jupiter.api.Test;
import pe.edu.vallegrande.agrimarket.exception.PdfGenerationException;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PdfDocumentRendererTest {

    @Test
    void includesTheUnderlyingCauseInPdfGenerationErrors() {
        PdfGenerationException exception = assertThrows(
                PdfGenerationException.class, () -> PdfDocumentRenderer.render(null));

        assertNotNull(exception.getCause());
        assertTrue(exception.getMessage().contains(exception.getCause().getClass().getSimpleName()));
    }
}
