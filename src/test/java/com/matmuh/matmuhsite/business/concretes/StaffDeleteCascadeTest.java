package com.matmuh.matmuhsite.business.concretes;

import com.matmuh.matmuhsite.business.abstracts.CalendarService;
import com.matmuh.matmuhsite.business.abstracts.EnrollmentService;
import com.matmuh.matmuhsite.business.abstracts.LectureNoteService;
import com.matmuh.matmuhsite.business.abstracts.LectureService;
import com.matmuh.matmuhsite.business.abstracts.StaffService;
import com.matmuh.matmuhsite.core.dtos.calendar.response.CalendarOccurrenceDto;
import com.matmuh.matmuhsite.core.dtos.calendar.response.CalendarOccurrenceKind;
import com.matmuh.matmuhsite.core.dtos.calendar.response.WeeklySlotDto;
import com.matmuh.matmuhsite.core.dtos.enrollment.response.EnrollmentDto;
import com.matmuh.matmuhsite.dataAccess.abstracts.AcademicTermDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.EnrollmentDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.LectureDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.LectureOfferingDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.ScheduleSlotDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.StaffDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.UserDao;
import com.matmuh.matmuhsite.entities.AcademicTerm;
import com.matmuh.matmuhsite.entities.Enrollment;
import com.matmuh.matmuhsite.entities.Lecture;
import com.matmuh.matmuhsite.entities.LectureOffering;
import com.matmuh.matmuhsite.entities.Role;
import com.matmuh.matmuhsite.entities.ScheduleSlot;
import com.matmuh.matmuhsite.entities.Semester;
import com.matmuh.matmuhsite.entities.Staff;
import com.matmuh.matmuhsite.entities.StaffGroup;
import com.matmuh.matmuhsite.entities.StaffHistory;
import com.matmuh.matmuhsite.entities.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

// history=delete ile personel silinince açılışları JPA cascade ile gider; açılışa bağlı satırlar da açılış ve ders
// silmedeki kuralla (OfferingDependents) düşmeli. Kural ayrıntıları LectureOfferingDeleteCascadeTest'te.
@SpringBootTest
class StaffDeleteCascadeTest {

    private static final String MARK = "staff-delete-cascade-test";
    private static final String EMAIL = MARK + "@std.yildiz.edu.tr";
    private static final String YEAR = "2092-2093";
    private static final LocalDate EXAM_DAY = LocalDate.of(2092, 12, 1);

    private record Seeded(LectureOffering offering, UUID slot, UUID enrollment, UUID exam, String examTitle, UUID note) {
    }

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
    private UserDao userDao;

    @Autowired
    private StaffService staffService;
    @Autowired
    private StaffCollectionProvider staffCollectionProvider;
    @Autowired
    private LectureService lectureService;
    @Autowired
    private CalendarService calendarService;
    @Autowired
    private EnrollmentService enrollmentService;
    @Autowired
    private LectureNoteService lectureNoteService;

    @Autowired
    private JdbcTemplate jdbc;

    private User student;
    private Lecture lecture;
    private Staff leaving;
    private Staff staying;
    private Seeded first;
    private Seeded second;
    private Seeded other;

    @BeforeEach
    void seed() {
        cleanUp();

        student = userDao.save(User.builder()
                .email(EMAIL)
                .firstName("Test")
                .lastName("Student")
                .authorities(Set.of(Role.ROLE_USER))
                .build());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(student, null, student.getAuthorities()));

        lecture = lectureDao.save(Lecture.builder().code(MARK).name(MARK).slug(MARK).build());
        academicTermDao.save(AcademicTerm.builder()
                .academicYear(YEAR)
                .semester(Semester.FALL)
                .startDate(LocalDate.of(2092, 9, 15))
                .endDate(LocalDate.of(2093, 1, 15))
                .build());
        leaving = staff("leaving");
        staying = staff("staying");
        first = offering(leaving, 1, DayOfWeek.MONDAY);
        second = offering(leaving, 2, DayOfWeek.TUESDAY);
        other = offering(staying, 3, DayOfWeek.WEDNESDAY);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        cleanUp();
    }

    @Test
    void deletedStaffTakesOfferingsSlotsEnrollmentsAndExamsWithThem() {
        assertEquals(Set.of(first.examTitle(), second.examTitle(), other.examTitle()), examsOnThePublicCalendar());

        staffService.deleteStaff(leaving.getId(), StaffHistory.DELETE);

        assertTrue(isDeleted("staff", leaving.getId()));
        assertDependentsAreGone(first);
        assertDependentsAreGone(second);
        assertEquals(Set.of(other.examTitle()), examsOnThePublicCalendar(), "GET /api/calendar shows an exam of the deleted staff member");
    }

    // CMS `staff` koleksiyonu REST ile aynı silme yolundan geçmeli.
    @Test
    void deletingThroughTheCmsCollectionFollowsTheSameRule() {
        staffCollectionProvider.delete(leaving.getSlug(), null, "delete");

        assertTrue(isDeleted("staff", leaving.getId()));
        assertDependentsAreGone(first);
        assertDependentsAreGone(second);
        assertEquals(Set.of(other.examTitle()), examsOnThePublicCalendar());
    }

    @Test
    void notesSurviveUnboundAndStayReadable() {
        staffService.deleteStaff(leaving.getId(), StaffHistory.DELETE);

        for (var noteId : List.of(first.note(), second.note())) {
            assertFalse(isDeleted("lecture_notes", noteId));
            assertNull(lectureNoteService.getLectureNoteById(noteId).getOffering());
            assertTrue(lectureService.getLectureNotes(lecture.getId(), null).stream().anyMatch(note -> note.getId().equals(noteId)),
                    "GET /api/lectures/{id}/notes lost a note of the deleted staff member's offering");
        }
    }

    @Test
    void offeringsOfOtherStaffAreUntouched() {
        staffService.deleteStaff(leaving.getId(), StaffHistory.DELETE);

        assertEquals(List.of(other.slot()), weeklySlotIds());
        assertEquals(List.of(other.offering().getId()), myOfferingIds());
        assertEquals(1, count("enrollments", other.enrollment()));
        assertNotNull(lectureNoteService.getLectureNoteById(other.note()).getOffering());
        assertEquals(Set.of(other.offering().getId()), offeringsOnMyCalendar());
    }

    @Test
    void staffWithoutOfferingsCanBeDeleted() {
        var assistant = staff("no-offerings");

        staffService.deleteStaff(assistant.getId(), StaffHistory.DELETE);

        assertTrue(isDeleted("staff", assistant.getId()));
        assertEquals(3, weeklySlotIds().size());
    }

    private void assertDependentsAreGone(Seeded seeded) {
        assertTrue(isDeleted("lecture_offerings", seeded.offering().getId()));
        assertEquals(0, count("schedule_slots", seeded.slot()), "schedule_slots row survived");
        assertEquals(0, count("enrollments", seeded.enrollment()), "enrollments row survived");
        assertEquals(0, count("calendar_events", seeded.exam()), "calendar_events row survived");
    }

    private Staff staff(String suffix) {
        return staffDao.save(Staff.builder()
                .firstName("Test")
                .lastName(suffix)
                .slug(MARK + "-" + suffix)
                .groups(new LinkedHashSet<>(Set.of(StaffGroup.ACADEMIC)))
                .build());
    }

    private Seeded offering(Staff instructor, int group, DayOfWeek day) {
        var offering = lectureOfferingDao.save(LectureOffering.builder()
                .lecture(lecture)
                .staff(instructor)
                .academicYear(YEAR)
                .semester(Semester.FALL)
                .groupNumber(group)
                .build());
        var slot = scheduleSlotDao.save(ScheduleSlot.builder()
                .lectureOffering(offering)
                .dayOfWeek(day)
                .startTime(LocalTime.of(9, 0))
                .endTime(LocalTime.of(11, 50))
                .classroom("TEST-1")
                .build());
        var enrollment = enrollmentDao.save(Enrollment.builder().user(student).lectureOffering(offering).build());

        var examId = UUID.randomUUID();
        var examTitle = MARK + "-" + group;
        jdbc.update("""
                INSERT INTO calendar_events (id, type, exam_type, lecture_offering_id, title, starts_at, ends_at, all_day, classroom)
                VALUES (?, 'EXAM', 'FINAL', ?, ?, ?, ?, false, 'TEST-1')
                """, examId, offering.getId(), examTitle, EXAM_DAY.atTime(10, 0), EXAM_DAY.atTime(12, 0));
        var noteId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO lecture_notes (id, lecture_id, lecture_offering_id, title, review_status, type, view_count,
                                           created_at, updated_at, is_deleted, created_by_id)
                VALUES (?, ?, ?, ?, 'APPROVED', 'OTHER', 0, now(), now(), false, ?)
                """, noteId, lecture.getId(), offering.getId(), MARK, student.getId());

        return new Seeded(offering, slot.getId(), enrollment.getId(), examId, examTitle, noteId);
    }

    private Set<String> examsOnThePublicCalendar() {
        return calendarService.getCalendar(EXAM_DAY, EXAM_DAY).stream()
                .filter(occurrence -> occurrence.kind() == CalendarOccurrenceKind.EXAM)
                .map(CalendarOccurrenceDto::title)
                .collect(Collectors.toSet());
    }

    private Set<UUID> offeringsOnMyCalendar() {
        return calendarService.getMyCalendar(student.getId(), EXAM_DAY.minusDays(7), EXAM_DAY).stream()
                .map(CalendarOccurrenceDto::offeringId)
                .collect(Collectors.toSet());
    }

    private List<UUID> weeklySlotIds() {
        return calendarService.getWeeklySchedule(YEAR, Semester.FALL, null, null).slots().stream()
                .map(WeeklySlotDto::id)
                .toList();
    }

    private List<UUID> myOfferingIds() {
        return enrollmentService.getMyEnrollments(EMAIL, null).stream()
                .map(EnrollmentDto::lectureOfferingId)
                .toList();
    }

    private boolean isDeleted(String table, UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT is_deleted FROM " + table + " WHERE id = ?", Boolean.class, id));
    }

    private int count(String table, UUID id) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE id = ?", Integer.class, id);
    }

    private void cleanUp() {
        var offerings = "(SELECT id FROM lecture_offerings WHERE academic_year = ?)";
        jdbc.update("DELETE FROM enrollments WHERE lecture_offering_id IN " + offerings, YEAR);
        jdbc.update("DELETE FROM schedule_slots WHERE lecture_offering_id IN " + offerings, YEAR);
        jdbc.update("DELETE FROM calendar_events WHERE lecture_offering_id IN " + offerings, YEAR);
        jdbc.update("DELETE FROM lecture_notes WHERE lecture_id IN (SELECT id FROM lectures WHERE code = ?)", MARK);
        jdbc.update("DELETE FROM lecture_offerings WHERE academic_year = ?", YEAR);
        jdbc.update("DELETE FROM lectures WHERE code = ?", MARK);
        jdbc.update("DELETE FROM academic_terms WHERE academic_year = ?", YEAR);
        jdbc.update("DELETE FROM staff_groups WHERE staff_id IN (SELECT id FROM staff WHERE slug LIKE ?)", MARK + "%");
        jdbc.update("DELETE FROM staff WHERE slug LIKE ?", MARK + "%");
        jdbc.update("DELETE FROM authorities WHERE user_id IN (SELECT id FROM users WHERE email = ?)", EMAIL);
        jdbc.update("DELETE FROM users WHERE email = ?", EMAIL);
    }
}
