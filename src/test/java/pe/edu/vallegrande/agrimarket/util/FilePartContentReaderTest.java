package pe.edu.vallegrande.agrimarket.util;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.codec.multipart.FilePart;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FilePartContentReaderTest {

    @Test
    void copiesUploadedFileBytes() {
        FilePart file = mock(FilePart.class);
        when(file.content()).thenReturn(Flux.just(
                DefaultDataBufferFactory.sharedInstance.wrap(new byte[] {1, 2, 3})));

        StepVerifier.create(FilePartContentReader.readBytes(file))
                .assertNext(bytes -> assertArrayEquals(new byte[] {1, 2, 3}, bytes))
                .verifyComplete();
    }

    @Test
    void returnsEmptyBytesWhenUploadHasNoContent() {
        FilePart file = mock(FilePart.class);
        when(file.content()).thenReturn(Flux.<DataBuffer>empty());

        StepVerifier.create(FilePartContentReader.readBytes(file))
                .assertNext(bytes -> assertArrayEquals(new byte[0], bytes))
                .verifyComplete();
    }
}
