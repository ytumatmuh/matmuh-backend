package com.matmuh.matmuhsite.core.helpers;

import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;

import java.util.Locale;

// İstemcinin bildirdiği tür güvenilmez: text/html diye gönderilen notes.pdf tarayıcıda sayfa olarak
// açılıyordu. Tür, yüklemede doğrulanan uzantıdan gelir.
public final class ContentTypes {

    private ContentTypes() {}

    public static String of(String fileName) {
        if (fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(".md")) {
            return MediaType.TEXT_MARKDOWN_VALUE;
        }
        return MediaTypeFactory.getMediaType(fileName)
                .orElse(MediaType.APPLICATION_OCTET_STREAM)
                .toString();
    }
}
