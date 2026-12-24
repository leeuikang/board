package org.board.attachment.storage;

import org.board.attachment.domain.ImageType;
import org.board.global.exception.BusinessException;
import org.board.global.exception.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.UUID;

/**
 * 올린 이미지의 확인과, DB 트랜잭션에 맞춘 디스크 쓰기·지우기. 첨부(docs/42)와 프로필 이미지(docs/53)가 함께 쓴다.
 * 쓰기·지우기는 트랜잭션 안에서 부른다.
 */
@Component
public class ImageFiles {

    private static final Logger log = LoggerFactory.getLogger(ImageFiles.class);

    private final AttachmentStorage storage;

    public ImageFiles(AttachmentStorage storage) {
        this.storage = storage;
    }

    /** 빈 파일·크기·형식(매직 바이트)을 확인하고 형식을 돌려준다. */
    public ImageType check(MultipartFile file, long maxFileSize) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.EMPTY_ATTACHMENT);
        }
        if (file.getSize() > maxFileSize) { // multipart 설정이 먼저 막지만, 설정과 무관하게 한 번 더 본다
            throw new BusinessException(ErrorCode.ATTACHMENT_TOO_LARGE);
        }
        return ImageType.detect(head(file))
                .orElseThrow(() -> new BusinessException(ErrorCode.UNSUPPORTED_ATTACHMENT_TYPE));
    }

    /** 서버가 만든 이름(UUID)으로 디스크에 쓰고 그 이름을 돌려준다. 트랜잭션이 롤백되면 쓴 파일을 바로 지운다. */
    public String store(MultipartFile file) {
        String storedName = UUID.randomUUID().toString(); // 원래 이름은 경로에 쓰지 않는다
        // 쓰다가 실패해 일부만 남은 파일도 지우도록 쓰기 전에 등록한다
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) { // 결과를 모르면(UNKNOWN) 남긴다: 커밋됐다면 파일 없는 행이 된다
                    deleteQuietly(storedName);
                }
            }
        });
        try {
            storage.store(storedName, file.getInputStream());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return storedName;
    }

    /**
     * 디스크 삭제는 되돌릴 수 없어 커밋된 뒤에만 한다. 실패하면 행 없는 파일이 남는다(docs/42의 정리 범위).
     */
    public void deleteAfterCommit(List<String> storedNames) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                storedNames.forEach(ImageFiles.this::deleteQuietly);
            }
        });
    }

    private void deleteQuietly(String storedName) {
        try {
            storage.delete(storedName);
        } catch (RuntimeException e) {
            log.warn("이미지 파일 {}을(를) 디스크에서 지우지 못했습니다.", storedName, e);
        }
    }

    private static byte[] head(MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            return in.readNBytes(ImageType.HEADER_LENGTH);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
