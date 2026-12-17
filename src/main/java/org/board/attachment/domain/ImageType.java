package org.board.attachment.domain;

import java.util.Arrays;
import java.util.Optional;

/**
 * 받는 이미지 형식(docs/42). 확장자나 요청의 Content-Type이 아니라 파일 앞부분(매직 바이트)으로 가린다.
 * SVG는 스크립트를 담을 수 있어 받지 않는다(텍스트라 여기 어느 형식에도 맞지 않는다).
 */
public enum ImageType {

    JPEG("image/jpeg"),
    PNG("image/png"),
    GIF("image/gif"),
    WEBP("image/webp");

    /** 형식을 가리는 데 필요한 앞부분 길이(WebP의 "RIFF....WEBP"). */
    public static final int HEADER_LENGTH = 12;

    private final String contentType;

    ImageType(String contentType) {
        this.contentType = contentType;
    }

    public String getContentType() {
        return contentType;
    }

    /** head는 파일의 앞부분(짧으면 파일 전체). 맞는 형식이 없으면 빈 값. */
    public static Optional<ImageType> detect(byte[] head) {
        return Arrays.stream(values()).filter(type -> type.matches(head)).findFirst();
    }

    private boolean matches(byte[] head) {
        return switch (this) {
            case JPEG -> startsWith(head, 0, 0xFF, 0xD8, 0xFF);
            case PNG -> startsWith(head, 0, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A);
            case GIF -> startsWith(head, 0, 'G', 'I', 'F', '8', '7', 'a') || startsWith(head, 0, 'G', 'I', 'F', '8', '9', 'a');
            case WEBP -> startsWith(head, 0, 'R', 'I', 'F', 'F') && startsWith(head, 8, 'W', 'E', 'B', 'P');
        };
    }

    private static boolean startsWith(byte[] head, int offset, int... expected) {
        if (head.length < offset + expected.length) {
            return false;
        }
        for (int i = 0; i < expected.length; i++) {
            if ((head[offset + i] & 0xFF) != expected[i]) {
                return false;
            }
        }
        return true;
    }
}
