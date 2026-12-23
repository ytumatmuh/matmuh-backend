package com.matmuh.matmuhsite.core.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.matmuh.matmuhsite.business.abstracts.ServiceKeyService;
import com.matmuh.matmuhsite.core.dtos.serviceKey.request.CreateServiceKeyRequestDto;
import com.matmuh.matmuhsite.core.utilities.schema.SystemUserSeed;
import com.matmuh.matmuhsite.dataAccess.abstracts.LectureDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.LectureOfferingDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.UserDao;
import com.matmuh.matmuhsite.entities.Lecture;
import com.matmuh.matmuhsite.entities.LectureOffering;
import com.matmuh.matmuhsite.entities.Role;
import com.matmuh.matmuhsite.entities.Semester;
import com.matmuh.matmuhsite.entities.ServiceKeyCapability;
import com.matmuh.matmuhsite.entities.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

// Engel, giriş isteyen her şeyi anında kapatır; kimlik doğrulayan bir yolun atlanması özelliği boşa
// çıkarır. Gerçek sunucu, gerçek filtre zinciri ve gerçek token'larla. Microsoft girişi: OAuth2LoginFailureTest.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "features.student-portal.enabled=true")
class BlockedUserTest {

    private static final String PASSWORD = "correct-horse-battery";
    private static final String SITE = "http://localhost:3000";

    @LocalServerPort
    int port;

    @Autowired
    UserDao userDao;

    @Autowired
    LectureDao lectureDao;

    @Autowired
    LectureOfferingDao lectureOfferingDao;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JwtService jwtService;

    @Autowired
    ServiceKeyService serviceKeys;

    @Autowired
    TransactionTemplate transaction;

    @Autowired
    JdbcTemplate jdbc;

    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();
    private final String mark = "blocked-" + UUID.randomUUID();
    private final List<UUID> users = new ArrayList<>();

    private UUID lecture;
    private UUID offering;
    private User student;
    private User admin;
    private String adminToken;

    private record Login(String access, String refresh) {}

    @BeforeEach
    void seed() {
        student = user("student", Role.ROLE_USER);
        admin = user("admin", Role.ROLE_USER, Role.ROLE_ADMIN);
        adminToken = jwtService.generateToken(admin);
        lecture = lectureDao.save(Lecture.builder()
                .code("ENG" + mark.substring(8, 16)).name("Engel").slug(mark).build()).getId();
        offering = lectureOfferingDao.save(LectureOffering.builder()
                .lecture(lectureDao.getReferenceById(lecture))
                .academicYear("2026-2027").semester(Semester.FALL).groupNumber(1).build()).getId();
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM enrollments WHERE lecture_offering_id = ?", offering);
        jdbc.update("DELETE FROM lecture_notes WHERE lecture_id = ?", lecture);
        jdbc.update("DELETE FROM lecture_offerings WHERE id = ?", offering);
        jdbc.update("DELETE FROM lectures WHERE id = ?", lecture);
        for (var id : users) {
            jdbc.update("DELETE FROM refresh_tokens WHERE user_id = ?", id);
            jdbc.update("DELETE FROM authorities WHERE user_id = ?", id);
            jdbc.update("DELETE FROM users WHERE id = ?", id);
        }
    }

    private User user(String name, Role... roles) {
        var saved = userDao.save(User.builder()
                .email(name + "-" + mark + "@std.yildiz.edu.tr")
                .firstName(name)
                .lastName("Engel")
                .password(passwordEncoder.encode(PASSWORD))
                .authorities(Set.of(roles))
                .build());
        users.add(saved.getId());
        return saved;
    }

    private HttpResponse<String> send(String method, String path, String body, String... headers) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        if (headers.length > 0) {
            request.headers(headers);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private int status(String method, String path, String body, String... headers) throws Exception {
        return send(method, path, body, headers).statusCode();
    }

    private static String[] bearer(String token) {
        return new String[]{"Authorization", "Bearer " + token};
    }

    private static String[] cookie(String name, String token) {
        return new String[]{"Cookie", name + "=" + token, "Origin", SITE};
    }

    private HttpResponse<String> login(User user) throws Exception {
        return send("POST", "/api/auth/login",
                "{\"email\":\"" + user.getEmail() + "\",\"password\":\"" + PASSWORD + "\"}");
    }

    private Login tokens(HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        var body = json.readTree(response.body());
        return new Login(body.path("accessToken").asText(), body.path("refreshToken").asText());
    }

    private HttpResponse<String> refresh(String token) throws Exception {
        return send("POST", "/api/auth/refresh", "{\"refreshToken\":\"" + token + "\"}");
    }

    private HttpResponse<String> block(User user) throws Exception {
        return send("PUT", "/api/users/" + user.getId() + "/block", null, bearer(adminToken));
    }

    private HttpResponse<String> unblock(User user) throws Exception {
        return send("DELETE", "/api/users/" + user.getId() + "/block", null, bearer(adminToken));
    }

    private JsonNode data(HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return json.readTree(response.body()).path("data");
    }

    private boolean blockedInDatabase(User user) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT blocked_at IS NOT NULL FROM users WHERE id = ?",
                Boolean.class, user.getId()));
    }

    @Test
    void accessTokenIssuedBeforeTheBlockStopsWorking() throws Exception {
        var token = tokens(login(student)).access();
        var enroll = "{\"lectureOfferingId\":\"" + offering + "\"}";
        for (var credentials : new String[][]{bearer(token), cookie("access_token", token)}) {
            assertThat(status("GET", "/api/users/me", null, credentials)).isEqualTo(200);
            assertThat(status("POST", "/api/enrollments", enroll, credentials)).isEqualTo(201);
            assertThat(status("DELETE", "/api/enrollments/" + offering, null, credentials)).isEqualTo(200);
        }

        assertThat(block(student).statusCode()).isEqualTo(200);

        for (var credentials : new String[][]{bearer(token), cookie("access_token", token)}) {
            for (var path : List.of("/api/users/me", "/api/enrollments/me", "/api/calendar/me", "/api/lecture-notes/me",
                    "/api/lectures/" + lecture + "/notes", "/api/uploads/files/not.pdf")) {
                assertThat(status("GET", path, null, credentials)).as(path).isEqualTo(401);
            }
            assertThat(status("POST", "/api/enrollments", enroll, credentials)).isEqualTo(401);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM enrollments WHERE lecture_offering_id = ?", Integer.class, offering))
                .isZero();
    }

    @Test
    void refreshTokenYieldsNothingWhileBlocked() throws Exception {
        var refreshToken = tokens(login(student)).refresh();
        block(student);

        for (var response : List.of(refresh(refreshToken),
                send("POST", "/api/auth/refresh", null, cookie("refresh_token", refreshToken)))) {
            assertThat(response.statusCode()).isEqualTo(401);
            assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
            assertThat(response.body()).doesNotContain("accessToken");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Integer.class, student.getId()))
                .isEqualTo(1);
    }

    @Test
    void passwordLoginLooksLikeAWrongPassword() throws Exception {
        block(student);

        var response = login(student);

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(json.readTree(response.body()).path("errorCode").asText()).isEqualTo("INVALID_CREDENTIALS");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Integer.class, student.getId()))
                .isZero();
    }

    @Test
    void unblockedUserLogsInAgain() throws Exception {
        block(student);
        assertThat(login(student).statusCode()).isEqualTo(401);

        assertThat(data(unblock(student)).path("blockedAt").isNull()).isTrue();

        var again = tokens(login(student));
        assertThat(status("GET", "/api/users/me", null, bearer(again.access()))).isEqualTo(200);
        assertThat(refresh(again.refresh()).statusCode()).isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/lectures", "/api/staff", "/api/elective-groups", "/api/academic-years",
            "/api/calendar?from=2026-10-01&to=2026-10-07",
            "/api/search?q=engel", "/api/cms/collections/announcements", "/api/v3/api-docs"})
    void leftoverTokenDoesNotBreakPublicPages(String path) throws Exception {
        var token = tokens(login(student)).access();
        block(student);
        var anonymous = send("GET", path, null);
        // Uçlardan biri anonime zaten hata dönüyorsa karşılaştırma bir şey göstermez.
        assertThat(anonymous.statusCode()).isEqualTo(200);

        assertThat(status("GET", path, null, cookie("access_token", token))).isEqualTo(200);
        assertThat(status("GET", path, null, bearer(token))).isEqualTo(200);
    }

    @Test
    void blockedUserCanStillLogOut() throws Exception {
        var login = tokens(login(student));
        block(student);

        assertThat(status("POST", "/api/auth/logout", null,
                "Cookie", "access_token=" + login.access() + "; refresh_token=" + login.refresh(), "Origin", SITE)).isEqualTo(200);
    }

    @Test
    void onlyAnAdminBlocksOrUnblocks() throws Exception {
        var other = user("other", Role.ROLE_USER);
        var editor = user("editor", Role.ROLE_USER, Role.ROLE_EDITOR);
        var key = serviceKeys.create(new CreateServiceKeyRequestDto(
                "test-bot", mark, Set.of(ServiceKeyCapability.values()), null));
        var path = "/api/users/" + other.getId() + "/block";

        for (var method : List.of("PUT", "DELETE")) {
            assertThat(status(method, path, null)).isEqualTo(401);
            for (var token : List.of(jwtService.generateToken(student), jwtService.generateToken(editor), key.key())) {
                assertThat(status(method, path, null, bearer(token))).isEqualTo(403);
            }
        }
        assertThat(blockedInDatabase(other)).isFalse();
    }

    @Test
    void unknownUserIsNotFound() throws Exception {
        var path = "/api/users/" + UUID.randomUUID() + "/block";

        assertThat(status("PUT", path, null, bearer(adminToken))).isEqualTo(404);
        assertThat(status("DELETE", path, null, bearer(adminToken))).isEqualTo(404);
    }

    @Test
    void adminsAndTheSystemUserCannotBeBlocked() throws Exception {
        var otherAdmin = user("other-admin", Role.ROLE_USER, Role.ROLE_ADMIN);

        for (var id : List.of(admin.getId(), otherAdmin.getId(), SystemUserSeed.SYSTEM_USER_ID)) {
            var path = "/api/users/" + id + "/block";
            var turkish = send("PUT", path, null, "Authorization", "Bearer " + adminToken, "Accept-Language", "tr");
            var english = send("PUT", path, null, "Authorization", "Bearer " + adminToken, "Accept-Language", "en");

            assertThat(turkish.statusCode()).isEqualTo(400);
            assertThat(json.readTree(turkish.body()).path("message").asText()).startsWith("Yöneticiler");
            assertThat(english.statusCode()).isEqualTo(400);
            assertThat(json.readTree(english.body()).path("message").asText()).startsWith("Administrators");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE blocked_at IS NOT NULL AND id IN (?, ?, ?)",
                Integer.class, admin.getId(), otherAdmin.getId(), SystemUserSeed.SYSTEM_USER_ID)).isZero();
        assertThat(status("GET", "/api/users/me", null, bearer(adminToken))).isEqualTo(200);
    }

    @Test
    void repeatingChangesNothing() throws Exception {
        var first = data(block(student)).path("blockedAt").asText();
        // Yanıttaki zaman saniyeye kırpılır; ikinci istek zamanı yenileseydi fark görünsün.
        jdbc.update("UPDATE users SET blocked_at = blocked_at - interval '1 hour' WHERE id = ?", student.getId());
        var stored = data(send("GET", "/api/users/" + student.getId(), null, bearer(adminToken))).path("blockedAt").asText();

        assertThat(first).isNotEmpty().isNotEqualTo(stored);
        assertThat(data(block(student)).path("blockedAt").asText()).isEqualTo(stored);
        assertThat(data(unblock(student)).path("blockedAt").isNull()).isTrue();
        assertThat(data(unblock(student)).path("blockedAt").isNull()).isTrue();
    }

    @Test
    void parallelBlocksBothSucceed() throws Exception {
        var path = "/api/users/" + student.getId() + "/block";
        var responses = new ArrayList<CompletableFuture<HttpResponse<String>>>();
        for (var i = 0; i < 2; i++) {
            responses.add(client.sendAsync(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                    .headers(bearer(adminToken)).PUT(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString()));
        }

        for (var response : responses) {
            assertThat(data(response.join()).path("blockedAt").asText()).isNotEmpty();
        }
        assertThat(blockedInDatabase(student)).isTrue();
        assertThat(login(student).statusCode()).isEqualTo(401);
    }

    // Yenileme engelden önce de bitmiş olabilir; hangi sırayla biterse bitsin geriye çalışan token kalmamalı.
    @Test
    void refreshRacingTheBlockLeavesNoWorkingToken() throws Exception {
        for (var round = 0; round < 10; round++) {
            var before = tokens(login(student));
            var renewal = client.sendAsync(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/refresh"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"refreshToken\":\"" + before.refresh() + "\"}")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(block(student).statusCode()).isEqualTo(200);
            var renewed = renewal.join();

            var left = new ArrayList<>(List.of(before));
            if (renewed.statusCode() == 200) {
                left.add(tokens(renewed));
            } else {
                assertThat(renewed.statusCode()).isEqualTo(401);
            }
            for (var login : left) {
                assertThat(status("GET", "/api/users/me", null, bearer(login.access()))).isEqualTo(401);
                assertThat(refresh(login.refresh()).statusCode()).isEqualTo(401);
            }
            unblock(student);
        }
    }

    @Test
    void roleChangeAlreadyUnderWayDoesNotLiftTheBlock() {
        transaction.executeWithoutResult(status -> {
            var loaded = userDao.findById(student.getId()).orElseThrow();
            try {
                assertThat(block(student).statusCode()).isEqualTo(200);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            loaded.setAuthorities(EnumSet.of(Role.ROLE_USER, Role.ROLE_EDITOR));
            userDao.save(loaded);
        });

        assertThat(blockedInDatabase(student)).isTrue();
        assertThat(userDao.findById(student.getId()).orElseThrow().getAuthorities()).contains(Role.ROLE_EDITOR);
    }

    @Test
    void theirDataStaysUntouched() throws Exception {
        var note = UUID.randomUUID();
        jdbc.update("INSERT INTO lecture_notes (id, is_deleted, created_at, updated_at, created_by_id, lecture_id, review_status, type, view_count) "
                + "VALUES (?, false, now(), now(), ?, ?, 'APPROVED', 'OTHER', 3)", note, student.getId(), lecture);
        jdbc.update("INSERT INTO enrollments (id, user_id, lecture_offering_id, created_at) VALUES (?, ?, ?, now())",
                UUID.randomUUID(), student.getId(), offering);
        login(student);
        var before = everythingAbout(student);

        block(student);
        assertThat(everythingAbout(student)).isEqualTo(before);
        assertThat(send("GET", "/api/lectures/" + lecture + "/notes", null, bearer(adminToken)).body()).contains(note.toString());

        unblock(student);
        assertThat(everythingAbout(student)).isEqualTo(before);
    }

    private List<String> everythingAbout(User user) {
        return jdbc.queryForList("""
                SELECT (to_jsonb(u) - 'blocked_at')::text FROM users u WHERE u.id = ?
                UNION ALL SELECT * FROM (SELECT to_jsonb(a)::text FROM authorities a WHERE a.user_id = ? ORDER BY 1) roles
                UNION ALL SELECT to_jsonb(t)::text FROM refresh_tokens t WHERE t.user_id = ?
                UNION ALL SELECT to_jsonb(n)::text FROM lecture_notes n WHERE n.created_by_id = ?
                UNION ALL SELECT to_jsonb(e)::text FROM enrollments e WHERE e.user_id = ?
                """, String.class, user.getId(), user.getId(), user.getId(), user.getId(), user.getId());
    }

    @Test
    void adminListShowsAndFiltersBlockedUsers() throws Exception {
        user("other", Role.ROLE_USER);
        block(student);
        var list = "/api/users?search=" + mark;

        var everyone = data(send("GET", list, null, bearer(adminToken))).path("content");
        var blocked = data(send("GET", list + "&blocked=true", null, bearer(adminToken))).path("content");
        var free = data(send("GET", list + "&blocked=false&role=USER", null, bearer(adminToken))).path("content");

        assertThat(everyone).hasSize(3);
        for (var row : everyone) {
            assertThat(row.path("blockedAt").isNull()).isNotEqualTo(row.path("id").asText().equals(student.getId().toString()));
        }
        assertThat(blocked).hasSize(1);
        assertThat(blocked.get(0).path("id").asText()).isEqualTo(student.getId().toString());
        assertThat(free).hasSize(2).noneMatch(row -> row.path("id").asText().equals(student.getId().toString()));
        assertThat(status("GET", list + "&blocked=evet", null, bearer(adminToken))).isEqualTo(400);
    }

    @Test
    void serviceKeyIsNotAffected() throws Exception {
        var key = serviceKeys.create(new CreateServiceKeyRequestDto(
                "test-bot", mark, Set.of(ServiceKeyCapability.CONTENT_WRITE), null)).key();
        var token = tokens(login(student)).access();
        block(student);
        var path = "/api/lectures/" + UUID.randomUUID();

        assertThat(status("DELETE", path, null, bearer(key))).isEqualTo(404);
        assertThat(status("DELETE", path, null, "Authorization", "Bearer " + key,
                "Cookie", "access_token=" + token, "Origin", SITE)).isEqualTo(404);
    }
}
