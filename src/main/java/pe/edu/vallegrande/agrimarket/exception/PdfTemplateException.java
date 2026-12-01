package pe.edu.vallegrande.agrimarket.exception;

public class PdfTemplateException extends RuntimeException {

    public PdfTemplateException(String message) {
        super(message);
    }

    public PdfTemplateException(String message, Throwable cause) {
        super(message, cause);
    }
}
