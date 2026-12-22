package com.matmuh.matmuhsite.business.concretes;

import com.matmuh.matmuhsite.core.properties.UploadProperties;
import com.matmuh.matmuhsite.core.security.JwtService;
import com.matmuh.matmuhsite.core.utilities.preview.DocumentPreviewService;
import com.matmuh.matmuhsite.core.utilities.storage.StorageService;
import com.matmuh.matmuhsite.dataAccess.abstracts.UserDao;
import com.matmuh.matmuhsite.entities.Role;
import com.matmuh.matmuhsite.entities.User;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

// Havuzda tek bağlantı var: istek S3'ü ya da ofis dönüştürücüsünü beklerken bağlantıyı tutuyorsa
// o sırada başka iş parçacığından gelen sorgu zaman aşımına düşer. Gerçek filtre zinciri ve
// open-in-view ile, çünkü bağlantıyı istek boyunca tutan ikisinin birleşimiydi.
@SpringBootTest(properties = {
        "spring.datasource.hikari.maximum-pool-size=1",
        "spring.datasource.hikari.connection-timeout=2000"})
class LectureNoteUploadTest {

    private static final String FILE_KEY = "files/note.docx";
    private static final String PREVIEW_KEY = "files/note.pdf";
    private static final int PARALLEL = 8;

    @Autowired
    WebApplicationContext context;

    @Autowired
    @Qualifier("springSecurityFilterChain")
    Filter securityFilterChain;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    UserDao userDao;

    @Autowired
    JwtService jwtService;

    @Autowired
    UploadProperties limits;

    @Autowired
    HikariDataSource pool;

    @MockitoBean
    StorageService storageService;

    @MockitoBean
    DocumentPreviewService previewService;

    MockMvc mvc;
    UUID uploader;
    String token;
    UUID lecture;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
        var user = userDao.save(User.builder()
                .email("upload-" + UUID.randomUUID() + "@std.yildiz.edu.tr")
                .firstName("Not")
                .lastName("Yukleyen")
                .authorities(Set.of(Role.ROLE_USER, Role.ROLE_ADMIN))
                .build());
        uploader = user.getId();
        token = jwtService.generateToken(user);
        lecture = UUID.randomUUID();
        jdbc.update("INSERT INTO lectures (id, is_deleted, created_at, updated_at, code, name, slug, weekly_hours, local_credit, version) "
                        + "VALUES (?, false, now(), now(), ?, 'Yükleme', ?, 0, 0, 0)",
                lecture, "UPL" + lecture.toString().substring(0, 8), "upload-" + lecture);

        when(storageService.uploadFile(any(), anyString(), any(), any())).thenReturn(FILE_KEY);
        when(previewService.createPdfPreview(any(), anyString())).thenReturn(PREVIEW_KEY);
        doCallRealMethod().when(storageService).discard(any());
    }

    @AfterEach
    void cleanUp() {
        limits.setMaxPendingNotesPerUser(10);
        limits.setMaxDailyNotesPerUser(100);
        pool.setMaximumPoolSize(1);
        pool.getHikariPoolMXBean().softEvictConnections();
        jdbc.update("DELETE FROM lecture_notes WHERE lecture_id = ?", lecture);
        jdbc.update("DELETE FROM media WHERE created_by_id = ?", uploader);
        jdbc.update("DELETE FROM lectures WHERE id = ?", lecture);
        jdbc.update("DELETE FROM authorities WHERE user_id = ?", uploader);
        jdbc.update("DELETE FROM users WHERE id = ?", uploader);
    }

    private MockHttpServletResponse upload(String title) throws Exception {
        var data = new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE,
                ("{\"title\":\"" + title + "\"}").getBytes(StandardCharsets.UTF_8));
        return mvc.perform(multipart("/api/lectures/" + lecture + "/notes")
                        .file(data)
                        .file(new MockMultipartFile("file", "not.docx", "application/octet-stream", new byte[]{1, 2, 3}))
                        .header("Authorization", "Bearer " + token))
                .andReturn().getResponse();
    }

    private Integer queryFromAnotherThread() throws Exception {
        return CompletableFuture.supplyAsync(() -> jdbc.queryForObject("SELECT 1", Integer.class))
                .get(10, TimeUnit.SECONDS);
    }

    private Object answerAfterQuery(InvocationOnMock call, String key) throws Exception {
        assertEquals(1, queryFromAnotherThread());
        return key;
    }

    private int notes() {
        return jdbc.queryForObject("SELECT count(*) FROM lecture_notes WHERE lecture_id = ?", Integer.class, lecture);
    }

    @Test
    void noConnectionIsHeldWhileStorageAndConverterAreSlow() throws Exception {
        when(storageService.uploadFile(any(), anyString(), any(), any())).thenAnswer(call -> answerAfterQuery(call, FILE_KEY));
        when(previewService.createPdfPreview(any(), anyString())).thenAnswer(call -> answerAfterQuery(call, PREVIEW_KEY));

        var response = upload("Hafta 1");

        assertEquals(201, response.getStatus(), response.getContentAsString());
        var row = jdbc.queryForMap("SELECT n.preview_url, n.created_by_id, m.file_url, m.created_by_id AS file_owner "
                + "FROM lecture_notes n JOIN media m ON m.id = n.file_id WHERE n.lecture_id = ?", lecture);
        assertEquals(PREVIEW_KEY, row.get("preview_url"));
        assertEquals(FILE_KEY, row.get("file_url"));
        assertEquals(uploader, row.get("created_by_id"));
        assertEquals(uploader, row.get("file_owner"));
    }

    @Test
    void cmsUploadHoldsNoConnectionEither() throws Exception {
        when(storageService.uploadFile(any(), anyString(), any(), any())).thenAnswer(call -> answerAfterQuery(call, "public/form.docx"));

        var response = mvc.perform(multipart("/api/cms/media")
                        .file(new MockMultipartFile("file", "form.docx", "application/octet-stream", new byte[]{1, 2, 3}))
                        .header("Authorization", "Bearer " + token))
                .andReturn().getResponse();

        assertEquals(200, response.getStatus(), response.getContentAsString());
    }

    // Başlık kolonu 255 karakter: satır yazılamaz, yüklenen iki nesne kovadan silinir.
    @Test
    void objectsAreRemovedWhenTheRowCannotBeSaved() throws Exception {
        var response = upload("x".repeat(300));

        assertEquals(0, notes());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM media WHERE created_by_id = ?", Integer.class, uploader));
        assertEquals(true, response.getStatus() >= 400);
        verify(storageService).deleteFile(FILE_KEY);
        verify(storageService).deleteFile(PREVIEW_KEY);
    }

    @Test
    void deletedNotesStillCountTowardsTheDailyLimit() throws Exception {
        limits.setMaxDailyNotesPerUser(2);
        assertEquals(201, upload("Bir").getStatus());
        assertEquals(201, upload("İki").getStatus());
        jdbc.update("UPDATE lecture_notes SET is_deleted = true WHERE lecture_id = ?", lecture);

        var refused = upload("Üç");

        assertEquals(400, refused.getStatus());
        assertThat(refused.getContentAsString(StandardCharsets.UTF_8), containsString("24 saat içinde en fazla 2 not"));
        verify(storageService, times(2)).uploadFile(any(), anyString(), any(), any());

        jdbc.update("UPDATE lecture_notes SET created_at = created_at - interval '25 hours' WHERE lecture_id = ?", lecture);
        assertEquals(201, upload("Ertesi gün").getStatus());
    }

    // Hepsi ilk kontrolü geçip dosyasını yükledikten sonra buluşur: yalnız biri kaydedilir, ötekilerin
    // nesneleri silinir. Tek bağlantı işlemleri zaten sıraya dizerdi, havuz bu yüzden büyütülüyor.
    @Test
    void parallelUploadsCannotPassTheLimitTogether() throws Exception {
        pool.setMaximumPoolSize(PARALLEL);
        limits.setMaxPendingNotesPerUser(1);
        var allUploaded = new CyclicBarrier(PARALLEL);
        when(storageService.uploadFile(any(), anyString(), any(), any())).thenAnswer(call -> {
            allUploaded.await(20, TimeUnit.SECONDS);
            return FILE_KEY;
        });

        var threads = Executors.newFixedThreadPool(PARALLEL);
        try {
            var uploads = IntStream.range(0, PARALLEL)
                    .mapToObj(i -> threads.submit(() -> upload("Not " + i).getStatus()))
                    .toList();
            var statuses = new ArrayList<Integer>();
            for (var upload : uploads) {
                statuses.add(upload.get(60, TimeUnit.SECONDS));
            }

            assertEquals(1, Collections.frequency(statuses, 201), statuses.toString());
            assertEquals(PARALLEL - 1, Collections.frequency(statuses, 400), statuses.toString());
        } finally {
            threads.shutdownNow();
        }
        assertEquals(1, notes());
        verify(storageService, times(PARALLEL - 1)).deleteFile(FILE_KEY);
    }
}
