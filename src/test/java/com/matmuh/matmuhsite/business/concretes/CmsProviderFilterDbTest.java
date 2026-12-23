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
import com.matmuh.matmuhsite.entities.DegreeLevel;
import com.matmuh.matmuhsite.entities.ElectiveGroup;
import com.matmuh.matmuhsite.entities.InstructionLanguage;
import com.matmuh.matmuhsite.entities.Lecture;
import com.matmuh.matmuhsite.entities.LectureCategory;
import com.matmuh.matmuhsite.entities.LectureOffering;
import com.matmuh.matmuhsite.entities.LectureType;
import com.matmuh.matmuhsite.entities.Role;
import com.matmuh.matmuhsite.entities.Semester;
import com.matmuh.matmuhsite.entities.Staff;
import com.matmuh.matmuhsite.entities.StaffGroup;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

// Sağlayıcılı koleksiyonlar kabul ettikleri süzgeci sessizce yok sayıyordu: ?semester=SPRING güz
// kayıtlarını da döndürüyordu. Kabul edilen her süzgeç ya süzer ya 400 döner.
@SpringBootTest
class CmsProviderFilterDbTest {

    private static final String EMAIL = "provider-filter-test@std.yildiz.edu.tr";
    private static final String A = "pfilt1501-2091-2092-fall-1";
    private static final String B = "pfilt1501-2091-2092-spring-2";
    private static final String C = "pfilt1502-2092-2093-fall-1";
    private static final String D = "pfilt1502-2091-2092-spring-1";
    private static final Set<String> PROVIDERS =
            Set.of("lectures", "staff", "elective-groups", "lecture-offerings", "academic-terms");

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
    private Lecture first;

    @BeforeEach
    void seed() {
        cleanUp();
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
        token = jwtService.generateToken(userDao.save(User.builder().email(EMAIL).firstName("Test").lastName("Editor")
                .authorities(Set.of(Role.ROLE_USER, Role.ROLE_EDITOR)).build()));

        first = lectureDao.save(Lecture.builder().code("PFILT1501").name("Pfilt Bir").slug("pfilt1501").term(1)
                .semester(Semester.FALL).type(LectureType.REQUIRED).category(LectureCategory.values()[0])
                .degreeLevels(Set.of(DegreeLevel.values()[0])).languages(Set.of(InstructionLanguage.TURKISH)).build());
        var second = lectureDao.save(Lecture.builder().code("PFILT1502").name("Pfilt İki").slug("pfilt1502").term(2)
                .semester(Semester.SPRING).type(LectureType.ELECTIVE).category(LectureCategory.values()[1])
                .degreeLevels(Set.of(DegreeLevel.values()[1])).languages(Set.of(InstructionLanguage.ENGLISH)).build());

        var ayse = staffDao.save(Staff.builder().firstName("Ayşe").lastName("Pfiltışık").academicTitle("Prof. Dr.")
                .email("pfilt-a@yildiz.edu.tr").avesisLink("https://avesis.yildiz.edu.tr/pfilt-a").slug("pfilt-a")
                .groups(Set.of(StaffGroup.values()[0])).build());
        var ali = staffDao.save(Staff.builder().firstName("Ali").lastName("Pfiltışık").academicTitle("Dr.")
                .email("pfilt-b@yildiz.edu.tr").avesisLink("https://avesis.yildiz.edu.tr/pfilt-b").slug("pfilt-b")
                .groups(Set.of(StaffGroup.values()[1])).build());

        offering(first, "2091-2092", Semester.FALL, 1, ayse, InstructionLanguage.TURKISH);
        offering(first, "2091-2092", Semester.SPRING, 2, ali, InstructionLanguage.ENGLISH);
        offering(second, "2092-2093", Semester.FALL, 1, null, null);
        offering(second, "2091-2092", Semester.SPRING, 1, ayse, InstructionLanguage.TURKISH);

        electiveGroupDao.save(ElectiveGroup.builder().code("PFILT-S1").name("Mesleki Pfilt").slug("pfilt-s1").term(5)
                .semester(Semester.FALL).degreeLevels(Set.of(DegreeLevel.values()[0])).build());
        electiveGroupDao.save(ElectiveGroup.builder().code("PFILT-S2").name("Sosyal Pfilt").slug("pfilt-s2").term(6)
                .semester(Semester.SPRING).degreeLevels(Set.of(DegreeLevel.values()[1])).build());

        term("2091-2092", Semester.FALL, LocalDate.of(2091, 9, 21));
        term("2091-2092", Semester.SPRING, LocalDate.of(2092, 2, 11));
        term("2092-2093", Semester.FALL, LocalDate.of(2092, 9, 21));
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM lecture_offerings WHERE lecture_id IN (SELECT id FROM lectures WHERE code LIKE 'PFILT%')");
        for (var table : List.of("lecture_degree_levels", "lecture_languages")) {
            jdbc.update("DELETE FROM " + table + " WHERE lecture_id IN (SELECT id FROM lectures WHERE code LIKE 'PFILT%')");
        }
        jdbc.update("DELETE FROM lectures WHERE code LIKE 'PFILT%'");
        jdbc.update("DELETE FROM staff_groups WHERE staff_id IN (SELECT id FROM staff WHERE slug LIKE 'pfilt-%')");
        jdbc.update("DELETE FROM staff WHERE slug LIKE 'pfilt-%'");
        jdbc.update("DELETE FROM elective_group_degree_levels WHERE elective_group_id IN "
                + "(SELECT id FROM elective_groups WHERE code LIKE 'PFILT%')");
        jdbc.update("DELETE FROM elective_groups WHERE code LIKE 'PFILT%'");
        jdbc.update("DELETE FROM academic_terms WHERE academic_year IN ('2091-2092', '2092-2093')");
        jdbc.update("DELETE FROM authorities WHERE user_id IN (SELECT id FROM users WHERE email = ?)", EMAIL);
        jdbc.update("DELETE FROM users WHERE email = ?", EMAIL);
    }

    @Test
    void offeringsApplyEveryFilter() throws Exception {
        assertFound("lecture-offerings?lectureCode=pfilt1501", A, B);
        assertFound("lecture-offerings?lectureCode=PFILT1502", C, D);
        assertFound("lecture-offerings?lectureCode=PFILT");
        assertFound("lecture-offerings?academicYear=2092-2093", C);
        assertFound("lecture-offerings?semester=SPRING", B, D);
        assertFound("lecture-offerings?semester=fall", A, C);
        assertFound("lecture-offerings?groupNumber=2", B);
        assertFound("lecture-offerings?staffSlug=pfilt-a", A, D);
        assertFound("lecture-offerings?language=ENGLISH", B);
    }

    @Test
    void offeringFiltersCombine() throws Exception {
        assertFound("lecture-offerings?semester=SPRING&lectureCode=PFILT1502", D);
        assertFound("lecture-offerings?academicYear=2091-2092&staffSlug=pfilt-a&groupNumber=1", A, D);
        assertFound("lecture-offerings?academicYear=2092-2093&semester=SPRING");
        assertFound("lecture-offerings?staffSlug=pfilt-yok");
    }

    @Test
    void filteredOfferingsPageWithoutLossAndCountOnlyMatches() throws Exception {
        IntStream.rangeClosed(3, 25).forEach(group ->
                offering(first, "2091-2092", Semester.SPRING, group, null, InstructionLanguage.TURKISH));

        var read = new ArrayList<String>();
        for (var offset = 0; offset < 24; offset += 10) {
            var page = json(list("lecture-offerings?lectureCode=PFILT1501&semester=SPRING&limit=10&offset=" + offset));
            assertEquals(24, page.get("total").asInt());
            read.addAll(slugs(page));
        }

        assertEquals(24, read.size());
        assertEquals(24, new HashSet<>(read).size());
        assertTrue(read.stream().allMatch(slug -> slug.startsWith("pfilt1501-2091-2092-spring-")));
    }

    @Test
    void aDeletedStaffMemberMatchesNothingButKeepsTheRecordCounted() throws Exception {
        jdbc.update("UPDATE staff SET is_deleted = true WHERE slug = 'pfilt-a'");

        assertFound("lecture-offerings?staffSlug=pfilt-a");
        assertFound("lecture-offerings?staffSlug=pfilt-b", B);
        assertEquals(3, lectureOfferingDao.filter(null, "2091-2092", null, null, null, null, null, PageRequest.of(0, 1))
                .getTotalElements());
    }

    @Test
    void aDeletedLectureMatchesNothing() throws Exception {
        jdbc.update("UPDATE lectures SET is_deleted = true WHERE code = 'PFILT1501'");

        assertFound("lecture-offerings?lectureCode=PFILT1501");
        assertFound("lecture-offerings?lectureCode=PFILT1502", C, D);
        assertEquals(3, lectureOfferingDao.filter(null, "2091-2092", null, null, null, null, null, PageRequest.of(0, 1))
                .getTotalElements());
    }

    @Test
    void termsApplyEveryFilter() throws Exception {
        assertFound("academic-terms?semester=FALL", "2092-2093-fall", "2091-2092-fall");
        assertFound("academic-terms?academicYear=2091-2092", "2091-2092-spring", "2091-2092-fall");
        assertFound("academic-terms?academicYear=2091-2092&semester=SPRING", "2091-2092-spring");
        assertFound("academic-terms?academicYear=2092-2093&semester=SPRING");

        var second = json(list("academic-terms?academicYear=2091-2092&limit=1&offset=1"));
        assertEquals(2, second.get("total").asInt());
        assertEquals(List.of("2091-2092-fall"), slugs(second));
    }

    @Test
    void staffApplyEveryFilter() throws Exception {
        assertFound("staff?academicTitle=Dr.", "pfilt-b");
        assertFound("staff?academicTitle=prof. dr.", "pfilt-a");
        assertFound("staff?lastName=pfilt&academicTitle=Prof. Dr.", "pfilt-a");
        assertFound("staff?firstName=ali&academicTitle=Prof. Dr.");
        assertFound("staff?firstName=ali", "pfilt-b");
        assertFound("staff?email=pfilt-a@", "pfilt-a");
        assertFound("staff?avesisLink=pfilt-b", "pfilt-b");
        assertFound("staff?groups=" + StaffGroup.values()[0], "pfilt-a");
    }

    @Test
    void electiveGroupsApplyEveryFilter() throws Exception {
        assertFound("elective-groups?code=PFILT&name=sosyal", "pfilt-s2");
        assertFound("elective-groups?code=PFILT-S1&name=sosyal");
        assertFound("elective-groups?name=mesleki pfilt", "pfilt-s1");
        assertFound("elective-groups?name=pfilt-s1", "pfilt-s1");
        assertFound("elective-groups?code=pfilt-s2", "pfilt-s2");
        assertFound("elective-groups?term=5", "pfilt-s1");
        assertFound("elective-groups?semester=SPRING", "pfilt-s2");
        assertFound("elective-groups?degreeLevels=" + DegreeLevel.values()[0], "pfilt-s1");
    }

    @Test
    void lecturesApplyEveryFilter() throws Exception {
        assertFound("lectures?code=pfilt1501", "pfilt1501");
        assertFound("lectures?term=2", "pfilt1502");
        assertFound("lectures?semester=FALL", "pfilt1501");
        assertFound("lectures?type=ELECTIVE", "pfilt1502");
        assertFound("lectures?category=" + LectureCategory.values()[0], "pfilt1501");
        assertFound("lectures?degreeLevels=" + DegreeLevel.values()[1], "pfilt1502");
        assertFound("lectures?languages=ENGLISH", "pfilt1502");
        assertFound("lectures?languages=ENGLISH,TURKISH", "pfilt1501", "pfilt1502");
    }

    // Şemaya yeni bir süzülebilir alan eklenip sorguya eklenmezse burada düşer.
    @Test
    void noFilterableFieldIsIgnored() throws Exception {
        for (var key : PROVIDERS) {
            for (var field : registry.resolve(key).schema().fields().stream().filter(FieldDefinition::filterable).toList()) {
                var response = list(key + "?" + field.name() + "=987654321");
                assertTrue(response.getStatus() == 400 || json(response).get("total").asInt() == 0,
                        () -> key + "." + field.name() + " is accepted but ignored");
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"lecture-offerings,semester=YOK", "lecture-offerings,language=YOK", "lecture-offerings,groupNumber=abc",
            "lecture-offerings,groupNumber=1.5", "lecture-offerings,groupNumber=NaN",
            "lecture-offerings,groupNumber=99999999999", "academic-terms,semester=YOK", "lectures,semester=YOK",
            "lectures,term=1.5", "lectures,term=99999999999", "elective-groups,term=NaN", "elective-groups,semester=YOK",
            "staff,groups=YOK"})
    void anInvalidValueIs400(String key, String filter) throws Exception {
        assertProblem(key + "?" + filter, filter.substring(0, filter.indexOf('=')));
    }

    @Test
    void anInvalidEnumValueListsTheValidOnes() throws Exception {
        assertEquals("Field 'semester': invalid value 'YOK'. Valid values: FALL, SPRING, SUMMER.",
                json(list("lecture-offerings?semester=YOK")).get("detail").asText());
    }

    @ParameterizedTest
    @ValueSource(strings = {"examWeights", "scheduleSlots", "instructorName", "instructorRawName", "lectureName"})
    void aComputedOrListFieldIsRefused(String field) throws Exception {
        assertProblem("lecture-offerings?" + field + "=x", "not filterable");
    }

    // Panelin arama kutusu her zaman q yollar.
    @ParameterizedTest
    @CsvSource({"pfiltışık,2", "PFILTIŞIK,2", "pfiltisik,2", "PFILTISIK,2", "ayse,1", "AYŞE pfiltışık,1", "pfiltışık ayşe,1",
            "prof pfilt,1", "pfilt-a@yildiz,1", "pfilt-b,1", "ayşe ali,0", "pfilt%,0", "pfilt_a,0", "pfilt\\,0", "%,0"})
    void staffSearchMatchesEveryWord(String q, int expected) throws Exception {
        assertEquals(expected, found("staff", q).size(), q);
    }

    @Test
    void lecturesAreSearchedByCodeNamesAndAddress() throws Exception {
        jdbc.update("UPDATE lectures SET name_en = 'Chaos Zzpf' WHERE code = 'PFILT1502'");

        assertEquals(Set.of("pfilt1501", "pfilt1502"), found("lectures", "PFILT"));
        assertEquals(Set.of("pfilt1502"), found("lectures", "IKI pfilt"));
        assertEquals(Set.of("pfilt1502"), found("lectures", "chaos zzpf"));
        assertEquals(Set.of("pfilt1501"), found("lectures", "pfilt1501 bir"));
        assertEquals(Set.of(), found("lectures", "pfilt1501 iki"));
    }

    @Test
    void electiveGroupsAreSearchedByNameCodeAndOptions() throws Exception {
        jdbc.update("INSERT INTO elective_group_options (elective_group_id, lecture_id) "
                + "SELECT g.id, l.id FROM elective_groups g, lectures l WHERE g.code = 'PFILT-S1' AND l.code LIKE 'PFILT%'");
        try {
            assertEquals(Set.of("pfilt-s1", "pfilt-s2"), found("elective-groups", "pfilt"));
            assertEquals(Set.of("pfilt-s2"), found("elective-groups", "PFİLT sosyal"));
            assertEquals(Set.of("pfilt-s1"), found("elective-groups", "pfilt1502 mesleki"));
            assertEquals(1, json(list("elective-groups?q=pfilt1501&limit=1")).get("total").asInt());
        } finally {
            jdbc.update("DELETE FROM elective_group_options WHERE elective_group_id IN "
                    + "(SELECT id FROM elective_groups WHERE code LIKE 'PFILT%')");
        }
    }

    @Test
    void offeringsAreSearchedByLectureInstructorYearTermAndAddress() throws Exception {
        assertEquals(Set.of(A, B, C, D), found("lecture-offerings", "pfilt"));
        assertEquals(Set.of(C, D), found("lecture-offerings", "iki PFILT"));
        assertEquals(Set.of(A, D), found("lecture-offerings", "pfiltisik ayse"));
        assertEquals(Set.of(C), found("lecture-offerings", "HOCA pfilt1502"));
        assertEquals(Set.of(A), found("lecture-offerings", "pfilt 2091-2092 güz"));
        assertEquals(Set.of(B), found("lecture-offerings", B));

        jdbc.update("UPDATE staff SET is_deleted = true WHERE slug = 'pfilt-a'");
        assertEquals(Set.of(), found("lecture-offerings", "pfiltisik ayse"));
    }

    @Test
    void termsAreSearchedByYearAndTurkishName() throws Exception {
        assertEquals(Set.of("2091-2092-fall"), found("academic-terms", "2091-2092 Güz"));
        assertEquals(Set.of("2091-2092-fall"), found("academic-terms", "GUZ 2091-2092"));
        assertEquals(Set.of("2091-2092-spring"), found("academic-terms", "2091 bahar"));
        assertEquals(Set.of("2092-2093-fall"), found("academic-terms", "2092-2093-fall"));
        assertEquals(Set.of(), found("academic-terms", "2091 yaz"));
    }

    @Test
    void searchCombinesWithFiltersAndPaging() throws Exception {
        IntStream.rangeClosed(3, 25).forEach(group ->
                offering(first, "2091-2092", Semester.SPRING, group, null, InstructionLanguage.TURKISH));

        var read = new ArrayList<String>();
        for (var offset = 0; offset < 23; offset += 10) {
            var page = json(list("lecture-offerings?q=hoca pfilt&semester=SPRING&sort=slug:asc&limit=10&offset=" + offset));
            assertEquals(23, page.get("total").asInt());
            read.addAll(slugs(page));
        }
        assertEquals(23, read.size());
        assertEquals(23, new HashSet<>(read).size());

        assertFound("staff?q=pfiltisik&academicTitle=Dr.", "pfilt-b");
        assertFound("lectures?q=pfilt&semester=FALL", "pfilt1501");
        assertFound("elective-groups?q=pfilt&term=6", "pfilt-s2");
        assertFound("academic-terms?q=2091&semester=SPRING", "2091-2092-spring");
        assertFound("staff?q=yokboylebiri&academicTitle=Dr.");
        assertProblem("staff?q=yokboylebiri&groups=YOK", "groups");
    }

    @Test
    void aBlankSearchListsEverything() throws Exception {
        for (var key : PROVIDERS) {
            var all = json(list(key)).get("total").asInt();
            assertTrue(all > 0, key);
            assertEquals(all, json(list(key + "?q=")).get("total").asInt(), key);
            assertEquals(all, json(list(key + "?q=   ")).get("total").asInt(), key);
            assertEquals(0, json(list(key + "?q=pfilt&archived=true")).get("total").asInt(), key);
            assertEquals(200, list(key + "/lookup?q=pfilt").getStatus());
        }
        assertEquals(200, list("news?q=pfilt").getStatus());
    }

    // Referans seçici listeyle aynı aramayı kullanır.
    @ParameterizedTest
    @CsvSource({"pfiltisik,2", "PFİLTIŞIK,2", "pfiltışık,2", "ayse pfiltisik,1", "Pfiltışık AYŞE,1", "prof. dr. ayşe,1",
            "ayşe ali pfilt,0", "pfilt%,0"})
    void thePickerMatchesTurkishLettersAndEveryWord(String q, int expected) throws Exception {
        var page = lookup("staff", q, 100);
        var own = page.get("items").findValuesAsText("slug").stream().filter(slug -> slug.startsWith("pfilt-")).toList();
        assertEquals(expected, own.size(), q);
        assertEquals(page.get("items").size(), page.get("total").asInt(), q);
    }

    @Test
    void thePickerSearchesEveryTableBackedCollection() throws Exception {
        assertEquals("Prof. Dr. Ayşe Pfiltışık", lookup("staff", "ayse pfiltisik", 20).get("items").get(0).get("label").asText());
        assertEquals("Pfilt İki", lookup("lectures", "PFILT iki", 20).get("items").get(0).get("label").asText());
        assertEquals("pfilt-s2", lookup("elective-groups", "pfilt SOSYAL", 20).get("items").get(0).get("slug").asText());
        assertEquals(B, lookup("lecture-offerings", B, 20).get("items").get(0).get("slug").asText());
        assertEquals("2091-2092-fall", lookup("academic-terms", "2091-2092 guz", 20).get("items").get(0).get("slug").asText());
    }

    @Test
    void thePickerLimitsTheRowsButCountsEveryMatch() throws Exception {
        for (var i = 0; i < 25; i++) {
            staffDao.save(Staff.builder().firstName("Çok").lastName("Pfiltçok").slug("pfilt-cok-" + i).build());
        }

        var page = lookup("staff", "cok pfiltcok", 7);
        assertEquals(7, page.get("items").size());
        assertEquals(25, page.get("total").asInt());
        assertEquals(25, lookup("staff", "PFİLTÇOK", 5000).get("items").size());
    }

    @Test
    void chosenRecordsAreResolvedByAddressWithoutTheSearch() throws Exception {
        var page = json(list("staff/lookup?slugs=pfilt-b,pfilt-yok,pfilt-a&q=baska"));
        assertEquals(List.of("pfilt-b", "pfilt-a"), slugs(page));
        assertEquals(2, page.get("total").asInt());

        var tooMany = IntStream.rangeClosed(1, 101).mapToObj(i -> "pfilt-x" + i).toList();
        assertEquals(400, list("staff/lookup?slugs=" + String.join(",", tooMany)).getStatus());
        assertEquals(200, list("staff/lookup?slugs=" + String.join(",", tooMany.subList(0, 100))).getStatus());
    }

    private JsonNode lookup(String key, String q, int limit) throws Exception {
        var response = mvc.perform(get("/api/cms/collections/" + key + "/lookup").param("q", q)
                .param("limit", String.valueOf(limit))).andReturn().getResponse();
        assertEquals(200, response.getStatus(), response.getContentAsString(StandardCharsets.UTF_8));
        return json(response);
    }

    // Veritabanında başka kayıt olabilir; toplam sayfayla tutmalı, karşılaştırma bu testin kayıtlarıyla.
    private Set<String> found(String key, String q) throws Exception {
        var response = mvc.perform(get("/api/cms/collections/" + key).param("q", q).param("limit", "100")
                .header("Authorization", "Bearer " + token)).andReturn().getResponse();
        assertEquals(200, response.getStatus(), response.getContentAsString(StandardCharsets.UTF_8));
        var page = json(response);
        assertEquals(page.get("items").size(), page.get("total").asInt(), q);
        var own = new HashSet<>(slugs(page));
        own.removeIf(slug -> !slug.startsWith("pfilt") && !slug.startsWith("2091-") && !slug.startsWith("2092-"));
        return own;
    }

    private void assertProblem(String path, String expected) throws Exception {
        var response = list(path);
        assertAll(path,
                () -> assertEquals(400, response.getStatus()),
                () -> assertTrue(response.getContentType().startsWith("application/problem+json")),
                () -> assertTrue(response.getContentAsString(StandardCharsets.UTF_8).contains(expected)));
    }

    // Veritabanında başka kayıt olabilir: yalnız bu testin kayıtları karşılaştırılır, toplam ise sayfanın kendisiyle.
    private void assertFound(String path, String... expected) throws Exception {
        var page = json(list(path + "&limit=100"));
        var own = slugs(page).stream()
                .filter(slug -> slug.startsWith("pfilt") || slug.startsWith("2091-") || slug.startsWith("2092-")).toList();
        assertEquals(Set.of(expected), new HashSet<>(own), path);
        assertEquals(expected.length, own.size(), path);
        assertEquals(page.get("items").size(), page.get("total").asInt(), path);
    }

    private List<String> slugs(JsonNode page) {
        var slugs = new ArrayList<String>();
        page.get("items").forEach(item -> slugs.add(item.get("slug").asText()));
        return slugs;
    }

    private MockHttpServletResponse list(String path) throws Exception {
        return mvc.perform(get("/api/cms/collections/" + path).header("Authorization", "Bearer " + token))
                .andReturn().getResponse();
    }

    private JsonNode json(MockHttpServletResponse response) throws Exception {
        return new ObjectMapper().readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    private void offering(Lecture lecture, String year, Semester semester, int group, Staff staff, InstructionLanguage language) {
        lectureOfferingDao.save(LectureOffering.builder().lecture(lecture).academicYear(year).semester(semester)
                .groupNumber(group).staff(staff).instructorRawName(staff == null ? "Hoca" : null).language(language).build());
    }

    private void term(String year, Semester semester, LocalDate start) {
        academicTermDao.save(AcademicTerm.builder().academicYear(year).semester(semester)
                .startDate(start).endDate(start.plusMonths(4)).build());
    }
}
