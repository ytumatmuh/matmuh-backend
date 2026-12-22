package com.matmuh.matmuhsite.core.utilities.preview;

import com.matmuh.matmuhsite.core.properties.PreviewProperties;
import com.matmuh.matmuhsite.core.utilities.storage.StorageService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DocumentPreviewServiceTest {

    private final AtomicInteger conversions = new AtomicInteger();
    private final CountDownLatch started = new CountDownLatch(1);
    private final CountDownLatch finish = new CountDownLatch(1);
    private final StorageService storageService = mock(StorageService.class);
    private HttpServer converter;
    private DocumentPreviewService service;

    @BeforeEach
    void startConverter() throws Exception {
        converter = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        converter.setExecutor(Executors.newCachedThreadPool());
        converter.createContext("/", exchange -> {
            conversions.incrementAndGet();
            started.countDown();
            await(finish);
            var pdf = new byte[]{'%', 'P', 'D', 'F'};
            exchange.sendResponseHeaders(200, pdf.length);
            exchange.getResponseBody().write(pdf);
            exchange.close();
        });
        converter.start();

        var properties = new PreviewProperties();
        properties.setConverterUrl("http://127.0.0.1:" + converter.getAddress().getPort());
        properties.setMaxConcurrent(1);
        properties.setQueueSeconds(1);
        service = new DocumentPreviewService(properties, storageService);
        when(storageService.uploadFile(any(), anyString(), any(), any())).thenReturn("files/preview.pdf");
    }

    @AfterEach
    void stopConverter() {
        finish.countDown();
        converter.stop(0);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(20, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // Dönüştürücü doluyken gelen belge sınırlı süre bekler, sonra önizlemesiz kaydedilir;
    // sıra boşalınca yenisi yine dönüşür.
    @Test
    void waitsABoundedTimeForABusyConverterThenGivesUp() throws Exception {
        var first = CompletableFuture.supplyAsync(() -> service.createPdfPreview(new byte[]{1}, "a.docx"));
        assertTrue(started.await(10, TimeUnit.SECONDS));

        assertNull(CompletableFuture.supplyAsync(() -> service.createPdfPreview(new byte[]{1}, "b.docx"))
                .get(10, TimeUnit.SECONDS));
        assertEquals(1, conversions.get());

        finish.countDown();
        assertEquals("files/preview.pdf", first.get(10, TimeUnit.SECONDS));
        assertEquals("files/preview.pdf", service.createPdfPreview(new byte[]{1}, "c.docx"));
    }
}
