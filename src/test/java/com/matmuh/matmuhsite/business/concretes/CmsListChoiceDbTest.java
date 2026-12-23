package com.matmuh.matmuhsite.business.concretes;

import com.matmuh.matmuhsite.core.security.JwtService;
import com.matmuh.matmuhsite.dataAccess.abstracts.UserDao;
import com.matmuh.matmuhsite.entities.Role;
import com.matmuh.matmuhsite.entities.User;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

// Panel "Kategori" için serbest metin kutusu çiziyor, sunucu ise yalnız ACADEMIC gibi kodları
// kabul ediyordu; editör personel ekleyemedi (23 Aralık).
@SpringBootTest
class CmsListChoiceDbTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String EMAIL = "list-choice-test@std.yildiz.edu.tr";
    private static final String STAFF = "{\"firstName\": \"Ayşe\", \"lastName\": \"Zzchoice\", \"groups\": %s}";
    private static final String LECTURE =
            "{\"code\": \"ZZC1501\", \"name\": \"Zzchoice\", \"languages\": %s, \"degreeLevels\": %s}";
    private static final String ELECTIVE = "{\"code\": \"ZZC-S1\", \"name\": \"Zzchoice\", \"degreeLevels\": %s}";
    private static final String STAFF_CHOICES =
            "Yönetim, Akademik Kadro, Öğretim & Araştırma Gör., İdari Personel.";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter securityFilterChain;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private UserDao userDao;
    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;
    private String token;

    @BeforeEach
    void signIn() {
        cleanUp();
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
        token = jwtService.generateToken(userDao.save(User.builder().email(EMAIL).firstName("Test").lastName("Editor")
                .authorities(Set.of(Role.ROLE_USER, Role.ROLE_EDITOR)).build()));
    }

    @AfterEach
    void cleanUp() {
        for (var table : List.of("lecture_degree_levels", "lecture_languages")) {
            jdbc.update("DELETE FROM " + table + " WHERE lecture_id IN (SELECT id FROM lectures WHERE code = 'ZZC1501')");
        }
        jdbc.update("DELETE FROM lectures WHERE code = 'ZZC1501'");
        jdbc.update("DELETE FROM staff_groups WHERE staff_id IN (SELECT id FROM staff WHERE last_name = 'Zzchoice')");
        jdbc.update("DELETE FROM staff WHERE last_name = 'Zzchoice'");
        jdbc.update("DELETE FROM elective_group_degree_levels WHERE elective_group_id IN "
                + "(SELECT id FROM elective_groups WHERE code = 'ZZC-S1')");
        jdbc.update("DELETE FROM elective_groups WHERE code = 'ZZC-S1'");
        jdbc.update("DELETE FROM authorities WHERE user_id IN (SELECT id FROM users WHERE email = ?)", EMAIL);
        jdbc.update("DELETE FROM users WHERE email = ?", EMAIL);
    }

    @Test
    void staffTakesTheNamesOfTheSiteAndStoresCodes() throws Exception {
        var created = create("staff", STAFF.formatted("[\"Akademik\", \"ACADEMIC\", \"akademik kadro\", \"Yönetim\"]"));
        assertCodes(created, "groups", "ACADEMIC", "MANAGEMENT");
        assertEquals(List.of("ACADEMIC", "MANAGEMENT"), storedGroups());

        var updated = update("staff", created, STAFF.formatted("[\"İdari\", \"öğretim ve araştırma gör\"]"));
        assertCodes(updated, "groups", "ADMINISTRATIVE", "TEACHING_AND_RESEARCH");
        assertEquals(List.of("ADMINISTRATIVE", "TEACHING_AND_RESEARCH"), storedGroups());

        var filtered = send(200, get("/api/cms/collections/staff?lastName=Zzchoice&groups=ADMINISTRATIVE"), null);
        assertEquals(1, filtered.get("total").asInt());
        assertEquals(0, send(200, get("/api/cms/collections/staff?lastName=Zzchoice&groups=ACADEMIC"), null)
                .get("total").asInt());
        assertEquals("Field 'groups': invalid value 'Akademik'.",
                send(400, get("/api/cms/collections/staff").param("groups", "Akademik"), null).get("detail").asString());
    }

    @Test
    void lectureTakesTheNamesOfTheSiteAndStoresCodes() throws Exception {
        var created = create("lectures", LECTURE.formatted("[\"türkçe\", \"TURKISH\"]", "[\"Yüksek Lisans\", \"DOKTORA\"]"));
        assertCodes(created, "languages", "TURKISH");
        assertCodes(created, "degreeLevels", "DOCTORATE", "MASTERS");

        var updated = update("lectures", created, LECTURE.formatted("[\"ingilizce\", \"TURKISH\"]", "[\"UNDERGRADUATE\", \"Lisans\"]"));
        assertCodes(updated, "languages", "ENGLISH", "TURKISH");
        assertCodes(updated, "degreeLevels", "UNDERGRADUATE");
    }

    @Test
    void electiveGroupTakesTheNamesOfTheSiteAndStoresCodes() throws Exception {
        var created = create("elective-groups", ELECTIVE.formatted("[\"lisans\", \"UNDERGRADUATE\"]"));
        assertCodes(created, "degreeLevels", "UNDERGRADUATE");

        var updated = update("elective-groups", created, ELECTIVE.formatted("[\"MASTERS\", \"doktora\"]"));
        assertCodes(updated, "degreeLevels", "DOCTORATE", "MASTERS");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Hoca", "Öğretim", "Personel"})
    void aWrongOrAmbiguousWordNamesTheChoicesAndSavesNothing(String word) throws Exception {
        var body = STAFF.formatted("[\"Akademik\", \"" + word + "\"]");

        assertEquals("Kategori: '" + word + "' geçerli değil. Seçenekler: " + STAFF_CHOICES, refused("staff", body, "tr"));
        assertEquals("Kategori: '" + word + "' is not valid. Choices: " + STAFF_CHOICES, refused("staff", body, "en"));
        assertEquals(List.of(), storedGroups());
    }

    @Test
    void anUpdateWithAWrongWordKeepsTheRecord() throws Exception {
        var created = create("staff", STAFF.formatted("[\"Yönetim\"]"));
        var problem = send(400, put("/api/cms/collections/staff/" + created.get("slug").asString()),
                "{\"version\": " + created.get("version").asInt() + ", \"data\": " + STAFF.formatted("[\"Hoca\"]") + "}");

        assertEquals("Kategori: 'Hoca' geçerli değil. Seçenekler: " + STAFF_CHOICES, problem.get("detail").asString());
        assertEquals(List.of("MANAGEMENT"), storedGroups());
    }

    @Test
    void lectureAndElectiveGroupRefuseWithTheirOwnChoices() throws Exception {
        assertEquals("Eğitim dili: 'Almanca' geçerli değil. Seçenekler: Türkçe, İngilizce."
                        + " Öğrenim düzeyi: 'Lisansüstü' geçerli değil. Seçenekler: Lisans, Yüksek Lisans, Doktora.",
                refused("lectures", LECTURE.formatted("[\"Almanca\"]", "[\"Lisansüstü\"]"), "tr"));
        assertEquals("Öğrenim düzeyi: 'Lisansüstü' geçerli değil. Seçenekler: Lisans, Yüksek Lisans, Doktora.",
                refused("elective-groups", ELECTIVE.formatted("[\"Lisansüstü\"]"), "tr"));
    }

    // Açılır liste (Select) gevşemedi: yalnız kod geçer, ama hata artık seçenekleri sayar.
    @Test
    void aSelectStillTakesOnlyItsCodes() throws Exception {
        var body = "{\"code\": \"ZZC1501\", \"name\": \"Zzchoice\", \"semester\": \"%s\"}";
        assertEquals("Dönem: 'fall' geçerli değil. Seçenekler: FALL, SPRING, SUMMER.",
                refused("lectures", body.formatted("fall"), "tr"));

        var hours = "{\"firstName\": \"Ayşe\", \"lastName\": \"Zzchoice\", \"groups\": [\"ACADEMIC\"], \"officeHours\": ["
                + "{\"dayOfWeek\": \"MONDAY\", \"startTime\": \"10:00\", \"endTime\": \"11:00\"},"
                + "{\"dayOfWeek\": \"Salı\", \"startTime\": \"10:00\", \"endTime\": \"11:00\"}]}";
        assertEquals("2. satır, Gün: 'Salı' geçerli değil. Seçenekler: "
                        + "MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY.",
                refused("staff", hours, "tr"));
    }

    private JsonNode create(String key, String data) throws Exception {
        return send(201, post("/api/cms/collections/" + key), "{\"data\": " + data + "}");
    }

    private JsonNode update(String key, JsonNode item, String data) throws Exception {
        return send(200, put("/api/cms/collections/" + key + "/" + item.get("slug").asString()),
                "{\"version\": " + item.get("version").asInt() + ", \"data\": " + data + "}");
    }

    private String refused(String key, String data, String language) throws Exception {
        return send(400, post("/api/cms/collections/" + key).header("Accept-Language", language),
                "{\"data\": " + data + "}").get("detail").asString();
    }

    private JsonNode send(int status, MockHttpServletRequestBuilder request, String body) throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        var response = mvc.perform(request.header("Authorization", "Bearer " + token)).andReturn().getResponse();
        var text = response.getContentAsString(StandardCharsets.UTF_8);
        assertEquals(status, response.getStatus(), text);
        return JSON.readTree(text);
    }

    private static void assertCodes(JsonNode item, String field, String... expected) {
        var codes = item.get("data").get(field);
        var sorted = new TreeSet<String>();
        codes.forEach(code -> sorted.add(code.asString()));
        assertEquals(List.of(expected), List.copyOf(sorted));
        assertEquals(expected.length, codes.size());
    }

    private List<String> storedGroups() {
        return jdbc.queryForList("SELECT g.staff_group FROM staff_groups g JOIN staff s ON s.id = g.staff_id "
                + "WHERE s.last_name = 'Zzchoice' ORDER BY 1", String.class);
    }
}
