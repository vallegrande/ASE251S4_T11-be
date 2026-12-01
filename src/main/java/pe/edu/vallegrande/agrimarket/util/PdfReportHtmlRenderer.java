package pe.edu.vallegrande.agrimarket.util;

import pe.edu.vallegrande.agrimarket.exception.PdfTemplateException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;

final class PdfReportHtmlRenderer {

    private static final String TEMPLATE_PATH = "/templates/report.html";
    private static final String TITLE_PLACEHOLDER = "{{title}}";
    private static final String GENERATED_AT_PLACEHOLDER = "{{generatedAt}}";
    private static final String RECORD_COUNT_PLACEHOLDER = "{{recordCount}}";
    private static final String RECORD_LABEL_PLACEHOLDER = "{{recordLabel}}";
    private static final String TABLE_HEADERS_PLACEHOLDER = "{{tableHeaders}}";
    private static final String TABLE_ROWS_PLACEHOLDER = "{{tableRows}}";
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private PdfReportHtmlRenderer() {
    }

    static String render(String title, String[] headers, List<String[]> rows) {
        validateReport(title, headers, rows);
        return loadTemplate()
                .replace(TITLE_PLACEHOLDER, escapeHtml(title))
                .replace(GENERATED_AT_PLACEHOLDER, LocalDateTime.now().format(TIMESTAMP))
                .replace(RECORD_COUNT_PLACEHOLDER, Integer.toString(rows.size()))
                .replace(RECORD_LABEL_PLACEHOLDER, rows.size() == 1 ? "registro" : "registros")
                .replace(TABLE_HEADERS_PLACEHOLDER, renderHeaders(headers))
                .replace(TABLE_ROWS_PLACEHOLDER, renderRows(headers.length, rows));
    }

    private static void validateReport(String title, String[] headers, List<String[]> rows) {
        Objects.requireNonNull(title, "title no puede ser null");
        Objects.requireNonNull(headers, "headers no puede ser null");
        Objects.requireNonNull(rows, "rows no puede ser null");
        if (headers.length == 0) {
            throw new IllegalArgumentException("El reporte debe tener al menos una columna");
        }
    }

    private static String loadTemplate() {
        try (InputStream input = PdfReportHtmlRenderer.class.getResourceAsStream(TEMPLATE_PATH)) {
            if (input == null) {
                throw new PdfTemplateException("No se encontró la plantilla PDF: " + TEMPLATE_PATH);
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new PdfTemplateException("No se pudo leer la plantilla PDF", exception);
        }
    }

    private static String renderHeaders(String[] headers) {
        StringBuilder html = new StringBuilder();
        for (String header : headers) {
            html.append("<th>").append(escapeHtml(header)).append("</th>");
        }
        return html.toString();
    }

    private static String renderRows(int columnCount, List<String[]> rows) {
        StringBuilder html = new StringBuilder();
        for (String[] row : rows) {
            html.append("<tr>");
            for (int index = 0; index < columnCount; index++) {
                String value = index < row.length && row[index] != null ? row[index] : "";
                html.append("<td>").append(escapeHtml(value)).append("</td>");
            }
            html.append("</tr>");
        }
        return html.toString();
    }

    private static String escapeHtml(String value) {
        return value == null ? "" : value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
