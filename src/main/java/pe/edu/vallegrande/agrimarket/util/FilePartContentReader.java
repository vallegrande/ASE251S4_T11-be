package pe.edu.vallegrande.agrimarket.util;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.codec.multipart.FilePart;
import reactor.core.publisher.Mono;

public final class FilePartContentReader {

    private static final byte[] EMPTY_CONTENT = new byte[0];

    private FilePartContentReader() {
    }

    public static Mono<byte[]> readBytes(FilePart file) {
        return DataBufferUtils.join(file.content())
                .map(FilePartContentReader::copyAndRelease)
                .defaultIfEmpty(EMPTY_CONTENT);
    }

    private static byte[] copyAndRelease(DataBuffer dataBuffer) {
        try {
            byte[] content = new byte[dataBuffer.readableByteCount()];
            dataBuffer.read(content);
            return content;
        } finally {
            DataBufferUtils.release(dataBuffer);
        }
    }
}
