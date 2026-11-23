package pe.edu.vallegrande.agrimarket.util;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

public final class FileDownloadResponse {

    public static final String EXCEL_EXTENSION = "xlsx";
    public static final String PDF_EXTENSION = "pdf";
    private static final MediaType EXCEL_MEDIA_TYPE = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private FileDownloadResponse() {
    }

    public static ResponseEntity<Resource> excel(byte[] content, String filename) {
        return attachment(content, filename + "." + EXCEL_EXTENSION, EXCEL_MEDIA_TYPE);
    }

    public static ResponseEntity<Resource> pdf(byte[] content, String filename) {
        return attachment(content, filename + "." + PDF_EXTENSION, MediaType.APPLICATION_PDF);
    }

    private static ResponseEntity<Resource> attachment(
            byte[] content, String filename, MediaType mediaType) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(mediaType)
                .body(new ByteArrayResource(content));
    }
}
