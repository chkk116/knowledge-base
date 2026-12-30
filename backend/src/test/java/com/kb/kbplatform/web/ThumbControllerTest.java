package com.kb.kbplatform.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 缩略图公开接口安全回归：封堵私信私有附件（uploads/dm/**）绕过与非图片文件直出。
 */
class ThumbControllerTest {

    @TempDir
    Path tempDir;

    private Path uploadDir;
    private ThumbController controller;

    @BeforeEach
    void setUp() throws Exception {
        uploadDir = tempDir.resolve("uploads");
        Path thumbDir = tempDir.resolve("thumbs");
        Files.createDirectories(uploadDir.resolve("dm/202612"));
        Files.createDirectories(uploadDir.resolve("202612"));
        Files.createDirectories(thumbDir);

        BufferedImage img = new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB);
        ImageIO.write(img, "png", uploadDir.resolve("dm/202612/secret.png").toFile());
        ImageIO.write(img, "png", uploadDir.resolve("202612/ok.png").toFile());
        ImageIO.write(img, "png", tempDir.resolve("outside.png").toFile());
        Files.writeString(uploadDir.resolve("202612/icon.svg"), "<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>", StandardCharsets.UTF_8);
        Files.writeString(uploadDir.resolve("202612/note.html"), "<script>alert(1)</script>", StandardCharsets.UTF_8);
        Files.writeString(uploadDir.resolve("202612/file.pdf"), "%PDF-1.4", StandardCharsets.UTF_8);

        controller = new ThumbController();
        ReflectionTestUtils.setField(controller, "uploadDir", uploadDir.toString());
        ReflectionTestUtils.setField(controller, "thumbDir", thumbDir.toString());
    }

    @Test
    void blocksPrivateDmAttachmentsAndTraversalAndNonImages() {
        assertEquals(HttpStatus.NOT_FOUND, controller.thumb("dm/202612/secret.png", 240).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, controller.thumb("/dm/202612/secret.png", 240).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, controller.thumb("dm\\202612\\secret.png", 240).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, controller.thumb("202612/../dm/202612/secret.png", 240).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, controller.thumb("../outside.png", 240).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, controller.thumb("202612/note.html", 240).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, controller.thumb("202612/file.pdf", 240).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, controller.thumb("", 240).getStatusCode());
    }

    @Test
    void servesAllowedImagesWithNosniffAndSvgSandbox() {
        ResponseEntity<byte[]> png = controller.thumb("202612/ok.png", 240);
        assertEquals(HttpStatus.OK, png.getStatusCode());
        assertEquals("image/png", png.getHeaders().getContentType().toString());
        assertEquals("nosniff", png.getHeaders().getFirst("X-Content-Type-Options"));

        ResponseEntity<byte[]> svg = controller.thumb("202612/icon.svg", 240);
        assertEquals(HttpStatus.OK, svg.getStatusCode());
        assertEquals("image/svg+xml", svg.getHeaders().getContentType().toString());
        assertEquals("sandbox", svg.getHeaders().getFirst("Content-Security-Policy"));
        assertEquals("nosniff", svg.getHeaders().getFirst("X-Content-Type-Options"));
    }
}
