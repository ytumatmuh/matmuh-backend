package com.matmuh.matmuhsite.business.concretes;

import com.matmuh.matmuhsite.business.abstracts.SecurityService;
import com.matmuh.matmuhsite.core.helpers.ContentTypes;
import com.matmuh.matmuhsite.core.helpers.StorageUrlResolver;
import com.matmuh.matmuhsite.core.helpers.UploadValidator;
import com.matmuh.matmuhsite.core.properties.StudentPortalProperties;
import com.matmuh.matmuhsite.core.properties.UploadProperties;
import com.matmuh.matmuhsite.core.utilities.preview.DocumentPreviewService;
import com.matmuh.matmuhsite.core.utilities.storage.StorageService;
import com.matmuh.matmuhsite.dataAccess.abstracts.FileDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.ImageDao;
import com.matmuh.matmuhsite.entities.File;
import com.matmuh.matmuhsite.entities.Image;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import java.util.LinkedHashSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

// text/html diye gönderilen notes.pdf depoda HTML olarak duruyor ve tarayıcıda sayfa olarak açılıyordu.
class UploadContentTypeTest {

    private final StorageService storageService = mock(StorageService.class);
    private final UploadProperties limits = new UploadProperties();
    private final UploadValidator validator = new UploadValidator(limits);
    private final FileDao fileDao = mock(FileDao.class);
    private final ImageDao imageDao = mock(ImageDao.class);

    private static MockMultipartFile html(String name) {
        return new MockMultipartFile("file", name, "text/html", "<script>alert(1)</script>".getBytes());
    }

    @Test
    void noteFileTypeComesFromTheExtension() {
        var manager = new FileManager(mock(SecurityService.class), fileDao, storageService, validator);

        var stored = manager.storeFile(html("notes.PDF"));

        verify(storageService).uploadFile(any(), anyString(), eq("application/pdf"), any());
        assertEquals("application/pdf", stored.getFileType());
    }

    @Test
    void cmsFileTypeComesFromTheExtension() {
        var manager = new CmsMediaManager(storageService, mock(StorageUrlResolver.class), validator,
                mock(DocumentPreviewService.class), fileDao, imageDao, new StudentPortalProperties());

        manager.upload(html("form.docx"), true);
        manager.upload(html("afis.png"), true);

        var word = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
        verify(storageService).uploadFile(any(), eq("form.docx"), eq(word), any());
        verify(storageService).uploadFile(any(), eq("afis.png"), eq("image/png"), any());
        var file = ArgumentCaptor.forClass(File.class);
        verify(fileDao).save(file.capture());
        assertEquals(word, file.getValue().getFileType());
        var image = ArgumentCaptor.forClass(Image.class);
        verify(imageDao).save(image.capture());
        assertEquals("image/png", image.getValue().getFileType());
    }

    @Test
    void everyAllowedExtensionHasItsOwnType() {
        var extensions = new LinkedHashSet<>(limits.getFileExtensions());
        extensions.addAll(limits.getPublicFileExtensions());
        extensions.addAll(limits.getImageExtensions());

        for (var extension : extensions) {
            assertNotEquals("application/octet-stream", ContentTypes.of("dosya." + extension), extension);
        }
        assertEquals("application/octet-stream", ContentTypes.of("dosya.bilinmeyen"));
    }
}
