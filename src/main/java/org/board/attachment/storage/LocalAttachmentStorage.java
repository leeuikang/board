package org.board.attachment.storage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** 설정한 폴더(board.attachment.dir)에 파일을 둔다. 서버가 여러 대가 되면 공유 저장소가 필요하다. */
@Component
public class LocalAttachmentStorage implements AttachmentStorage {

    private final Path dir;

    public LocalAttachmentStorage(@Value("${board.attachment.dir}") String dir) throws IOException {
        this.dir = Files.createDirectories(Path.of(dir));
    }

    @Override
    public void store(String name, InputStream content) {
        try (content) {
            Files.copy(content, dir.resolve(name));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public Resource load(String name) {
        return new FileSystemResource(dir.resolve(name));
    }

    @Override
    public void delete(String name) {
        try {
            Files.deleteIfExists(dir.resolve(name));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
