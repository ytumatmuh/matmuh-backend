package com.matmuh.matmuhsite.webAPI.controllers;

import com.matmuh.matmuhsite.core.security.JwtService;
import com.matmuh.matmuhsite.dataAccess.abstracts.UserDao;
import com.matmuh.matmuhsite.entities.Role;
import com.matmuh.matmuhsite.entities.User;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

// Bağlantıyı bilen herkes silinmiş, reddedilmiş ve bekleyen notların dosyasını indirebiliyordu.
// İndirme ucu yalnız S3 ayarında var; imzalı adres ağa çıkmadan üretilir.
@SpringBootTest(properties = {
        "features.student-portal.enabled=true",
        "storage.type=s3",
        "storage.bucket=test-bucket",
        "storage.access-key=test-access",
        "storage.secret-key=test-secret"})
@Transactional
class NoteFileAccessTest {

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

    private MockMvc mvc;
    private UUID lecture;
    private User uploader;
    private User other;
    private User editor;
    private User admin;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
        uploader = user(Role.ROLE_USER);
        other = user(Role.ROLE_USER);
        editor = user(Role.ROLE_USER, Role.ROLE_EDITOR);
        admin = user(Role.ROLE_USER, Role.ROLE_ADMIN);
        lecture = UUID.randomUUID();
        jdbc.update("INSERT INTO lectures (id, is_deleted, created_at, updated_at, code, name, slug, version) VALUES (?, false, now(), now(), ?, 'Dosya', ?, 0)",
                lecture, "DSY" + lecture.toString().substring(0, 8), "dosya-" + lecture);
    }

    private User user(Role... roles) {
        return userDao.saveAndFlush(User.builder()
                .email("note-file-" + UUID.randomUUID() + "@std.yildiz.edu.tr")
                .firstName("Not")
                .lastName("Dosyasi")
                .authorities(Set.of(roles))
                .build());
    }

    private UUID note(String status, boolean deleted) {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO media (id, media_type, is_deleted, created_at, updated_at, file_name, file_url, created_by_id) "
                + "VALUES (?, 'FILE', ?, now(), now(), 'not.docx', ?, ?)", id, deleted, fileOf(id), uploader.getId());
        jdbc.update("INSERT INTO lecture_notes (id, is_deleted, created_at, updated_at, created_by_id, lecture_id, file_id, preview_url, review_status, type, view_count) "
                + "VALUES (?, ?, now(), now(), ?, ?, ?, ?, ?, 'OTHER', 0)", id, deleted, uploader.getId(), lecture, id, previewOf(id), status);
        return id;
    }

    private static String fileOf(UUID note) {
        return "files/" + note + ".docx";
    }

    private static String previewOf(UUID note) {
        return "files/" + note + ".pdf";
    }

    private int open(String key, User viewer) throws Exception {
        return mvc.perform(get("/api/uploads/" + key).header("Authorization", "Bearer " + jwtService.generateToken(viewer)))
                .andReturn().getResponse().getStatus();
    }

    private void assertBoth(int expected, UUID note, User viewer) throws Exception {
        assertEquals(expected, open(fileOf(note), viewer), "file");
        assertEquals(expected, open(previewOf(note), viewer), "preview");
    }

    private int views(UUID note) {
        return jdbc.queryForObject("SELECT view_count FROM lecture_notes WHERE id = ?", Integer.class, note);
    }

    @Test
    void approvedNoteOpensForEveryoneSignedIn() throws Exception {
        var note = note("APPROVED", false);

        for (var viewer : new User[]{uploader, other, editor, admin}) {
            assertBoth(302, note, viewer);
        }
    }

    @Test
    void pendingAndRejectedNotesOpenOnlyForTheUploaderAndAdmin() throws Exception {
        for (var status : new String[]{"PENDING", "REJECTED"}) {
            var note = note(status, false);

            assertBoth(302, note, uploader);
            assertBoth(302, note, admin);
            assertBoth(404, note, other);
            assertBoth(404, note, editor);
        }
    }

    @Test
    void deletedNoteOpensOnlyForAdmin() throws Exception {
        var note = note("APPROVED", true);

        assertBoth(302, note, admin);
        assertBoth(404, note, uploader);
        assertBoth(404, note, other);
        assertEquals(0, views(note));
    }

    @Test
    void fileThatBelongsToNoNoteStillOpens() throws Exception {
        assertEquals(302, open("files/" + UUID.randomUUID() + ".pdf", other));
    }

    // Sayaç yalnız asıl dosyada ve yükleyen dışındakilerde artar; reddedilen istek saymaz.
    @Test
    void viewCounterKeepsItsRules() throws Exception {
        var approved = note("APPROVED", false);
        open(fileOf(approved), uploader);
        open(previewOf(approved), other);
        assertEquals(0, views(approved));
        open(fileOf(approved), other);
        open(fileOf(approved), admin);
        assertEquals(2, views(approved));

        var pending = note("PENDING", false);
        open(fileOf(pending), other);
        assertEquals(0, views(pending));
    }
}
