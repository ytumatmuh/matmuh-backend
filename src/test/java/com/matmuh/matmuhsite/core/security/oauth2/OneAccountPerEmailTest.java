package com.matmuh.matmuhsite.core.security.oauth2;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.matmuh.matmuhsite.business.abstracts.UserService;
import com.matmuh.matmuhsite.core.dtos.user.request.CreateUserRequestDto;
import com.matmuh.matmuhsite.core.exceptions.BusinessRuleException;
import com.matmuh.matmuhsite.core.exceptions.ResourceAlreadyExistsException;
import com.matmuh.matmuhsite.dataAccess.abstracts.LectureDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.LectureOfferingDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.UserDao;
import com.matmuh.matmuhsite.entities.AuthProvider;
import com.matmuh.matmuhsite.entities.Lecture;
import com.matmuh.matmuhsite.entities.LectureOffering;
import com.matmuh.matmuhsite.entities.Role;
import com.matmuh.matmuhsite.entities.Semester;
import com.matmuh.matmuhsite.entities.User;
import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

// Bir kişinin iki hesabı olursa e-postayla arama iki satır bulur ve her girişi düşer; notları da ikiye bölünür.
// Gerçek Postgres ve gerçek giriş işleyicisiyle; yalnız Microsoft'un bölüm ucu yerel bir sunucudan.
@SpringBootTest(properties = {
        "features.student-portal.enabled=true",
        "app.oauth2.allowed-tenant-id=school-tenant",
        "app.frontend.callback-url=https://site.test/auth/callback"})
class OneAccountPerEmailTest {

    private static final String CALLBACK = "https://site.test/auth/callback";
    private static final String BLOCKED = CALLBACK + "?error=blocked";
    private static final String MATH = "Matematik Mühendisliği";
    private static final String MATH_IN_ENGLISH = "Matematik Mühendisliği (İngilizce)";
    private static final String PASSWORD = "correct-horse-battery";

    @Autowired
    WebApplicationContext context;

    @Autowired
    @Qualifier("springSecurityFilterChain")
    Filter securityFilterChain;

    @Autowired
    OAuth2LoginSuccessHandler successHandler;

    @Autowired
    OAuth2AuthorizedClientService authorizedClients;

    @Autowired
    ClientRegistrationRepository registrations;

    @Autowired
    UserService userService;

    @Autowired
    UserDao userDao;

    @Autowired
    LectureDao lectureDao;

    @Autowired
    LectureOfferingDao lectureOfferingDao;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();
    private final ExecutorService threads = Executors.newCachedThreadPool();
    private final String mark = "one-account-" + UUID.randomUUID();
    private final String email = "student-" + mark + "@std.yildiz.edu.tr";
    private final String shouted = email.toUpperCase(Locale.ROOT);

    private MockMvc mvc;
    private HttpServer graph;
    private volatile String departmentCode = "052";
    // Bölüm yanıtları birlikte serbest kalır: iki giriş hesap adımına aynı anda ulaşır.
    private volatile CyclicBarrier together = new CyclicBarrier(1);

    private record Login(String redirect, String access, String refresh) {}

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
        graph = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        graph.setExecutor(threads);
        graph.createContext("/me", exchange -> {
            try {
                together.await(20, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            var body = ("{\"department\":\"" + departmentCode + "\"}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        graph.start();
        ReflectionTestUtils.setField(successHandler, "graphDepartmentUrl",
                "http://127.0.0.1:" + graph.getAddress().getPort() + "/me");
    }

    @AfterEach
    void cleanUp() {
        graph.stop(0);
        threads.shutdownNow();
        var users = "(SELECT id FROM users WHERE lower(email) LIKE '%" + mark + "%')";
        jdbc.update("DELETE FROM enrollments WHERE user_id IN " + users);
        jdbc.update("DELETE FROM lecture_notes WHERE created_by_id IN " + users);
        jdbc.update("DELETE FROM lecture_offerings WHERE lecture_id IN (SELECT id FROM lectures WHERE slug = ?)", mark);
        jdbc.update("DELETE FROM lectures WHERE slug = ?", mark);
        jdbc.update("DELETE FROM refresh_tokens WHERE user_id IN " + users);
        jdbc.update("DELETE FROM authorities WHERE user_id IN " + users);
        jdbc.update("DELETE FROM users WHERE id IN " + users);
    }

    @Test
    void parallelFirstLoginsOpenOneAccount() throws Exception {
        for (var round = 0; round < 20; round++) {
            var address = "r" + round + "-" + email;
            together = new CyclicBarrier(2);

            var logins = inParallel(() -> login(address), () -> login(address));

            assertThat(liveRows(address)).as("round " + round).hasSize(1);
            for (var login : logins) {
                assertThat(login.redirect()).isEqualTo(CALLBACK);
                assertThat(signedInAs(login)).isEqualTo(liveRows(address).get(0));
            }
        }
    }

    @Test
    void parallelFirstLoginsInDifferentLetterCaseOpenOneAccount() throws Exception {
        for (var round = 0; round < 10; round++) {
            var address = "r" + round + "-" + email;
            together = new CyclicBarrier(2);

            var logins = inParallel(() -> login(address), () -> login(address.toUpperCase(Locale.ROOT)));

            assertThat(liveRows(address)).as("round " + round).hasSize(1);
            for (var login : logins) {
                assertThat(signedInAs(login)).isEqualTo(liveRows(address).get(0));
            }
        }
    }

    @Test
    void anotherLetterCaseIsTheSameAccountWithItsNotesAndEnrolments() throws Exception {
        var account = signedInAs(login(email));
        var lecture = lectureDao.save(Lecture.builder()
                .code("ONE" + mark.substring(12, 20)).name("Hesap").slug(mark).build());
        var offering = lectureOfferingDao.save(LectureOffering.builder().lecture(lecture)
                .academicYear("2026-2027").semester(Semester.FALL).groupNumber(1).build()).getId();
        var note = UUID.randomUUID();
        seedNoteAndEnrolment(account, lecture.getId(), offering, note);

        for (var spelling : List.of(email.replace("student", "Student"), shouted)) {
            var again = login(spelling);

            assertThat(liveRows(email)).containsExactly(account);
            assertThat(signedInAs(again)).isEqualTo(account);
            assertThat(jdbc.queryForObject("SELECT email FROM users WHERE id = ?", String.class, account)).isEqualTo(email);
            assertThat(body("/api/lecture-notes/me", again.access()).toString()).contains(note.toString());
            assertThat(body("/api/enrollments/me", again.access()).toString()).contains(offering.toString());
        }
    }

    @Test
    void ofTwoExistingRowsTheOneSignedInFirstIsAlwaysUsed() throws Exception {
        for (var spelling : List.of(email, shouted)) {
            var older = insert(email);
            var younger = insert(spelling);
            var neverUsed = insert(email);
            signIn(younger, "2026-02-01T00:00:00Z");
            signIn(older, "2026-01-01T00:00:00Z");
            signIn(older, "2026-03-01T00:00:00Z");

            for (var address : List.of(email, shouted, email)) {
                var login = login(address);
                assertThat(login.redirect()).isEqualTo(CALLBACK);
                assertThat(signedInAs(login)).isEqualTo(older);
                assertThat(body("/api/enrollments/me", login.access())).isNotNull();
                assertThat(refresh(login.refresh())).isEqualTo(200);
            }

            assertThat(liveRows(email)).containsExactlyInAnyOrder(older, younger, neverUsed);
            cleanUpRows(older, younger, neverUsed);
        }
    }

    @Test
    void twoRowsThatNeverSignedInKeepResolvingToTheSameOne() throws Exception {
        insert(email);
        insert(email);

        var first = signedInAs(login(email));

        for (var i = 0; i < 3; i++) {
            assertThat(signedInAs(login(email))).isEqualTo(first);
        }
    }

    @Test
    void blockedAccountIsRefusedInAnotherLetterCase() throws Exception {
        var account = signedInAs(login(email));
        block(account);

        var refused = login(shouted);

        assertThat(refused.redirect()).isEqualTo(BLOCKED);
        assertThat(refused.access()).isNull();
        assertThat(liveRows(email)).containsExactly(account);
    }

    @Test
    void aBlockOnEitherRowClosesTheWholeAddress() throws Exception {
        for (var spelling : List.of(email, shouted)) {
            var older = insert(email);
            var younger = insert(spelling);
            signIn(older, "2026-01-01T00:00:00Z");
            signIn(younger, "2026-02-01T00:00:00Z");
            jdbc.update("UPDATE users SET password = ? WHERE id = ?", passwordEncoder.encode(PASSWORD), older);

            for (var blocked : List.of(older, younger)) {
                var before = login(email);
                assertThat(signedInAs(before)).isEqualTo(older);
                assertThat(passwordLogin()).isEqualTo(200);
                block(blocked);

                for (var address : List.of(email, shouted)) {
                    var refused = login(address);
                    assertThat(refused.redirect()).isEqualTo(BLOCKED);
                    assertThat(refused.access()).isNull();
                }
                assertThat(status("/api/users/me", before.access())).isEqualTo(401);
                assertThat(refresh(before.refresh())).isEqualTo(401);
                assertThat(passwordLogin()).isEqualTo(401);

                userService.unblockUser(blocked);
                assertThat(signedInAs(before)).isEqualTo(older);
            }
            cleanUpRows(older, younger);
        }
    }

    // Engel adresin tamamını kapattığı için, yöneticinin ikinci satırı engellenirse yönetici dışarıda kalırdı.
    @Test
    void theSecondRowOfAnAdminCannotBeBlocked() {
        var admin = insert(email);
        jdbc.update("INSERT INTO authorities (user_id, role) VALUES (?, 'ROLE_ADMIN')", admin);
        var second = insert(shouted);

        assertThatThrownBy(() -> userService.blockUser(second)).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void softDeletedAccountIsNotRevived() throws Exception {
        var deleted = signedInAs(login(email));
        jdbc.update("UPDATE users SET is_deleted = true WHERE id = ?", deleted);

        assertThat(signedInAs(login(email))).isNotEqualTo(deleted);
        assertThat(liveRows(email)).hasSize(1).doesNotContain(deleted);
    }

    @Test
    void newDepartmentOfAnExistingStudentIsStored() throws Exception {
        var account = signedInAs(login(email));
        assertThat(department(account)).isEqualTo(MATH);

        departmentCode = "058";
        var login = login(email);

        assertThat(department(account)).isEqualTo(MATH_IN_ENGLISH);
        assertThat(body("/api/users/me", login.access()).path("department").asText()).isEqualTo(MATH_IN_ENGLISH);
    }

    @Test
    void createUserRefusesATakenAddress() {
        insert(email);

        for (var address : List.of(email, shouted)) {
            assertThatThrownBy(() -> userService.createUser(new CreateUserRequestDto(address, "Test", "Student", PASSWORD)))
                    .isInstanceOf(ResourceAlreadyExistsException.class);
        }
        assertThat(liveRows(email)).hasSize(1);
    }

    @Test
    void parallelCreateUserAndFirstLoginOpenOneAccount() throws Exception {
        for (var round = 0; round < 10; round++) {
            var address = "r" + round + "-" + email;
            together = new CyclicBarrier(2);

            inParallel(() -> login(address), () -> {
                together.await(20, TimeUnit.SECONDS);
                try {
                    userService.createUser(new CreateUserRequestDto(address, "Test", "Student", PASSWORD));
                } catch (ResourceAlreadyExistsException e) {
                    // Giriş önce bitti.
                }
                return null;
            });

            assertThat(liveRows(address)).as("round " + round).hasSize(1);
        }
    }

    private List<Login> inParallel(Callable<Login> one, Callable<Login> other) throws Exception {
        var first = threads.submit(one);
        var second = threads.submit(other);
        var results = new ArrayList<Login>();
        results.add(first.get(30, TimeUnit.SECONDS));
        results.add(second.get(30, TimeUnit.SECONDS));
        return results;
    }

    private Login login(String address) throws Exception {
        // Kayıtlı istemci ada göre tutulur; paralel girişler birbirininkini ezmesin.
        var subject = UUID.randomUUID().toString();
        var principal = new DefaultOAuth2User(AuthorityUtils.createAuthorityList("OIDC_USER"),
                Map.of("sub", subject, "tid", "school-tenant", "oid", "oid", "email", address, "name", "Test Student"), "sub");
        var authentication = new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "azure");
        var now = Instant.now();
        authorizedClients.saveAuthorizedClient(new OAuth2AuthorizedClient(
                registrations.findByRegistrationId("azure"), subject,
                new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "graph-token", now, now.plusSeconds(600))), authentication);
        var response = new MockHttpServletResponse();

        successHandler.onAuthenticationSuccess(new MockHttpServletRequest(), response, authentication);

        return new Login(response.getRedirectedUrl(), cookie(response, "access_token"), cookie(response, "refresh_token"));
    }

    private static String cookie(MockHttpServletResponse response, String name) {
        return response.getHeaders("Set-Cookie").stream()
                .filter(value -> value.startsWith(name + "="))
                .map(value -> value.substring(name.length() + 1).split(";", 2)[0])
                .findFirst().orElse(null);
    }

    private UUID signedInAs(Login login) throws Exception {
        return UUID.fromString(body("/api/users/me", login.access()).path("id").asText());
    }

    private JsonNode body(String path, String token) throws Exception {
        var response = mvc.perform(get(path).cookie(new Cookie("access_token", token))).andReturn().getResponse();
        assertThat(response.getStatus()).as(path).isEqualTo(200);
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8)).path("data");
    }

    private int status(String path, String token) throws Exception {
        return mvc.perform(get(path).cookie(new Cookie("access_token", token))).andReturn().getResponse().getStatus();
    }

    private int refresh(String token) throws Exception {
        return mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + token + "\"}")).andReturn().getResponse().getStatus();
    }

    private int passwordLogin() throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")).andReturn().getResponse().getStatus();
    }

    private void block(UUID id) {
        assertThat(userService.blockUser(id).getBlockedAt()).isNotNull();
    }

    private UUID insert(String address) {
        return userDao.save(User.builder().email(address).firstName("Test").lastName("Student").department(MATH)
                .authorities(Set.of(Role.ROLE_USER)).provider(AuthProvider.YTU_MAIL).build()).getId();
    }

    private void signIn(UUID user, String at) {
        jdbc.update("INSERT INTO refresh_tokens (id, token_hash, user_id, family_id, expires_at, created_at) "
                + "VALUES (?, ?, ?, ?, now(), CAST(? AS timestamptz))",
                UUID.randomUUID(), UUID.randomUUID().toString(), user, UUID.randomUUID(), at);
    }

    private void seedNoteAndEnrolment(UUID user, UUID lecture, UUID offering, UUID note) {
        jdbc.update("INSERT INTO lecture_notes (id, is_deleted, created_at, updated_at, created_by_id, lecture_id, review_status, type, view_count) "
                + "VALUES (?, false, now(), now(), ?, ?, 'APPROVED', 'OTHER', 0)", note, user, lecture);
        jdbc.update("INSERT INTO enrollments (id, user_id, lecture_offering_id, created_at) VALUES (?, ?, ?, now())",
                UUID.randomUUID(), user, offering);
    }

    private void cleanUpRows(UUID... ids) {
        for (var id : ids) {
            jdbc.update("DELETE FROM refresh_tokens WHERE user_id = ?", id);
            jdbc.update("DELETE FROM authorities WHERE user_id = ?", id);
            jdbc.update("DELETE FROM users WHERE id = ?", id);
        }
    }

    private String department(UUID id) {
        return jdbc.queryForObject("SELECT department FROM users WHERE id = ?", String.class, id);
    }

    private List<UUID> liveRows(String address) {
        return jdbc.queryForList("SELECT id FROM users WHERE lower(email) = ? AND NOT is_deleted",
                UUID.class, address.toLowerCase(Locale.ROOT));
    }
}
