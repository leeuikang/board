package org.board.attachment.domain;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class ImageTypeTest {

    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D};
    static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10, 'J', 'F', 'I', 'F'};

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    @Test
    void 매직_바이트로_네_가지_이미지를_가린다() {
        assertThat(ImageType.detect(PNG)).contains(ImageType.PNG);
        assertThat(ImageType.detect(JPEG)).contains(ImageType.JPEG);
        assertThat(ImageType.detect(ascii("GIF89a\u0001\u0000"))).contains(ImageType.GIF);
        assertThat(ImageType.detect(ascii("GIF87a\u0001\u0000"))).contains(ImageType.GIF);
        assertThat(ImageType.detect(ascii("RIFF$\u0000\u0000\u0000WEBPVP8 "))).contains(ImageType.WEBP);
    }

    @Test
    void SVG_텍스트_다른_RIFF_형식_짧은_파일은_받지_않는다() {
        assertThat(ImageType.detect(ascii("<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>")))
                .isEmpty();
        assertThat(ImageType.detect(ascii("<?xml version=\"1.0\"?><svg/>"))).isEmpty();
        assertThat(ImageType.detect(ascii("hello, world"))).isEmpty();
        assertThat(ImageType.detect(ascii("RIFF$\u0000\u0000\u0000WAVEfmt "))).isEmpty(); // WAV
        assertThat(ImageType.detect(ascii("%PDF-1.7"))).isEmpty();
        assertThat(ImageType.detect(new byte[]{(byte) 0xFF, (byte) 0xD8})).isEmpty();
        assertThat(ImageType.detect(ascii("RIFF$\u0000"))).isEmpty();
    }
}
