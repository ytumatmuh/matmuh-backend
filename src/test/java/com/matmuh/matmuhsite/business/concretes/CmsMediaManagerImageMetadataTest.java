package com.matmuh.matmuhsite.business.concretes;

import com.matmuh.matmuhsite.core.helpers.StorageUrlResolver;
import com.matmuh.matmuhsite.core.helpers.UploadValidator;
import com.matmuh.matmuhsite.core.properties.StudentPortalProperties;
import com.matmuh.matmuhsite.core.properties.UploadProperties;
import com.matmuh.matmuhsite.core.utilities.preview.DocumentPreviewService;
import com.matmuh.matmuhsite.core.utilities.storage.FolderType;
import com.matmuh.matmuhsite.core.utilities.storage.StorageService;
import com.matmuh.matmuhsite.dataAccess.abstracts.FileDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.ImageDao;
import com.matmuh.matmuhsite.entities.File;
import com.matmuh.matmuhsite.entities.Image;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

// images/ herkese açık: telefondan yüklenen fotoğrafın konumu ve cihaz bilgisi de yayımlanıyordu.
// src/test/resources/images altındaki dosyalar GPS, cihaz, kişi ve yorum alanı taşır (yön 6).
class CmsMediaManagerImageMetadataTest {

    // Etiket 0x0112 (yön), SHORT, 6: temizlenen dosyada kalmasına izin verilen tek EXIF.
    private static final byte[] ORIENTATION_6 = HexFormat.of()
            .parseHex("4d4d002a00000008000101120003000000010006000000000000");

    private final StorageService storageService = mock(StorageService.class);
    private final ImageDao imageDao = mock(ImageDao.class);
    private final FileDao fileDao = mock(FileDao.class);
    private final CmsMediaManager manager = new CmsMediaManager(storageService, mock(StorageUrlResolver.class),
            new UploadValidator(new UploadProperties()), mock(DocumentPreviewService.class),
            fileDao, imageDao, new StudentPortalProperties());

    private static byte[] fixture(String name) throws IOException {
        try (var stream = CmsMediaManagerImageMetadataTest.class.getResourceAsStream("/images/" + name)) {
            return stream.readAllBytes();
        }
    }

    private byte[] stored(String name, byte[] uploaded) {
        manager.upload(new MockMultipartFile("file", name, "application/octet-stream", uploaded), true);

        var bytes = ArgumentCaptor.forClass(byte[].class);
        verify(storageService).uploadFile(bytes.capture(), anyString(), any(), eq(FolderType.IMAGE));
        var row = ArgumentCaptor.forClass(Image.class);
        verify(imageDao).save(row.capture());
        assertEquals(bytes.getValue().length, row.getValue().getFileSize());
        return bytes.getValue();
    }

    private static int count(byte[] haystack, byte[] needle) {
        var found = 0;
        for (var i = 0; i + needle.length <= haystack.length; i++) {
            if (Arrays.equals(haystack, i, i + needle.length, needle, 0, needle.length)) {
                found++;
            }
        }
        return found;
    }

    private static int count(byte[] haystack, String needle) {
        return count(haystack, needle.getBytes(StandardCharsets.ISO_8859_1));
    }

    private static List<BufferedImage> frames(String format, byte[] image) throws IOException {
        var reader = ImageIO.getImageReadersByFormatName(format).next();
        reader.setInput(ImageIO.createImageInputStream(new ByteArrayInputStream(image)));
        var frames = new ArrayList<BufferedImage>();
        for (var i = 0; i < reader.getNumImages(true); i++) {
            frames.add(reader.read(i));
        }
        return frames;
    }

    private static void assertSamePixels(String format, byte[] expected, byte[] actual) throws IOException {
        var before = frames(format, expected);
        var after = frames(format, actual);
        assertEquals(before.size(), after.size());
        for (var i = 0; i < before.size(); i++) {
            var a = before.get(i);
            var b = after.get(i);
            assertArrayEquals(a.getRGB(0, 0, a.getWidth(), a.getHeight(), null, 0, a.getWidth()),
                    b.getRGB(0, 0, b.getWidth(), b.getHeight(), null, 0, b.getWidth()));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"photo.jpg", "photo.png", "photo.webp", "animated.gif", "animated.webp"})
    void personalMetadataIsNotStored(String name) throws IOException {
        var original = fixture(name);
        assertTrue(count(original, "Fixture") > 0);

        var stored = stored(name, original);

        assertEquals(0, count(stored, "Fixture"));
        assertEquals(0, count(stored, "GPS"));
        assertEquals(0, count(stored, "http://ns.adobe.com"));
        assertTrue(stored.length < original.length);
    }

    @Test
    void jpegKeepsItsPixelsAndOrientation() throws IOException {
        var original = fixture("photo.jpg");

        var stored = stored("photo.jpg", original);

        assertSamePixels("jpeg", original, stored);
        assertEquals(1, count(stored, "Exif\0\0"));
        assertEquals(1, count(stored, ORIENTATION_6));
    }

    // iPhone/Samsung dosya sonunun arkasına kendi EXIF'i olan ikinci bir görsel ekliyor.
    @Test
    void whatPhonesAppendAfterTheJpegIsDropped() throws IOException {
        var original = fixture("photo.jpg");
        var twice = new ByteArrayOutputStream();
        twice.write(original);
        twice.write(original);

        var stored = stored("photo.jpg", twice.toByteArray());

        assertEquals(0, count(stored, "Fixture"));
        assertSamePixels("jpeg", original, stored);
    }

    @Test
    void pngKeepsItsTransparencyAndOrientation() throws IOException {
        var original = fixture("photo.png");

        var stored = stored("photo.png", original);

        assertSamePixels("png", original, stored);
        assertEquals(0, frames("png", stored).get(0).getRGB(47, 31) >>> 24);
        assertEquals(1, count(stored, ORIENTATION_6));
    }

    @Test
    void gifKeepsItsAnimation() throws IOException {
        var original = fixture("animated.gif");

        var stored = stored("animated.gif", original);

        assertEquals(3, frames("gif", stored).size());
        assertSamePixels("gif", original, stored);
        assertEquals(1, count(stored, "NETSCAPE2.0"));
        assertEquals(3, count(stored, new byte[]{0x21, (byte) 0xF9, 4, 5, 20, 0}));
    }

    @Test
    void webpKeepsItsOrientation() throws IOException {
        var photo = stored("photo.webp", fixture("photo.webp"));

        assertEquals(1, count(photo, "VP8L"));
        assertEquals(1, count(photo, ORIENTATION_6));
        assertEquals(0x08, photo[20] & 0x0C);
        assertEquals(photo.length - 8, ByteBuffer.wrap(photo).order(ByteOrder.LITTLE_ENDIAN).getInt(4));
    }

    @Test
    void animatedWebpKeepsItsFrames() throws IOException {
        var stored = stored("animated.webp", fixture("animated.webp"));

        assertEquals(3, count(stored, "ANMF"));
        assertEquals(1, count(stored, "ANIM"));
        assertEquals(0, stored[20] & 0x0C);
        assertEquals(stored.length - 8, ByteBuffer.wrap(stored).order(ByteOrder.LITTLE_ENDIAN).getInt(4));
    }

    // Bugün yüklenebilen hiçbir dosya reddedilmesin: temizlenemeyen olduğu gibi saklanır.
    @Test
    void unreadableImageIsStoredAsReceived() throws IOException {
        var truncated = Arrays.copyOf(fixture("photo.png"), 200);

        assertArrayEquals(truncated, stored("bozuk.png", truncated));
    }

    @Test
    void documentsAreNotTouched() {
        var pdf = "%PDF-1.7 FixturePerson".getBytes(StandardCharsets.ISO_8859_1);

        manager.upload(new MockMultipartFile("file", "form.pdf", "application/pdf", pdf), true);

        verify(storageService).uploadFile(eq(pdf), eq("form.pdf"), any(), eq(FolderType.PUBLIC_FILE));
        var row = ArgumentCaptor.forClass(File.class);
        verify(fileDao).save(row.capture());
        assertEquals(pdf.length, row.getValue().getFileSize());
    }
}
