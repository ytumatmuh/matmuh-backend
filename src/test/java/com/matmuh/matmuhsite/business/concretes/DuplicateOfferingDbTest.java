package com.matmuh.matmuhsite.business.concretes;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.matmuh.matmuhsite.business.abstracts.LectureOfferingImportService;
import com.matmuh.matmuhsite.business.abstracts.LectureOfferingService;
import com.matmuh.matmuhsite.core.dtos.lectureOfferings.request.CreateLectureOfferingRequestDto;
import com.matmuh.matmuhsite.core.dtos.lectureOfferings.request.ImportOfferingsRequestDto;
import com.matmuh.matmuhsite.core.dtos.lectureOfferings.request.UpdateLectureOfferingRequestDto;
import com.matmuh.matmuhsite.core.dtos.lectureOfferings.response.ImportResultDto;
import com.matmuh.matmuhsite.core.exceptions.ResourceAlreadyExistsException;
import com.matmuh.matmuhsite.core.security.JwtService;
import com.matmuh.matmuhsite.dataAccess.abstracts.LectureDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.LectureOfferingDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.UserDao;
import com.matmuh.matmuhsite.entities.Lecture;
import com.matmuh.matmuhsite.entities.LectureOffering;
import com.matmuh.matmuhsite.entities.Role;
import com.matmuh.matmuhsite.entities.Semester;
import com.matmuh.matmuhsite.entities.User;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

// Aynı ders + yıl + yarıyıl + grup elle ikinci kez açılınca istatistik sayfası dönemi iki kez gösteriyordu.
// Gerçek Postgres, gerçek filtre zinciri ve EDITOR kimliğiyle.
@SpringBootTest
class DuplicateOfferingDbTest {

    private static final String CODE = "DUPOFFERING1";
    private static final String YEAR = "2001-2002";
    private static final String EMAIL = "duplicate-offering-test@std.yildiz.edu.tr";
    private static final String CMS = "/api/cms/collections/lecture-offerings";
    private static final String SLUG = "dupoffering1-2001-2002-fall-";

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
    private LectureDao lectureDao;
    @Autowired
    private LectureOfferingDao lectureOfferingDao;
    @Autowired
    private LectureOfferingService lectureOfferingService;
    @Autowired
    private LectureOfferingImportService importService;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;
    private String token;
    private Lecture lecture;

    @BeforeEach
    void seed() {
        cleanUp();
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
        token = jwtService.generateToken(userDao.save(User.builder().email(EMAIL).firstName("Test").lastName("Editor")
                .authorities(Set.of(Role.ROLE_USER, Role.ROLE_EDITOR)).build()));
        lecture = lectureDao.save(Lecture.builder().code(CODE).name(CODE).slug("dupoffering1").build());
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM lecture_offerings WHERE lecture_id IN (SELECT id FROM lectures WHERE code = ?)", CODE);
        jdbc.update("DELETE FROM lectures WHERE code = ?", CODE);
        jdbc.update("DELETE FROM authorities WHERE user_id IN (SELECT id FROM users WHERE email = ?)", EMAIL);
        jdbc.update("DELETE FROM users WHERE email = ?", EMAIL);
    }

    @Test
    void restCreateOfAnExistingKeyIs409InBothLanguages() throws Exception {
        assertEquals(201, restCreate("2", "tr").getStatus());

        var turkish = restCreate("2", "tr");
        var english = restCreate("2", "en");

        assertEquals(409, turkish.getStatus());
        assertEquals("RESOURCE_ALREADY_EXISTS", json(turkish).get("errorCode").asText());
        assertEquals("DUPOFFERING1 dersinin 2001-2002 Güz dönemi için 2. grup kaydı zaten var.",
                json(turkish).get("message").asText());
        assertEquals("DUPOFFERING1 already has a record for 2001-2002 Fall, group 2.",
                json(english).get("message").asText());
        assertEquals(1, live());
        assertEquals(201, restCreate("3", "tr").getStatus());
    }

    // Doğrulama " 2001-2002 " değerini geçiriyor; kırpılmasaydı aynı dönem ikinci kez açılırdı.
    @Test
    void spacesAroundTheYearDoNotMakeAnotherKey() throws Exception {
        insert(2);
        var other = insert(3);
        var spaced = body("2").replace(YEAR, " " + YEAR + " ");

        assertEquals(409, mvcResponse(post("/api/lectures/" + lecture.getId() + "/offerings").content(spaced), "tr").getStatus());
        assertEquals(409, restPatch(other, spaced).getStatus());
        assertEquals(200, restPatch(other, body("3").replace(YEAR, " " + YEAR + " ")).getStatus());
        assertEquals(YEAR, lectureOfferingDao.findById(other).orElseThrow().getAcademicYear());
    }

    // Gönderilmeyen grup 1 sayılır; aktarım grubu zorunlu tuttuğu için onun yazdığı 1 ile aynı kayıttır.
    @Test
    void aMissingGroupNumberMeansGroupOne() throws Exception {
        assertEquals(ImportResultDto.Status.CREATED, importRow(1).getStatus());

        assertEquals(409, restCreate("null", "tr").getStatus());
        assertEquals(1, live());
    }

    @Test
    void cmsCreateOfAnExistingKeyIs409InBothLanguages() throws Exception {
        assertEquals(201, cmsCreate(2, "tr").getStatus());

        var turkish = cmsCreate(2, "tr");
        var english = cmsCreate(2, "en");

        assertEquals(409, turkish.getStatus());
        assertEquals("DUPOFFERING1 dersinin 2001-2002 Güz dönemi için 2. grup kaydı zaten var.",
                json(turkish).get("detail").asText());
        assertEquals("DUPOFFERING1 already has a record for 2001-2002 Fall, group 2.",
                json(english).get("detail").asText());
        assertEquals(1, live());
    }

    @Test
    void aSoftDeletedRecordDoesNotBlockItsKey() throws Exception {
        lectureOfferingService.deleteOffering(insert(2));

        assertEquals(201, restCreate("2", "tr").getStatus());
        var other = insert(3);
        jdbc.update("UPDATE lecture_offerings SET is_deleted = true WHERE group_number = 2 AND academic_year = ?", YEAR);
        assertEquals(200, restPatch(other, "{\"groupNumber\":2}").getStatus());
    }

    @Test
    void restUpdateOntoAnExistingRecordIs409AndChangesNothing() throws Exception {
        insert(1);
        var second = insert(2);
        var spring = lectureOfferingDao.save(offering(1, Semester.SPRING)).getId();

        assertEquals(409, restPatch(second, "{\"groupNumber\":1,\"instructorRawName\":\"Yeni\"}").getStatus());
        assertEquals(409, restPatch(spring, "{\"semester\":\"FALL\"}").getStatus());

        assertEquals(2, group(second));
        assertEquals("Hoca", lectureOfferingDao.findById(second).orElseThrow().getInstructorRawName());
        assertEquals(200, restPatch(second, "{\"groupNumber\":3}").getStatus());
        assertEquals(3, group(second));
    }

    @Test
    void savingWithoutChangingTheKeyKeepsWorking() throws Exception {
        var id = insert(2);

        assertEquals(200, restPatch(id, "{\"instructorRawName\":\"Yeni\"}").getStatus());
        assertEquals(200, restPatch(id, body("2")).getStatus());
        assertEquals(200, cmsSave(2, 2).getStatus());
        assertEquals("CMS Hoca", lectureOfferingDao.findById(id).orElseThrow().getInstructorRawName());
    }

    @Test
    void cmsUpdateOntoAnExistingRecordIs409() throws Exception {
        insert(1);
        var second = insert(2);

        assertEquals(409, cmsSave(2, 1).getStatus());
        assertEquals(2, group(second));
        assertEquals(200, cmsSave(2, 3).getStatus());
        assertEquals(3, group(second));
    }

    @Test
    void oneOfTwoExistingDuplicatesCanBeRepairedOverRest() throws Exception {
        insert(2);
        var copy = insert(2);

        assertEquals(200, restPatch(copy, "{\"groupNumber\":2,\"instructorRawName\":\"Yeni\"}").getStatus());
        assertEquals(200, restPatch(copy, "{\"groupNumber\":3}").getStatus());
        assertEquals(3, group(copy));
    }

    // Kopyalar aynı adresi paylaşır; önceden CMS ikisini de bulamıyor, editör hiçbirini açamıyordu.
    @Test
    void oneOfTwoExistingDuplicatesCanBeRepairedInTheCms() throws Exception {
        var first = insert(2);
        var copy = insert(2);
        jdbc.update("UPDATE lecture_offerings SET created_at = created_at - interval '1 day' WHERE id = ?", first);

        var read = mvcResponse(get(CMS + "/" + SLUG + "2"), "tr");
        assertEquals(200, read.getStatus());
        assertEquals(first.toString(), json(read).get("id").asText());

        var refused = mvcResponse(delete(CMS + "/" + SLUG + "2").param("version", "0"), "tr");
        assertEquals(409, refused.getStatus());
        assertEquals("Bu adreste 2 dönem kaydı var, hangisinin silineceği belli değil. "
                + "Önce birini düzenleyip grup numarasını değiştirin.", json(refused).get("detail").asText());
        assertEquals(2, live());

        assertEquals(200, cmsSave(2, 2).getStatus());
        assertEquals(200, cmsSave(2, 9).getStatus());
        assertEquals(9, group(first));
        assertEquals(2, group(copy));
        assertEquals(200, mvcResponse(delete(CMS + "/" + SLUG + "9").param("version", "0"), "tr").getStatus());
        assertEquals(1, live());
    }

    @Test
    void theImportStillMergesIntoTheExistingRecord() {
        var id = insert(2);

        var result = importRow(2);

        assertEquals(ImportResultDto.Status.UPDATED, result.getStatus());
        assertEquals(id, result.getOfferingId());
        assertEquals("OBS Hoca", lectureOfferingDao.findById(id).orElseThrow().getInstructorRawName());
        assertEquals(1, live());
    }

    // Kopyası olan satır bugün de yazılamıyor; düşen satır ötekileri geri almaz.
    @Test
    void anImportRowThatHitsDuplicatesFailsAloneAsBefore() {
        insert(2);
        insert(2);

        var result = importService.importOfferings(new ImportOfferingsRequestDto(List.of(row(2), row(3))));

        assertEquals(List.of(ImportResultDto.Status.FAILED, ImportResultDto.Status.CREATED),
                result.getResults().stream().map(ImportResultDto.RowResult::getStatus).toList());
        assertEquals(3, live());
    }

    @Test
    void twoParallelCreatesLeaveOneRecord() {
        var failure = assertThrows(ExecutionException.class, () -> whileAnotherCreateIsOpen(
                () -> lectureOfferingService.createOffering(lecture.getId(), request(2))));

        assertInstanceOf(ResourceAlreadyExistsException.class, failure.getCause());
        assertEquals(1, live());
    }

    @Test
    void anUpdateParallelToACreateCannotTakeTheSameKey() {
        var other = insert(3);
        var update = new UpdateLectureOfferingRequestDto();
        update.setGroupNumber(2);

        var failure = assertThrows(ExecutionException.class, () -> whileAnotherCreateIsOpen(
                () -> lectureOfferingService.updateOffering(other, update)));

        assertInstanceOf(ResourceAlreadyExistsException.class, failure.getCause());
        assertEquals(3, group(other));
    }

    @Test
    void anImportParallelToACreateMergesIntoIt() throws Exception {
        var result = whileAnotherCreateIsOpen(() -> importRow(2));

        assertEquals(ImportResultDto.Status.UPDATED, result.getStatus());
        assertEquals(1, live());
    }

    private <T> T whileAnotherCreateIsOpen(Supplier<T> action) throws Exception {
        var second = new TransactionTemplate(transactionManager).execute(status -> {
            lectureOfferingService.createOffering(lecture.getId(), request(2));
            lectureOfferingDao.flush();
            var running = CompletableFuture.supplyAsync(action);
            assertThrows(TimeoutException.class, () -> running.get(1, TimeUnit.SECONDS), "must wait for the open create");
            return running;
        });
        return second.get(20, TimeUnit.SECONDS);
    }

    private MockHttpServletResponse restCreate(String group, String language) throws Exception {
        return mvcResponse(post("/api/lectures/" + lecture.getId() + "/offerings").content(body(group)), language);
    }

    private MockHttpServletResponse restPatch(UUID id, String body) throws Exception {
        return mvcResponse(patch("/api/lecture-offerings/" + id).content(body), "tr");
    }

    private MockHttpServletResponse cmsCreate(int group, String language) throws Exception {
        return mvcResponse(post(CMS).param("locale", "tr").content("{\"data\":" + cmsData(group) + "}"), language);
    }

    private MockHttpServletResponse cmsSave(int from, int to) throws Exception {
        return mvcResponse(put(CMS + "/" + SLUG + from).content("{\"version\":0,\"data\":" + cmsData(to) + "}"), "tr");
    }

    private MockHttpServletResponse mvcResponse(MockHttpServletRequestBuilder request, String language) throws Exception {
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + token)
                .header("Accept-Language", language)).andReturn().getResponse();
    }

    private String body(String group) {
        return "{\"academicYear\":\"" + YEAR + "\",\"semester\":\"FALL\",\"groupNumber\":" + group + "}";
    }

    private String cmsData(int group) {
        return "{\"lectureCode\":\"" + CODE + "\",\"academicYear\":\"" + YEAR + "\",\"semester\":\"FALL\",\"groupNumber\":"
                + group + ",\"instructorRawName\":\"CMS Hoca\"}";
    }

    private JsonNode json(MockHttpServletResponse response) throws Exception {
        return new ObjectMapper().readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    private CreateLectureOfferingRequestDto request(int group) {
        var request = new CreateLectureOfferingRequestDto();
        request.setAcademicYear(YEAR);
        request.setSemester(Semester.FALL);
        request.setGroupNumber(group);
        return request;
    }

    private ImportResultDto.RowResult importRow(int group) {
        return importService.importOfferings(new ImportOfferingsRequestDto(List.of(row(group)))).getResults().get(0);
    }

    private ImportOfferingsRequestDto.Row row(int group) {
        var row = new ImportOfferingsRequestDto.Row();
        row.setLectureCode(CODE);
        row.setAcademicYear(YEAR);
        row.setSemester(Semester.FALL);
        row.setGroupNumber(group);
        row.setInstructorRawName("OBS Hoca");
        return row;
    }

    private UUID insert(int group) {
        return lectureOfferingDao.save(offering(group, Semester.FALL)).getId();
    }

    private LectureOffering offering(int group, Semester semester) {
        return LectureOffering.builder().lecture(lecture).academicYear(YEAR).semester(semester)
                .groupNumber(group).instructorRawName("Hoca").build();
    }

    private int group(UUID id) {
        return lectureOfferingDao.findById(id).orElseThrow().getGroupNumber();
    }

    private int live() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM lecture_offerings WHERE academic_year = ? AND is_deleted = false",
                Integer.class, YEAR);
    }
}
