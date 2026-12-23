package com.matmuh.matmuhsite.business.concretes;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.matmuh.matmuhsite.business.constants.CollectionRegistry;
import com.matmuh.matmuhsite.core.dtos.cms.response.FieldDefinition;
import com.matmuh.matmuhsite.core.security.JwtService;
import com.matmuh.matmuhsite.dataAccess.abstracts.AcademicTermDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.ElectiveGroupDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.LectureDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.LectureOfferingDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.StaffDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.UserDao;
import com.matmuh.matmuhsite.entities.AcademicTerm;
import com.matmuh.matmuhsite.entities.ElectiveGroup;
import com.matmuh.matmuhsite.entities.InstructionLanguage;
import com.matmuh.matmuhsite.entities.Lecture;
import com.matmuh.matmuhsite.entities.LectureCategory;
import com.matmuh.matmuhsite.entities.LectureOffering;
import com.matmuh.matmuhsite.entities.LectureType;
import com.matmuh.matmuhsite.entities.Role;
import com.matmuh.matmuhsite.entities.Semester;
import com.matmuh.matmuhsite.entities.Staff;
import com.matmuh.matmuhsite.entities.User;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

// Beş tablo tabanlı liste ?sort= değerini kabul edip yok sayıyordu. Kabul edilen her sıralama ya uygulanır ya 400 döner.
@SpringBootTest
class CmsProviderSortDbTest {

    private static final String EMAIL = "provider-sort-test@std.yildiz.edu.tr";
    private static final List<String> YEARS = List.of("2093-2094", "2094-2095");
    private static final List<String> PROVIDERS =
            List.of("lectures", "staff", "elective-groups", "lecture-offerings", "academic-terms");
    private static final String ALPHABET = " -.@0123456789aAbBcCçÇdDeEfFgGğĞhHıIiİjJkKlLmMnNoOöÖpPqQrRsSşŞtTuUüÜvVwWxXyYzZ";
    private static final Comparator<String> TURKISH = (left, right) -> {
        for (var i = 0; i < Math.min(left.length(), right.length()); i++) {
            var difference = letter(left, i) - letter(right, i);
            if (difference != 0) {
                return difference;
            }
        }
        return left.length() - right.length();
    };

    @Autowired
    private WebApplicationContext context;
    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter securityFilterChain;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private CollectionRegistry registry;
    @Autowired
    private UserDao userDao;
    @Autowired
    private LectureDao lectureDao;
    @Autowired
    private LectureOfferingDao lectureOfferingDao;
    @Autowired
    private StaffDao staffDao;
    @Autowired
    private ElectiveGroupDao electiveGroupDao;
    @Autowired
    private AcademicTermDao academicTermDao;
    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;
    private String token;
    private Lecture graphs;

    @BeforeEach
    void seed() {
        cleanUp();
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
        token = jwtService.generateToken(userDao.save(User.builder().email(EMAIL).firstName("Test").lastName("Editor")
                .authorities(Set.of(Role.ROLE_USER, Role.ROLE_EDITOR)).build()));

        var light = lecture("PSORT3", "Işık", null, 3, Semester.SPRING, LectureType.ELECTIVE,
                LectureCategory.GENERAL_CULTURE, 40, 60, 2, 1, 0, 3, 4, "6.5");
        graphs = lecture("PSORT1", "Çizge", "Graphs", 1, Semester.FALL, LectureType.REQUIRED,
                LectureCategory.BASIC_SCIENCE, 30, 70, 4, 0, 2, 6, 2, "3.0");
        var statistics = lecture("PSORT4", "İstatistik", "Statistics", null, null, null,
                null, null, null, null, null, null, 1, 9, null);
        lecture("PSORT2", "Cebir", "Algebra", 2, Semester.SUMMER, LectureType.REQUIRED,
                LectureCategory.CORE_PROFESSION, 35, 55, 1, 3, 1, 9, 1, "10.0");

        var omer = staff("c", "Ömer", "Şahin", "Prof. Dr.", "Başkan", null, "0212 3", "D-2", "Raw B");
        var cagla = staff("a", "Çağla", "Sarı", "Arş. Gör.", "Çalışan", "Head", "0212 1", null, "Raw C");
        staff("b", "Cem", "Ünal", null, null, "Assistant", null, "D-1", "Raw A");

        offering(light, "2093-2094", Semester.SPRING, 2, omer, null, InstructionLanguage.TURKISH);
        offering(graphs, "2094-2095", Semester.FALL, 1, cagla, null, InstructionLanguage.ENGLISH);
        offering(statistics, "2093-2094", Semester.FALL, 10, null, "Şen Hoca", null);
        offering(graphs, "2093-2094", Semester.SUMMER, 3, null, "Can Hoca", InstructionLanguage.TURKISH);

        electiveGroupDao.save(ElectiveGroup.builder().code("PSORT-B").name("Çağdaş").nameEn("Zeta").slug("psort-b").term(5)
                .semester(Semester.SPRING).weeklyHours(3).localCredit(1).ects(new BigDecimal("7.5")).selectionCount(2).build());
        electiveGroupDao.save(ElectiveGroup.builder().code("PSORT-C").name("Cebirsel").nameEn("Yota").slug("psort-c").term(7)
                .semester(Semester.FALL).weeklyHours(2).localCredit(4).ects(new BigDecimal("10.0")).selectionCount(1).build());
        electiveGroupDao.save(ElectiveGroup.builder().code("PSORT-A").name("Dalga").slug("psort-a").selectionCount(3).build());

        term("2093-2094", Semester.SPRING, LocalDate.of(2094, 2, 11), LocalDate.of(2094, 6, 1));
        term("2094-2095", Semester.FALL, LocalDate.of(2094, 9, 21), LocalDate.of(2095, 1, 10));
        term("2093-2094", Semester.FALL, LocalDate.of(2093, 9, 21), LocalDate.of(2094, 1, 10));
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM lecture_offerings WHERE academic_year IN ('2093-2094', '2094-2095')");
        for (var table : List.of("lecture_degree_levels", "lecture_languages")) {
            jdbc.update("DELETE FROM " + table + " WHERE lecture_id IN (SELECT id FROM lectures WHERE code LIKE 'PSORT%')");
        }
        jdbc.update("DELETE FROM lectures WHERE code LIKE 'PSORT%'");
        jdbc.update("DELETE FROM staff WHERE slug LIKE 'psort-%'");
        jdbc.update("DELETE FROM elective_groups WHERE code LIKE 'PSORT%'");
        jdbc.update("DELETE FROM academic_terms WHERE academic_year IN ('2093-2094', '2094-2095')");
        jdbc.update("DELETE FROM authorities WHERE user_id IN (SELECT id FROM users WHERE email = ?)", EMAIL);
        jdbc.update("DELETE FROM users WHERE email = ?", EMAIL);
    }

    // Şemada sortable olup sorguya bağlanmamış ya da yanlış kolona bağlanmış alan burada düşer.
    @Test
    void everySortableFieldSortsInBothDirectionsWithEmptyValuesLast() throws Exception {
        for (var key : PROVIDERS) {
            var fields = registry.resolve(key).schema().fields().stream().filter(FieldDefinition::sortable).toList();
            assertTrue(fields.size() > 1, key);
            for (var field : fields) {
                var ascending = values(own(key, "sort=" + field.name()), field.name());
                var filled = ascending.stream().filter(Objects::nonNull).toList();
                var expected = new ArrayList<>(filled);
                expected.sort(byValue());
                assertTrue(new HashSet<>(filled).size() > 1, key + "." + field.name() + " has nothing to compare");

                assertEquals(withEmptyLast(expected, ascending.size()), ascending, key + "." + field.name() + ":asc");
                Collections.reverse(expected);
                assertEquals(withEmptyLast(expected, ascending.size()),
                        values(own(key, "sort=" + field.name() + ":desc"), field.name()), key + "." + field.name() + ":desc");
            }
        }
    }

    @Test
    void everyFieldThatIsNotSortableIsRefused() throws Exception {
        for (var key : PROVIDERS) {
            for (var field : registry.resolve(key).schema().fields().stream().filter(field -> !field.sortable()).toList()) {
                assertProblem(key + "?sort=" + field.name(), "Field '" + field.name() + "' is not sortable. Available: slug");
            }
            assertProblem(key + "?sort=yok:desc", "Unknown sort field 'yok'. Available: slug");
            assertProblem(key + "?sort=slug:yukari", "Unknown sort direction 'yukari'");
            assertProblem(key + "?sort=slug,slug:desc", "Duplicate sort field 'slug:desc'");
            assertProblem(key + "?sort=a,b,c,d", "Too many sort fields (4)");
        }
    }

    @Test
    void theAddressSortsEveryCollection() throws Exception {
        assertEquals(List.of("psort1", "psort2", "psort3", "psort4"), slugs(own("lectures", "sort=slug")));
        assertEquals(List.of("psort4", "psort3", "psort2", "psort1"), slugs(own("lectures", "sort=SLUG:desc")));
        assertEquals(List.of("psort-a", "psort-b", "psort-c"), slugs(own("staff", "sort=slug:asc")));
        assertEquals(List.of("psort-c", "psort-b", "psort-a"), slugs(own("elective-groups", "sort=slug:desc")));
        assertEquals(List.of("2094-2095-fall", "2093-2094-spring", "2093-2094-fall"), slugs(own("academic-terms", "sort=slug:desc")));
        assertEquals(List.of("psort1-2093-2094-summer-3", "psort1-2094-2095-fall-1", "psort3-2093-2094-spring-2",
                "psort4-2093-2094-fall-10"), slugs(own("lecture-offerings", "sort=slug")));
    }

    @Test
    void groupsOfOneLectureFollowTheirNumberInTheAddressOrder() throws Exception {
        for (var group : List.of(10, 9, 1)) {
            offering(graphs, "2094-2095", Semester.SPRING, group, null, "Hoca", null);
        }

        assertEquals(List.of("psort1-2094-2095-spring-1", "psort1-2094-2095-spring-9", "psort1-2094-2095-spring-10"),
                slugs(own("lecture-offerings", "academicYear=2094-2095&semester=SPRING&sort=slug")));
    }

    @ParameterizedTest
    @CsvSource({"createdAt,created_at", "updatedAt,updated_at"})
    void creationAndUpdateTimesSort(String field, String column) throws Exception {
        for (var table : List.of("lectures,code,PSORT", "staff,slug,psort-", "elective_groups,code,PSORT-")) {
            var parts = table.split(",");
            var names = parts[0].equals("lectures") ? List.of("2", "3", "1", "4") : List.of("b", "c", "a");
            var key = parts[0].replace('_', '-');
            for (var i = 0; i < names.size(); i++) {
                jdbc.update("UPDATE " + parts[0] + " SET " + column + " = timestamp '2020-01-01' + ? * interval '1 day' WHERE lower("
                        + parts[1] + ") = lower(?)", i, parts[2] + names.get(i));
            }
            var expected = names.stream().map(name -> (parts[2] + name).toLowerCase(Locale.ROOT)).toList();
            assertEquals(expected, slugs(own(key, "sort=" + field)), key);
            assertEquals(reversed(expected), slugs(own(key, "sort=" + field + ":desc")), key);
        }

        jdbc.update("UPDATE lecture_offerings SET " + column + " = timestamp '2020-01-01' + group_number * interval '1 day' "
                + "WHERE academic_year IN ('2093-2094', '2094-2095')");
        assertEquals(List.of("1", "2", "3", "10"), values(own("lecture-offerings", "sort=" + field), "groupNumber").stream()
                .map(JsonNode::asText).toList());
    }

    // Panel bu iki seçeneği her koleksiyonda sunar; dönem tablosunda bu zamanlar yok, liste yine açılmalı.
    @Test
    void termsAcceptTheTimesTheyDoNotKeepAndStayInTheDefaultOrder() throws Exception {
        for (var sort : List.of("createdAt", "createdAt:desc", "updatedAt", "updatedAt:desc", "createdAt:desc,updatedAt")) {
            assertEquals(List.of("2094-2095-fall", "2093-2094-spring", "2093-2094-fall"),
                    slugs(own("academic-terms", "sort=" + sort)), sort);
        }
        assertEquals(List.of("2093-2094", "2093-2094", "2094-2095"),
                values(own("academic-terms", "sort=createdAt:desc,academicYear:asc"), "academicYear").stream()
                        .map(JsonNode::asText).toList());
        assertEquals(List.of("2093-2094-fall", "2093-2094-spring", "2094-2095-fall"),
                slugs(own("academic-terms", "sort=startDate,updatedAt:desc")));
    }

    // Panelin sıralama menüsü bu listeden çizilir.
    @Test
    void theMenuOffersOnlyWhatAnEditorWouldSortBy() {
        assertSortable("lectures", "name", "code", "type", "category", "term", "semester", "weeklyHours", "ects");
        assertSortable("staff", "firstName", "lastName", "role", "academicTitle", "email", "office");
        assertSortable("elective-groups", "code", "name", "term", "semester", "ects");
        assertSortable("lecture-offerings", "lectureCode", "academicYear", "semester", "groupNumber", "staffSlug",
                "instructorRawName", "language");
        assertSortable("academic-terms", "academicYear", "semester", "startDate", "endDate");
    }

    private void assertSortable(String key, String... expected) {
        assertEquals(List.of(expected), registry.resolve(key).schema().fields().stream()
                .filter(FieldDefinition::sortable).map(FieldDefinition::name).toList(), key);
    }

    @Test
    void turkishNamesFollowTheTurkishAlphabet() throws Exception {
        var names = List.of("Cam", "cem", "Çam", "çelik", "Dal", "Gül", "Ğar", "Hoş", "Irmak", "ışık", "İpek", "izci", "Jale",
                "Oya", "Öz", "Sarı", "Şen", "Tan", "Umut", "Ünal", "Vural", "Zor");
        jdbc.update("DELETE FROM lecture_offerings WHERE academic_year IN ('2093-2094', '2094-2095')");
        jdbc.update("DELETE FROM staff WHERE slug LIKE 'psort-%'");
        var shuffled = new ArrayList<>(names);
        Collections.shuffle(shuffled);
        for (var name : shuffled) {
            staff("n" + names.indexOf(name), "Ad", name, null, null, null, null, null, null);
        }

        assertEquals(names, values(own("staff", "sort=lastName"), "lastName").stream().map(JsonNode::asText).toList());
        assertEquals(reversed(names), values(own("staff", "sort=lastName:desc"), "lastName").stream().map(JsonNode::asText).toList());
    }

    @Test
    void severalKeysApplyInTheGivenOrder() throws Exception {
        assertEquals(List.of("psort1-2093-2094-summer-3", "psort3-2093-2094-spring-2", "psort4-2093-2094-fall-10",
                "psort1-2094-2095-fall-1"), slugs(own("lecture-offerings", "sort=academicYear, semester:desc,groupNumber")));
        assertEquals(List.of("psort4-2093-2094-fall-10", "psort1-2093-2094-summer-3", "psort3-2093-2094-spring-2",
                "psort1-2094-2095-fall-1"), slugs(own("lecture-offerings", "sort=academicYear:asc,groupNumber:desc")));
    }

    @Test
    void sortCombinesWithFiltersSearchAndPaging() throws Exception {
        assertEquals(List.of("psort1-2093-2094-summer-3", "psort3-2093-2094-spring-2"),
                slugs(json(list("lecture-offerings?q=psort&academicYear=2093-2094&language=TURKISH&sort=lectureCode"))));
        assertEquals(List.of("psort1", "psort2"), slugs(json(list("lectures?q=psort&type=REQUIRED&sort=ects"))));
        assertEquals(List.of("psort-c", "psort-a"), slugs(json(list("staff?q=psort&email=yildiz&sort=academicTitle:desc&limit=2"))));

        var second = json(list("staff?q=psort&sort=lastName&limit=2&offset=2"));
        assertEquals(3, second.get("total").asInt());
        assertEquals(List.of("psort-b"), slugs(second));
    }

    @ParameterizedTest
    @ValueSource(strings = {"academicYear", "semester:desc", "lectureCode", "language:desc", "staffSlug", "instructorRawName"})
    void equalKeysPageWithoutLossOrRepeat(String sort) throws Exception {
        IntStream.rangeClosed(20, 44).forEach(group ->
                offering(graphs, "2094-2095", Semester.SPRING, group, null, "Aynı Hoca", InstructionLanguage.TURKISH));
        var path = "lecture-offerings?q=psort&academicYear=2094-2095&semester=SPRING&sort=" + sort;

        var read = new ArrayList<String>();
        for (var offset = 0; offset < 25; offset += 10) {
            var page = json(list(path + "&limit=10&offset=" + offset));
            assertEquals(25, page.get("total").asInt());
            read.addAll(ids(page));
        }

        assertEquals(25, new HashSet<>(read).size());
        assertEquals(ids(json(list(path + "&limit=100"))), read);
        assertEquals(jdbc.queryForList("SELECT CAST(id AS text) FROM lecture_offerings WHERE academic_year = '2094-2095' "
                + "AND semester = 'SPRING' ORDER BY id", String.class), read);
    }

    @Test
    void anOfferingWithoutLectureOrStaffStaysInTheList() throws Exception {
        jdbc.update("UPDATE lecture_offerings SET lecture_id = NULL WHERE academic_year = '2093-2094' AND group_number = 10");

        for (var sort : List.of("lectureCode", "lectureCode:desc", "slug", "slug:desc", "staffSlug", "staffSlug:desc")) {
            var page = json(list("lecture-offerings?academicYear=2093-2094&sort=" + sort));
            assertEquals(3, page.get("total").asInt(), sort);
            assertEquals(3, page.get("items").size(), sort);
        }
        assertEquals("10", json(list("lecture-offerings?academicYear=2093-2094&sort=lectureCode:desc"))
                .get("items").get(2).get("data").get("groupNumber").asText());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "&sort=", "&sort=,", "&sort= "})
    void withoutSortTheOrderIsTheOldOne(String sort) throws Exception {
        assertDefault("lectures", "SELECT CAST(id AS text) FROM lectures WHERE is_deleted = false ORDER BY code, id", sort);
        assertDefault("staff", "SELECT CAST(id AS text) FROM staff WHERE is_deleted = false ORDER BY last_name, id", sort);
        assertDefault("elective-groups", "SELECT CAST(id AS text) FROM elective_groups WHERE is_deleted = false ORDER BY code, id", sort);
        assertDefault("lecture-offerings", "SELECT CAST(id AS text) FROM lecture_offerings WHERE is_deleted = false "
                + "ORDER BY academic_year DESC, group_number, id", sort);
        assertDefault("academic-terms", "SELECT CAST(id AS text) FROM academic_terms ORDER BY start_date DESC, id", sort);
    }

    private void assertDefault(String key, String sql, String sort) throws Exception {
        assertEquals(jdbc.queryForList(sql + " LIMIT 100", String.class), ids(json(list(key + "?limit=100" + sort))), key);
    }

    // Veritabanında başka kayıt olabilir; arama yalnız bu testin kayıtlarını getirir.
    private JsonNode own(String key, String query) throws Exception {
        if (!key.equals("academic-terms")) {
            return json(list(key + "?limit=100&q=psort&" + query));
        }
        var page = json(list(key + "?limit=100&" + query));
        var items = page.get("items").elements();
        while (items.hasNext()) {
            if (!YEARS.contains(items.next().get("data").get("academicYear").asText())) {
                items.remove();
            }
        }
        return page;
    }

    private static int letter(String text, int index) {
        var position = ALPHABET.indexOf(text.charAt(index));
        assertTrue(position >= 0, "letter missing from the test alphabet: " + text.charAt(index));
        return position < 14 ? position : 14 + (position - 14) / 2;
    }

    private static Comparator<JsonNode> byValue() {
        return (left, right) -> left.isNumber()
                ? left.decimalValue().compareTo(right.decimalValue())
                : TURKISH.compare(left.asText(), right.asText());
    }

    private static List<String> reversed(List<String> values) {
        var reversed = new ArrayList<>(values);
        Collections.reverse(reversed);
        return reversed;
    }

    private static List<JsonNode> withEmptyLast(List<JsonNode> filled, int size) {
        var all = new ArrayList<>(filled);
        while (all.size() < size) {
            all.add(null);
        }
        return all;
    }

    private static List<JsonNode> values(JsonNode page, String field) {
        var values = new ArrayList<JsonNode>();
        page.get("items").forEach(item -> {
            var value = item.get("data").get(field);
            values.add(value == null || value.isNull() ? null : value);
        });
        return values;
    }

    private static List<String> slugs(JsonNode page) {
        return page.get("items").valueStream().map(item -> item.get("slug").asText()).toList();
    }

    private static List<String> ids(JsonNode page) {
        return page.get("items").valueStream().map(item -> item.get("id").asText()).toList();
    }

    private void assertProblem(String path, String expected) throws Exception {
        var response = list(path);
        var body = response.getContentAsString(StandardCharsets.UTF_8);
        assertAll(path,
                () -> assertEquals(400, response.getStatus()),
                () -> assertTrue(response.getContentType().startsWith("application/problem+json")),
                () -> assertTrue(body.contains(expected), body));
    }

    private MockHttpServletResponse list(String path) throws Exception {
        return mvc.perform(get("/api/cms/collections/" + path).header("Authorization", "Bearer " + token))
                .andReturn().getResponse();
    }

    private JsonNode json(MockHttpServletResponse response) throws Exception {
        var body = response.getContentAsString(StandardCharsets.UTF_8);
        assertEquals(200, response.getStatus(), body);
        return new ObjectMapper().readTree(body);
    }

    private Lecture lecture(String code, String name, String nameEn, Integer term, Semester semester, LectureType type,
                            LectureCategory category, Integer midterm, Integer finalWeight, Integer theory, Integer practice,
                            Integer lab, int weekly, int credit, String ects) {
        return lectureDao.save(Lecture.builder().code(code).slug(code.toLowerCase(Locale.ROOT)).name(name).nameEn(nameEn)
                .term(term).semester(semester).type(type).category(category).midtermWeight(midterm).finalWeight(finalWeight)
                .theoryHours(theory).practiceHours(practice).labHours(lab).weeklyHours(weekly).localCredit(credit)
                .ects(ects == null ? null : new BigDecimal(ects)).build());
    }

    private Staff staff(String mark, String firstName, String lastName, String title, String role, String roleEn,
                        String phone, String office, String rawName) {
        return staffDao.save(Staff.builder().firstName(firstName).lastName(lastName).academicTitle(title).role(role).roleEn(roleEn)
                .phone(phone).office(office).rawName(rawName).email("psort-" + mark + "@yildiz.edu.tr").slug("psort-" + mark).build());
    }

    private void offering(Lecture lecture, String year, Semester semester, int group, Staff staff, String rawName,
                          InstructionLanguage language) {
        lectureOfferingDao.save(LectureOffering.builder().lecture(lecture).academicYear(year).semester(semester)
                .groupNumber(group).staff(staff).instructorRawName(rawName).language(language).build());
    }

    private void term(String year, Semester semester, LocalDate start, LocalDate end) {
        academicTermDao.save(AcademicTerm.builder().academicYear(year).semester(semester).startDate(start).endDate(end).build());
    }
}
