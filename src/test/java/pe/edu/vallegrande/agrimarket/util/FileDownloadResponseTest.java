package pe.edu.vallegrande.agrimarket.util;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FileDownloadResponseTest {

    @Test
    void buildsExcelDownloadResponse() {
        var response = FileDownloadResponse.excel(new byte[] {1}, "clientes-activos");

        assertEquals("attachment; filename=\"clientes-activos.xlsx\"",
                response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION));
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                response.getHeaders().getContentType().toString());
    }

    @Test
    void buildsPdfDownloadResponse() {
        var response = FileDownloadResponse.pdf(new byte[] {1}, "productos");

        assertEquals("attachment; filename=\"productos.pdf\"",
                response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION));
        assertEquals(MediaType.APPLICATION_PDF, response.getHeaders().getContentType());
    }
}
