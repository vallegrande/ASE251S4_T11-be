package pe.edu.vallegrande.agrimarket.util;

import java.util.List;

public final class PdfGenerator {

    private PdfGenerator() {
    }

    public static byte[] write(String title, String[] headers, List<String[]> rows) {
        String html = PdfReportHtmlRenderer.render(title, headers, rows);
        return PdfDocumentRenderer.render(html);
    }
}
