package com.matmuh.matmuhsite.webAPI.controllers;

import com.matmuh.matmuhsite.core.security.JwtService;
import com.matmuh.matmuhsite.core.utilities.schema.SystemUserSeed;
import com.matmuh.matmuhsite.dataAccess.abstracts.UserDao;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Okula sunulacak sayılar: gerçek Postgres'te bilinen satırlarla birebir. Her test kendi işleminde
// koşar ve geri alınır; paylaşılan test veritabanındaki satırlar işlemin içinde görünmez kılınır.
@SpringBootTest
@Transactional
class UsageSummaryTest {

    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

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

    MockMvc mvc;
    UUID admin;

    @BeforeEach
    void emptySite() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
        jdbc.update("DELETE FROM refresh_tokens");
        jdbc.update("DELETE FROM enrollments");
        jdbc.update("UPDATE lecture_notes SET is_deleted = true");
        jdbc.update("UPDATE collection_items SET is_archived = true");
        jdbc.update("UPDATE users SET is_deleted = true WHERE id <> ?", SystemUserSeed.SYSTEM_USER_ID);
        admin = user("LOCAL", "ROLE_USER", "ROLE_ADMIN");
    }

    private UUID user(String provider, String... roles) {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, is_deleted, first_name, last_name, email, is_email_verified, provider) "
                + "VALUES (?, false, 'Gizli', 'Kisi', ?, true, ?)", id, id + "@std.yildiz.edu.tr", provider);
        for (var role : roles) {
            jdbc.update("INSERT INTO authorities (user_id, role) VALUES (?, ?)", id, role);
        }
        return id;
    }

    private UUID student() {
        return user("YTU_MAIL", "ROLE_USER");
    }

    private void delete(UUID user) {
        jdbc.update("UPDATE users SET is_deleted = true WHERE id = ?", user);
    }

    private void token(UUID user, Instant createdAt) {
        jdbc.update("INSERT INTO refresh_tokens (id, token_hash, user_id, family_id, expires_at, created_at) VALUES (?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), UUID.randomUUID().toString(), user, UUID.randomUUID(),
                Timestamp.from(createdAt.plus(Duration.ofDays(30))), Timestamp.from(createdAt));
    }

    private void note(UUID lecture, UUID uploader, String status, int views, boolean deleted) {
        jdbc.update("INSERT INTO lecture_notes (id, is_deleted, created_at, updated_at, created_by_id, lecture_id, review_status, type, view_count) "
                + "VALUES (?, ?, now(), now(), ?, ?, ?, 'OTHER', ?)", UUID.randomUUID(), deleted, uploader, lecture, status, views);
    }

    private UUID offering(UUID lecture, boolean deleted) {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO lecture_offerings (id, is_deleted, created_at, updated_at, lecture_id, academic_year, semester, group_number) "
                + "VALUES (?, ?, now(), now(), ?, '2026-2027', 'FALL', 1)", id, deleted, lecture);
        return id;
    }

    private void enroll(UUID user, UUID offering) {
        jdbc.update("INSERT INTO enrollments (id, user_id, lecture_offering_id, created_at) VALUES (?, ?, ?, now())",
                UUID.randomUUID(), user, offering);
    }

    private void item(String collection, String locale, UUID group, boolean archived) {
        jdbc.update("INSERT INTO collection_items (id, collection_key, slug, locale, translation_group_id, data, updated_by, "
                        + "is_archived, version, created_at, updated_at) VALUES (?, ?, ?, ?, ?, '{}'::jsonb, 'test', ?, 1, now(), now())",
                UUID.randomUUID(), collection, "usage-" + UUID.randomUUID(), locale, group, archived);
    }

    private ResultActions summary() throws Exception {
        var token = jwtService.generateToken(userDao.findById(admin).orElseThrow());
        return mvc.perform(get("/api/usage-summary").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    private static LocalDate thisMonday() {
        return LocalDate.now(ISTANBUL).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    @Test
    void registeredUsersLeaveOutDeletedAndSystemAccounts() throws Exception {
        student();
        student();
        delete(student());
        user("YTU_MAIL", "ROLE_USER", "ROLE_EDITOR");
        user(null, "ROLE_USER");

        summary()
                .andExpect(jsonPath("$.data.registeredUsers.total").value(5))
                .andExpect(jsonPath("$.data.registeredUsers.students").value(2));
    }

    @Test
    void activeUsersAreDistinctPeopleInsideTheWindow() throws Exception {
        var now = Instant.now();
        var daily = student();
        token(daily, now.minus(Duration.ofHours(1)));
        token(daily, now.minus(Duration.ofDays(2)));
        token(student(), now.minus(Duration.ofDays(6)));
        token(student(), now.minus(Duration.ofDays(8)));
        token(student(), now.minus(Duration.ofDays(31)));
        token(admin, now.minus(Duration.ofDays(1)));
        token(SystemUserSeed.SYSTEM_USER_ID, now);
        var deleted = student();
        token(deleted, now);
        delete(deleted);

        summary()
                .andExpect(jsonPath("$.data.activeUsers.last7Days.total").value(3))
                .andExpect(jsonPath("$.data.activeUsers.last7Days.students").value(2))
                .andExpect(jsonPath("$.data.activeUsers.last30Days.total").value(4))
                .andExpect(jsonPath("$.data.activeUsers.last30Days.students").value(3));
    }

    // Pazartesi 00:30 İstanbul, UTC'de hâlâ pazar: hafta UTC'ye göre kesilirse bir önceki haftaya düşer.
    @Test
    void newUsersCountOnceInTheIstanbulWeekOfTheirFirstSignIn() throws Exception {
        var week = thisMonday().minusWeeks(2);
        var monday = week.atTime(0, 30).atZone(ISTANBUL).toInstant();
        var returning = student();
        token(returning, monday);
        token(returning, monday.plus(Duration.ofDays(8)));
        token(student(), monday.minus(Duration.ofHours(1)));
        token(user("YTU_MAIL", "ROLE_USER", "ROLE_EDITOR"), monday.plus(Duration.ofDays(1)));
        var old = student();
        token(old, week.minusWeeks(20).atStartOfDay(ISTANBUL).toInstant());
        token(old, monday);
        token(SystemUserSeed.SYSTEM_USER_ID, monday);
        var deleted = student();
        token(deleted, monday);
        delete(deleted);

        summary()
                .andExpect(jsonPath("$.data.newUsersByWeek", hasSize(12)))
                .andExpect(jsonPath("$.data.newUsersByWeek[11].weekStart").value(thisMonday().toString()))
                .andExpect(jsonPath("$.data.newUsersByWeek[11].total").value(0))
                .andExpect(jsonPath("$.data.newUsersByWeek[10].total").value(0))
                .andExpect(jsonPath("$.data.newUsersByWeek[9].weekStart").value(week.toString()))
                .andExpect(jsonPath("$.data.newUsersByWeek[9].total").value(2))
                .andExpect(jsonPath("$.data.newUsersByWeek[9].students").value(1))
                .andExpect(jsonPath("$.data.newUsersByWeek[8].total").value(1))
                .andExpect(jsonPath("$.data.signInDataSince")
                        .value(week.minusWeeks(20).atStartOfDay(ISTANBUL).toInstant().toString()));
    }

    @Test
    void notesEnrollmentsAndPublishedContentCountOnlyLiveRows() throws Exception {
        var lecture = UUID.randomUUID();
        jdbc.update("INSERT INTO lectures (id, is_deleted, created_at, updated_at, code, name, slug, version) VALUES (?, false, now(), now(), ?, 'Kullanım', ?, 0)",
                lecture, "USG" + lecture.toString().substring(0, 8), "usage-" + lecture);
        var first = student();
        var second = student();
        var deleted = student();
        delete(deleted);
        note(lecture, first, "APPROVED", 10, false);
        note(lecture, first, "APPROVED", 5, false);
        note(lecture, first, "PENDING", 1, false);
        note(lecture, admin, "REJECTED", 0, false);
        note(lecture, second, "APPROVED", 100, true);
        note(lecture, deleted, "APPROVED", 2, false);
        note(lecture, SystemUserSeed.SYSTEM_USER_ID, "PENDING", 0, false);

        var open = offering(lecture, false);
        var other = offering(lecture, false);
        var closed = offering(lecture, true);
        enroll(first, open);
        enroll(first, other);
        enroll(admin, open);
        enroll(second, closed);
        enroll(deleted, open);

        var translated = UUID.randomUUID();
        item("announcements", "tr", translated, false);
        item("announcements", "en", translated, false);
        item("announcements", "tr", UUID.randomUUID(), false);
        item("announcements", "tr", UUID.randomUUID(), true);
        item("news", "tr", UUID.randomUUID(), false);

        summary()
                .andExpect(jsonPath("$.data.lectureNotes.approved").value(3))
                .andExpect(jsonPath("$.data.lectureNotes.pending").value(2))
                .andExpect(jsonPath("$.data.lectureNotes.rejected").value(1))
                .andExpect(jsonPath("$.data.lectureNotes.views").value(18))
                .andExpect(jsonPath("$.data.lectureNotes.uploaders.total").value(2))
                .andExpect(jsonPath("$.data.lectureNotes.uploaders.students").value(1))
                .andExpect(jsonPath("$.data.enrollments.total").value(3))
                .andExpect(jsonPath("$.data.enrollments.enrolledUsers.total").value(2))
                .andExpect(jsonPath("$.data.enrollments.enrolledUsers.students").value(1))
                .andExpect(jsonPath("$.data.publishedAnnouncements").value(2))
                .andExpect(jsonPath("$.data.publishedNews").value(1));
    }

    @Test
    void anEmptySiteReturnsZerosAndNobodysDetails() throws Exception {
        summary()
                .andExpect(jsonPath("$.data.registeredUsers.total").value(1))
                .andExpect(jsonPath("$.data.activeUsers.last30Days.total").value(0))
                .andExpect(jsonPath("$.data.signInDataSince").doesNotExist())
                .andExpect(jsonPath("$.data.lectureNotes.views").value(0))
                .andExpect(content().string(not(containsString("Gizli"))))
                .andExpect(content().string(not(containsString("@"))))
                .andExpect(content().string(not(containsString(admin.toString()))));
    }
}
