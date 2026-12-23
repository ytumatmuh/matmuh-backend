package com.matmuh.matmuhsite.business.concretes;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.matmuh.matmuhsite.business.abstracts.LectureOfferingImportService;
import com.matmuh.matmuhsite.business.abstracts.LectureOfferingService;
import com.matmuh.matmuhsite.business.abstracts.StaffService;
import com.matmuh.matmuhsite.core.dtos.examStatistic.request.SaveExamStatisticRequestDto;
import com.matmuh.matmuhsite.core.dtos.gradeDistribution.request.SaveGradeResultRequestDto;
import com.matmuh.matmuhsite.core.dtos.lectureOfferings.request.CreateLectureOfferingRequestDto;
import com.matmuh.matmuhsite.core.dtos.lectureOfferings.request.ImportOfferingsRequestDto;
import com.matmuh.matmuhsite.core.dtos.lectureOfferings.request.UpdateLectureOfferingRequestDto;
import com.matmuh.matmuhsite.core.dtos.lectureOfferings.response.ImportResultDto;
import com.matmuh.matmuhsite.core.exceptions.ResourceNotFoundException;
import com.matmuh.matmuhsite.core.security.JwtService;
import com.matmuh.matmuhsite.dataAccess.abstracts.AcademicTermDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.EnrollmentDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.LectureDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.LectureOfferingDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.ScheduleSlotDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.StaffDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.UserDao;
import com.matmuh.matmuhsite.entities.AcademicTerm;
import com.matmuh.matmuhsite.entities.Enrollment;
import com.matmuh.matmuhsite.entities.ExamPeriod;
import com.matmuh.matmuhsite.entities.ExamType;
import com.matmuh.matmuhsite.entities.InstructionLanguage;
import com.matmuh.matmuhsite.entities.Lecture;
import com.matmuh.matmuhsite.entities.LectureOffering;
import com.matmuh.matmuhsite.entities.Role;
import com.matmuh.matmuhsite.entities.ScheduleSlot;
import com.matmuh.matmuhsite.entities.Semester;
import com.matmuh.matmuhsite.entities.Staff;
import com.matmuh.matmuhsite.entities.StaffGroup;
import com.matmuh.matmuhsite.entities.StaffHistory;
import com.matmuh.matmuhsite.entities.User;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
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

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

// Personel silinirken geçmişi kalsın mı sorusunun iki cevabı. keep: verdiği dersler sitede olduğu gibi
// durur, yalnız kişiye giden bağ yerini adına bırakır.
@SpringBootTest
class StaffHistoryDbTest {

    private static final String CODE = "KEEPHISTORY1";
    private static final String YEAR = "2003-2004";
    private static final String SLUG = "keephistory-ayse-yilmaz";
    private static final String NAME = "Ayşe Yılmaz";
    private static final String EMAIL = "keep-history-test@std.yildiz.edu.tr";
    private static final String OFFERING_SLUG = "keephistory1-2003-2004-fall-";
    private static final Set<String> LINK_FIELDS = Set.of("staff", "staffId", "staffSlug", "instructorRawName",
            "timeStamp", "correlationId");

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
    private StaffDao staffDao;
    @Autowired
    private LectureDao lectureDao;
    @Autowired
    private AcademicTermDao academicTermDao;
    @Autowired
    private LectureOfferingDao lectureOfferingDao;
    @Autowired
    private ScheduleSlotDao scheduleSlotDao;
    @Autowired
    private EnrollmentDao enrollmentDao;
    @Autowired
    private StaffService staffService;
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
    private User admin;
    private Lecture lecture;
    private Staff leaving;
    private Staff staying;
    private UUID first;
    private UUID second;
    private UUID other;

    @BeforeEach
    void seed() {
        cleanUp();
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
        admin = userDao.save(User.builder().email(EMAIL).firstName("Test").lastName("Admin")
                .authorities(Set.of(Role.ROLE_USER, Role.ROLE_ADMIN)).build());
        token = jwtService.generateToken(admin);

        lecture = lectureDao.save(Lecture.builder().code(CODE).name(CODE).slug("keephistory1").build());
        academicTermDao.save(AcademicTerm.builder().academicYear(YEAR).semester(Semester.FALL)
                .startDate(LocalDate.of(2003, 9, 15)).endDate(LocalDate.of(2004, 1, 15)).build());
        leaving = staff("Ayşe", "Yılmaz", SLUG);
        staying = staff("Veli", "Kaya", "keephistory-veli-kaya");
        first = offering(leaving, 1, DayOfWeek.MONDAY, "OBS YAZIMI");
        second = offering(leaving, 2, DayOfWeek.TUESDAY, null);
        other = offering(staying, 3, DayOfWeek.WEDNESDAY, null);
    }

    @AfterEach
    void cleanUp() {
        var offerings = "(SELECT id FROM lecture_offerings WHERE academic_year = '" + YEAR + "')";
        var staff = "(SELECT id FROM staff WHERE slug LIKE 'keephistory-%')";
        jdbc.update("DELETE FROM enrollments WHERE lecture_offering_id IN " + offerings);
        jdbc.update("DELETE FROM schedule_slots WHERE lecture_offering_id IN " + offerings);
        jdbc.update("DELETE FROM calendar_events WHERE lecture_offering_id IN " + offerings);
        jdbc.update("DELETE FROM lecture_notes WHERE lecture_id IN (SELECT id FROM lectures WHERE code = ?)", CODE);
        jdbc.update("DELETE FROM grade_distributions WHERE grade_result_id IN "
                + "(SELECT id FROM grade_results WHERE lecture_offering_id IN " + offerings + ")");
        jdbc.update("DELETE FROM grade_results WHERE lecture_offering_id IN " + offerings);
        jdbc.update("DELETE FROM exam_statistics WHERE lecture_offering_id IN " + offerings);
        jdbc.update("DELETE FROM lecture_offering_exam_weights WHERE lecture_offering_id IN " + offerings);
        jdbc.update("DELETE FROM lecture_offerings WHERE academic_year = ?", YEAR);
        jdbc.update("DELETE FROM lectures WHERE code = ?", CODE);
        jdbc.update("DELETE FROM academic_terms WHERE academic_year = ?", YEAR);
        jdbc.update("DELETE FROM staff_groups WHERE staff_id IN " + staff);
        jdbc.update("DELETE FROM staff WHERE slug LIKE 'keephistory-%'");
        jdbc.update("DELETE FROM authorities WHERE user_id IN (SELECT id FROM users WHERE email = ?)", EMAIL);
        jdbc.update("DELETE FROM users WHERE email = ?", EMAIL);
    }

    // Okuyan her uç silmeden önceki ve sonraki yanıtıyla karşılaştırılır; yalnız kişiye giden alanlar değişebilir.
    @Test
    void keepChangesNothingThatThePagesShow() throws Exception {
        var before = pages();

        assertEquals(200, cmsDelete("keep").getStatus());

        var after = pages();
        for (var page : before.keySet()) {
            assertEquals(comparable(before.get(page)), comparable(after.get(page)), page);
        }
        assertTrue(deleted("staff", leaving.getId()));
        assertKeptByName(first);
        assertKeptByName(second);
        assertEquals(staying.getId(), staffOf(other));
        assertNull(instructorRawName(other));
        assertEquals(1, count("enrollments", first));
        assertEquals(1, count("schedule_slots", first));
        assertEquals(1, count("calendar_events", first));
        assertEquals(1, count("grade_results", first));
        assertEquals(1, count("exam_statistics", first));
        assertEquals(1, count("lecture_notes", first));
        assertNoLiveRecordPointsAtADeletedPerson();
    }

    @Test
    void aMissingParameterKeepsOverRestAndCms() throws Exception {
        assertEquals(200, mvcResponse(delete("/api/staff/" + leaving.getId())).getStatus());
        assertKeptByName(first);

        assertEquals(200, mvcResponse(delete("/api/cms/collections/staff/" + staying.getSlug())
                .param("version", String.valueOf(staying.getVersion()))).getStatus());
        assertNull(staffOf(other));
        assertEquals("Veli Kaya", instructorRawName(other));
        assertFalse(deleted("lecture_offerings", other));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void deleteTakesTheRecordsWithThePerson(boolean throughCms) throws Exception {
        var response = throughCms ? cmsDelete("delete")
                : mvcResponse(delete("/api/staff/" + leaving.getId()).param("history", "delete"));

        assertEquals(200, response.getStatus());
        for (var id : List.of(first, second)) {
            assertTrue(deleted("lecture_offerings", id));
            assertEquals(0, count("enrollments", id));
            assertEquals(0, count("schedule_slots", id));
            assertEquals(0, count("calendar_events", id));
        }
        assertFalse(deleted("lecture_offerings", other));
        assertNoLiveRecordPointsAtADeletedPerson();
        var statistics = body(get("/api/lectures/" + lecture.getId() + "/statistics"));
        assertFalse(statistics.contains(NAME));
        assertTrue(statistics.contains("Veli Kaya"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"KEEP", "hepsi", ""})
    void anUnknownValueIs400AndDeletesNothing(String value) throws Exception {
        var expected = "Geçersiz değer: history=" + value + ". Geçerli değerler: keep, delete";

        var cms = cmsDelete(value);
        var rest = mvcResponse(delete("/api/staff/" + leaving.getId()).param("history", value));

        assertEquals(400, cms.getStatus());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON_VALUE, cms.getContentType());
        assertEquals(expected, json(cms).get("detail").asText());
        assertEquals(400, rest.getStatus());
        assertEquals(expected, json(rest).get("message").asText());
        assertFalse(deleted("staff", leaving.getId()));
        assertEquals(leaving.getId(), staffOf(first));
    }

    @Test
    void historyOnAnotherCollectionIs400AndDeletesNothing() throws Exception {
        for (var path : List.of("lectures/keephistory1", "lecture-offerings/" + OFFERING_SLUG + "1",
                "academic-terms/2003-2004-fall", "elective-groups/yok", "news/yok", "announcements/yok")) {
            var response = mvcResponse(delete("/api/cms/collections/" + path).param("version", "0").param("history", "keep"));

            assertEquals(400, response.getStatus(), path);
            assertEquals("history parametresi yalnız personel silinirken kullanılabilir.",
                    json(response).get("detail").asText(), path);
        }
        assertFalse(deleted("lectures", lecture.getId()));
        assertFalse(deleted("lecture_offerings", first));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM academic_terms WHERE academic_year = ?", Integer.class, YEAR));
    }

    @ParameterizedTest
    @ValueSource(strings = {"keep", "delete"})
    void aStaleOrMissingVersionChangesNothing(String history) throws Exception {
        var path = "/api/cms/collections/staff/" + SLUG;

        assertEquals(409, mvcResponse(delete(path).param("version", String.valueOf(leaving.getVersion() + 1))
                .param("history", history)).getStatus());
        assertEquals(400, mvcResponse(delete(path).param("history", history)).getStatus());

        assertFalse(deleted("staff", leaving.getId()));
        assertEquals(leaving.getId(), staffOf(first));
        assertEquals("OBS YAZIMI", instructorRawName(first));
        assertEquals(1, count("schedule_slots", first));
    }

    @Test
    void aKeptRecordCanStillBeEditedAndGivenToSomeoneElse() throws Exception {
        assertEquals(200, cmsDelete("keep").getStatus());
        var address = "/api/cms/collections/lecture-offerings/" + OFFERING_SLUG + "1";
        var data = (ObjectNode) json(mvcResponse(get(address))).get("data");
        assertTrue(data.get("staffSlug").isNull());
        assertEquals(NAME, data.get("instructorName").asText());

        data.put("language", "ENGLISH");
        ((ObjectNode) data.get("scheduleSlots").get(0)).put("endTime", "11:30");
        assertEquals(200, save(address, data).getStatus());
        assertKeptByName(first);
        assertEquals("ENGLISH", jdbc.queryForObject("SELECT language FROM lecture_offerings WHERE id = ?", String.class, first));
        assertEquals(1, count("schedule_slots", first));

        data.put("staffSlug", staying.getSlug());
        assertEquals("Veli Kaya", json(save(address, data)).get("data").get("instructorName").asText());
        assertEquals(staying.getId(), staffOf(first));

        data.put("staffSlug", SLUG);
        assertEquals(400, save(address, data).getStatus());
    }

    // Kişi listesinden silinen hoca aramada ve kendi uçlarında yok; dersi aranınca bulunur.
    @Test
    void thePersonIsGoneButTheLectureIsStillFound() throws Exception {
        assertEquals(200, cmsDelete("keep").getStatus());

        assertFalse(body(get("/api/search").param("q", NAME)).contains(SLUG));
        assertTrue(body(get("/api/search").param("q", CODE)).contains("keephistory1"));
        for (var path : List.of("", "/offerings", "/notes")) {
            assertEquals(404, mvcResponse(get("/api/staff/" + leaving.getId() + path)).getStatus(), path);
        }
        var weekly = json(mvcResponse(get("/api/calendar/weekly").param("academicYear", YEAR).param("semester", "FALL")
                .param("staffId", leaving.getId().toString())));
        assertEquals(0, weekly.get("data").get("slots").size());
    }

    @Test
    void anImportByNameMergesIntoTheKeptRecord() {
        staffService.deleteStaff(leaving.getId(), StaffHistory.KEEP);

        var result = importRow(row(null, "Dr. AYŞE YILMAZ"));

        assertEquals(ImportResultDto.Status.UPDATED, result.getStatus());
        assertEquals(first, result.getOfferingId());
        assertNull(staffOf(first));
        assertEquals("Dr. AYŞE YILMAZ", instructorRawName(first));
        assertEquals(1, count("schedule_slots", first));
        assertEquals(1, count("grade_results", first));
        assertEquals(3, live());
        assertTrue(deleted("staff", leaving.getId()));
    }

    @Test
    void anImportThatStillNamesTheDeletedPersonFailsAloneAndLeavesTheKeptRecord() {
        staffService.deleteStaff(leaving.getId(), StaffHistory.KEEP);

        assertEquals(ImportResultDto.Status.FAILED, importRow(row(leaving.getId(), NAME)).getStatus());

        assertKeptByName(first);
        assertEquals(3, live());
        assertTrue(deleted("staff", leaving.getId()));
    }

    @Test
    void anImportWithTheNewRecordOfTheSamePersonLinksTheKeptRecordAgain() {
        staffService.deleteStaff(leaving.getId(), StaffHistory.KEEP);
        var again = staff("Ayşe", "Yılmaz", SLUG);

        assertEquals(ImportResultDto.Status.UPDATED, importRow(row(again.getId(), null)).getStatus());

        assertEquals(again.getId(), staffOf(first));
        assertNull(staffOf(second));
        assertEquals(3, live());
    }

    // Yalnız adı duran kayıtta hoca çakışması aranmaz (personel kaydı olmayan her hocada olduğu gibi);
    // kişisi duran kayıtta aranmaya devam eder.
    @Test
    void theInstructorConflictCheckNeedsAPersonOnBothSides() {
        assertEquals(1, importRow(movedToTuesday()).getWarnings().size());
        assertEquals(1, slotsOn(first, "MONDAY"));

        staffService.deleteStaff(leaving.getId(), StaffHistory.KEEP);
        var moved = movedToTuesday();
        moved.setStaffId(null);
        moved.setInstructorRawName(NAME);

        assertNull(importRow(moved).getWarnings());
        assertEquals(1, slotsOn(first, "TUESDAY"));

        var clash = row(staying.getId(), null);
        clash.setGroupNumber(2);
        clash.setScheduleSlots(List.of(slot(DayOfWeek.WEDNESDAY)));
        assertEquals(1, importRow(clash).getWarnings().size());
    }

    @Test
    void aRecordOpenedWhileThePersonIsBeingDeletedIsRefused() {
        var failure = assertThrows(ExecutionException.class, () -> whileTheDeleteIsOpen(
                () -> lectureOfferingService.createOffering(lecture.getId(), request(4))));

        assertInstanceOf(ResourceNotFoundException.class, failure.getCause());
        assertEquals(3, live());
        assertNoLiveRecordPointsAtADeletedPerson();
    }

    @Test
    void aRecordGivenToThePersonWhileTheyAreBeingDeletedIsRefused() {
        var update = new UpdateLectureOfferingRequestDto();
        update.setStaffId(leaving.getId());

        var failure = assertThrows(ExecutionException.class, () -> whileTheDeleteIsOpen(
                () -> lectureOfferingService.updateOffering(other, update)));

        assertInstanceOf(ResourceNotFoundException.class, failure.getCause());
        assertEquals(staying.getId(), staffOf(other));
        assertNoLiveRecordPointsAtADeletedPerson();
    }

    @Test
    void anImportRowForThePersonBeingDeletedFails() throws Exception {
        var result = whileTheDeleteIsOpen(() -> importRow(row(leaving.getId(), null)));

        assertEquals(ImportResultDto.Status.FAILED, result.getStatus());
        assertKeptByName(first);
        assertNoLiveRecordPointsAtADeletedPerson();
    }

    @ParameterizedTest
    @EnumSource(StaffHistory.class)
    void aDeleteWaitsForAnOpenAssignmentAndIncludesIt(StaffHistory history) throws Exception {
        var running = new TransactionTemplate(transactionManager).execute(status -> {
            lectureOfferingService.createOffering(lecture.getId(), request(4));
            lectureOfferingDao.flush();
            var deletion = CompletableFuture.runAsync(() -> staffService.deleteStaff(leaving.getId(), history));
            assertThrows(TimeoutException.class, () -> deletion.get(1, TimeUnit.SECONDS), "must wait for the open assignment");
            return deletion;
        });
        running.get(20, TimeUnit.SECONDS);

        assertEquals(history == StaffHistory.KEEP ? 4 : 1, live());
        assertNoLiveRecordPointsAtADeletedPerson();
    }

    // Kayıt silmeden önce okunmuş, sonra yazılıyor: bütün kolonları yazsaydı eski bağı geri getirirdi.
    @ParameterizedTest
    @EnumSource(StaffHistory.class)
    void anEditThatStartedBeforeTheDeleteDoesNotBringTheLinkBack(StaffHistory history) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            var stale = lectureOfferingDao.findById(first).orElseThrow();
            CompletableFuture.runAsync(() -> staffService.deleteStaff(leaving.getId(), history))
                    .orTimeout(20, TimeUnit.SECONDS).join();
            stale.setLanguage(InstructionLanguage.ENGLISH);
        });

        assertEquals(history == StaffHistory.DELETE, deleted("lecture_offerings", first));
        assertNoLiveRecordPointsAtADeletedPerson();
        if (history == StaffHistory.KEEP) {
            assertKeptByName(first);
        }
    }

    private <T> T whileTheDeleteIsOpen(Supplier<T> action) throws Exception {
        var second = new TransactionTemplate(transactionManager).execute(status -> {
            staffService.deleteStaff(leaving.getId(), StaffHistory.KEEP);
            staffDao.flush();
            var running = CompletableFuture.supplyAsync(action);
            assertThrows(TimeoutException.class, () -> running.get(1, TimeUnit.SECONDS), "must wait for the open delete");
            return running;
        });
        return second.get(20, TimeUnit.SECONDS);
    }

    private Map<String, JsonNode> pages() throws Exception {
        var term = new String[]{YEAR, "2003-11-01", "2003-12-31"};
        var requests = new LinkedHashMap<String, MockHttpServletRequestBuilder>();
        requests.put("lecture page", get("/api/lectures/by-code/" + CODE));
        requests.put("statistics", get("/api/lectures/" + lecture.getId() + "/statistics"));
        requests.put("term records", get("/api/lectures/" + lecture.getId() + "/offerings"));
        requests.put("lecture notes", get("/api/lectures/" + lecture.getId() + "/notes"));
        requests.put("notes list", get("/api/lecture-notes").param("lectureId", lecture.getId().toString()));
        requests.put("one term record", get("/api/lecture-offerings/" + first));
        requests.put("weekly schedule", get("/api/calendar/weekly").param("academicYear", term[0]).param("semester", "FALL"));
        requests.put("calendar", get("/api/calendar").param("from", term[1]).param("to", term[2]));
        requests.put("my calendar", get("/api/calendar/me").param("from", term[1]).param("to", term[2]));
        requests.put("my lectures", get("/api/enrollments/me"));
        requests.put("cms list", get("/api/cms/collections/lecture-offerings").param("lectureCode", CODE));
        requests.put("cms record", get("/api/cms/collections/lecture-offerings/" + OFFERING_SLUG + "1"));

        var pages = new LinkedHashMap<String, JsonNode>();
        for (var request : requests.entrySet()) {
            var response = mvcResponse(request.getValue());
            assertEquals(200, response.getStatus(), request.getKey());
            var page = json(response);
            assertEquals(!request.getKey().equals("lecture page"), page.toString().contains(NAME), request.getKey());
            pages.put(request.getKey(), page);
        }
        return pages;
    }

    // Sorgular sırasız dönebiliyor; karşılaştırma sıraya bakmaz.
    private String comparable(JsonNode node) {
        if (node instanceof ArrayNode array) {
            var items = new ArrayList<String>();
            array.forEach(item -> items.add(comparable(item)));
            items.sort(Comparator.naturalOrder());
            return items.toString();
        }
        if (node instanceof ObjectNode object) {
            var fields = new ArrayList<String>();
            object.properties().forEach(field -> {
                if (!LINK_FIELDS.contains(field.getKey())) {
                    fields.add(field.getKey() + "=" + comparable(field.getValue()));
                }
            });
            return fields.toString();
        }
        return node.toString();
    }

    private MockHttpServletResponse cmsDelete(String history) throws Exception {
        return mvcResponse(delete("/api/cms/collections/staff/" + SLUG)
                .param("version", String.valueOf(leaving.getVersion())).param("history", history));
    }

    private MockHttpServletResponse save(String address, ObjectNode data) throws Exception {
        return mvcResponse(put(address).content("{\"version\":0,\"data\":" + data + "}"));
    }

    private String body(MockHttpServletRequestBuilder request) throws Exception {
        var response = mvcResponse(request);
        assertEquals(200, response.getStatus());
        return response.getContentAsString(StandardCharsets.UTF_8);
    }

    private MockHttpServletResponse mvcResponse(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + token)
                .header("Accept-Language", "tr")).andReturn().getResponse();
    }

    private JsonNode json(MockHttpServletResponse response) throws Exception {
        return new ObjectMapper().readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    private Staff staff(String firstName, String lastName, String slug) {
        return staffDao.save(Staff.builder().firstName(firstName).lastName(lastName).academicTitle("Prof. Dr.").slug(slug)
                .groups(new LinkedHashSet<>(Set.of(StaffGroup.ACADEMIC))).build());
    }

    private UUID offering(Staff instructor, int group, DayOfWeek day, String rawName) {
        var offering = lectureOfferingDao.save(LectureOffering.builder().lecture(lecture).staff(instructor)
                .instructorRawName(rawName).academicYear(YEAR).semester(Semester.FALL).groupNumber(group).build());
        scheduleSlotDao.save(ScheduleSlot.builder().lectureOffering(offering).dayOfWeek(day)
                .startTime(LocalTime.of(9, 0)).endTime(LocalTime.of(11, 50)).classroom("TEST-" + group).build());
        enrollmentDao.save(Enrollment.builder().user(admin).lectureOffering(offering).build());
        jdbc.update("""
                INSERT INTO calendar_events (id, type, exam_type, lecture_offering_id, title, starts_at, ends_at, all_day, classroom)
                VALUES (?, 'EXAM', 'FINAL', ?, 'Final', '2003-12-20 10:00', '2003-12-20 12:00', false, 'TEST-1')
                """, UUID.randomUUID(), offering.getId());
        jdbc.update("""
                INSERT INTO lecture_notes (id, lecture_id, lecture_offering_id, title, review_status, type, view_count,
                                           created_at, updated_at, is_deleted, created_by_id)
                VALUES (?, ?, ?, 'Not', 'APPROVED', 'OTHER', 0, now(), now(), false, ?)
                """, UUID.randomUUID(), lecture.getId(), offering.getId(), admin.getId());

        var grade = new SaveGradeResultRequestDto.GradeDetail();
        grade.setLetterGrade("AA");
        grade.setStudentCount(7);
        var grades = new SaveGradeResultRequestDto();
        grades.setClassAverage(new BigDecimal("61.50"));
        grades.setGrades(List.of(grade));
        lectureOfferingService.saveGradeResult(offering.getId(), ExamPeriod.NORMAL, grades);
        lectureOfferingService.saveExamStatistic(offering.getId(), ExamType.FINAL,
                new SaveExamStatisticRequestDto(40, null, 50, 45, 1, new BigDecimal("55.25")));
        return offering.getId();
    }

    private CreateLectureOfferingRequestDto request(int group) {
        var request = new CreateLectureOfferingRequestDto();
        request.setAcademicYear(YEAR);
        request.setSemester(Semester.FALL);
        request.setGroupNumber(group);
        request.setStaffId(leaving.getId());
        return request;
    }

    private ImportResultDto.RowResult importRow(ImportOfferingsRequestDto.Row row) {
        return importService.importOfferings(new ImportOfferingsRequestDto(List.of(row))).getResults().get(0);
    }

    private ImportOfferingsRequestDto.Row row(UUID staffId, String name) {
        var row = new ImportOfferingsRequestDto.Row();
        row.setLectureCode(CODE);
        row.setAcademicYear(YEAR);
        row.setSemester(Semester.FALL);
        row.setGroupNumber(1);
        row.setStaffId(staffId);
        row.setInstructorRawName(name);
        return row;
    }

    private ImportOfferingsRequestDto.Row movedToTuesday() {
        var row = row(leaving.getId(), null);
        row.setScheduleSlots(List.of(slot(DayOfWeek.TUESDAY), slot(DayOfWeek.MONDAY)));
        return row;
    }

    private ImportOfferingsRequestDto.SlotEntry slot(DayOfWeek day) {
        return new ImportOfferingsRequestDto.SlotEntry(day, LocalTime.of(9, 0), LocalTime.of(11, 50), "TEST-9", false);
    }

    private void assertKeptByName(UUID offeringId) {
        assertFalse(deleted("lecture_offerings", offeringId));
        assertNull(staffOf(offeringId));
        assertEquals(NAME, instructorRawName(offeringId));
    }

    private void assertNoLiveRecordPointsAtADeletedPerson() {
        assertEquals(0, jdbc.queryForObject("""
                SELECT count(*) FROM lecture_offerings o JOIN staff s ON s.id = o.staff_id
                WHERE o.academic_year = ? AND o.is_deleted = false AND s.is_deleted = true
                """, Integer.class, YEAR));
    }

    private UUID staffOf(UUID offeringId) {
        return jdbc.queryForObject("SELECT staff_id FROM lecture_offerings WHERE id = ?", UUID.class, offeringId);
    }

    private String instructorRawName(UUID offeringId) {
        return jdbc.queryForObject("SELECT instructor_raw_name FROM lecture_offerings WHERE id = ?", String.class, offeringId);
    }

    private boolean deleted(String table, UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT is_deleted FROM " + table + " WHERE id = ?", Boolean.class, id));
    }

    private int count(String table, UUID offeringId) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE lecture_offering_id = ?", Integer.class, offeringId);
    }

    private int slotsOn(UUID offeringId, String day) {
        return jdbc.queryForObject("SELECT count(*) FROM schedule_slots WHERE lecture_offering_id = ? AND day_of_week = ?",
                Integer.class, offeringId, day);
    }

    private int live() {
        return jdbc.queryForObject("SELECT count(*) FROM lecture_offerings WHERE academic_year = ? AND is_deleted = false",
                Integer.class, YEAR);
    }
}
