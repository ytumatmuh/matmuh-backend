package com.matmuh.matmuhsite.dataAccess.abstracts;

import com.matmuh.matmuhsite.entities.CalendarEvent;
import com.matmuh.matmuhsite.entities.Enrollment;
import com.matmuh.matmuhsite.entities.LectureNote;
import com.matmuh.matmuhsite.entities.LectureOffering;
import com.matmuh.matmuhsite.entities.NoteReviewStatus;
import com.matmuh.matmuhsite.entities.NoteType;
import com.matmuh.matmuhsite.entities.Semester;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// İlişkiyle süzen sorgular yabancı anahtara bakar, hedef satıra değil. Hibernate 7.4'te
// `ilişki.id` hedefe join atıp silinmiş ya da boş ilişkili satırları düşürüyor; her test
// tek sorguyu tam o satırlarla sınar.
@SpringBootTest
@Transactional
class DeletedRelationQueryDbTest {

    private static final String MARK = "deleted-relation-db-test";
    private static final String YEAR = "2094-2095";
    private static final LocalDateTime EVENT_AT = LocalDateTime.of(2094, 10, 5, 10, 0);

    @Autowired
    private LectureNoteDao lectureNoteDao;
    @Autowired
    private CalendarEventDao calendarEventDao;
    @Autowired
    private EnrollmentDao enrollmentDao;
    @Autowired
    private ScheduleSlotDao scheduleSlotDao;
    @Autowired
    private LectureOfferingDao lectureOfferingDao;
    @Autowired
    private RefreshTokenDao refreshTokenDao;
    @Autowired
    private JdbcTemplate jdbc;

    private UUID user;
    private UUID deletedUser;
    private UUID lecture;
    private UUID deletedLecture;
    private UUID offering;
    private UUID deletedOffering;

    @BeforeEach
    void seed() {
        user = user(false);
        deletedUser = user(true);
        lecture = lecture(false);
        deletedLecture = lecture(true);
        offering = offering(lecture, null, 1, false);
        deletedOffering = offering(lecture, null, 2, true);
    }

    @Test
    void noteSearchCountsAndPagesNotesOfADeletedUploader() {
        assertAllPagesReachable(notes(lecture, deletedUser));
    }

    @Test
    void noteSearchCountsAndPagesNotesWithoutAnUploader() {
        assertAllPagesReachable(notes(lecture, null));
    }

    @Test
    void noteSearchCountsAndPagesNotesOfADeletedLecture() {
        assertAllPagesReachable(notes(deletedLecture, user));
    }

    @Test
    void noteSearchFiltersByADeletedLecture() {
        var expected = notes(deletedLecture, user);
        notes(lecture, user);

        assertEquals(sorted(expected), ids(search(deletedLecture, null, 0, 50)));
        assertEquals(expected.size(), search(deletedLecture, null, 0, 2).getTotalElements());
    }

    @Test
    void noteSearchFiltersByUploader() {
        var expected = notes(lecture, user);
        notes(lecture, deletedUser);
        notes(lecture, null);

        assertEquals(sorted(expected), ids(search(null, user, 0, 50)));
        assertEquals(expected.size(), search(null, user, 0, 2).getTotalElements());
    }

    @Test
    void visibleNotesOfADeletedLectureAreFound() {
        var expected = notes(deletedLecture, user);

        var found = lectureNoteDao.findVisibleByLecture(deletedLecture, NoteReviewStatus.APPROVED, false, List.of(NoteType.OTHER));

        assertEquals(sorted(expected), sorted(found.stream().map(LectureNote::getId).toList()));
    }

    @Test
    void notesOfADeletedUploaderAreCounted() {
        notes(lecture, deletedUser);

        assertEquals(5, lectureNoteDao.countByCreatedByIdAndStatus(deletedUser, NoteReviewStatus.APPROVED));
    }

    @Test
    void approvedNotesAreCountedPerLectureEvenIfItIsDeleted() {
        notes(lecture, deletedUser);
        notes(lecture, null);
        notes(deletedLecture, user);

        var counts = lectureNoteDao.countApprovedByLectureIds(List.of(lecture, deletedLecture)).stream()
                .collect(Collectors.toMap(row -> row[0], row -> ((Number) row[1]).longValue()));

        assertEquals(Map.of(lecture, 10L, deletedLecture, 5L), counts);
    }

    @Test
    void termsWithStatisticsCoverDeletedLectures() {
        var orphan = offering(deletedLecture, null, 1, false);
        gradeResult(offering);
        examStatistic(orphan);

        var terms = lectureOfferingDao.findTermsWithStatistics(List.of(lecture, deletedLecture)).stream()
                .collect(Collectors.toMap(row -> row[0], row -> row[1] + "|" + row[2]));

        assertEquals(Map.of(lecture, YEAR + "|FALL", deletedLecture, YEAR + "|FALL"), terms);
    }

    @Test
    void detachUnbindsTheNoteAndKeepsItsId() {
        var bound = note(lecture, user, offering);
        var boundToDeleted = note(lecture, user, deletedOffering);
        var other = note(lecture, user, offering(lecture, null, 3, false));

        assertEquals(2, lectureNoteDao.detachFromOfferings(List.of(offering, deletedOffering)));

        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM lecture_notes WHERE id IN (?, ?) AND lecture_offering_id IS NULL",
                Integer.class, bound, boundToDeleted));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM lecture_notes WHERE id = ? AND lecture_offering_id IS NOT NULL",
                Integer.class, other));
    }

    @Test
    void personalCalendarKeepsEventsWithoutAnOffering() {
        var general = event(null);
        var exam = event(offering);
        event(offering(lecture, null, 3, false));

        assertEquals(sorted(List.of(general, exam)), eventIds(List.of(offering)));
        assertEquals(List.of(general), eventIds(List.of(UUID.randomUUID())));
    }

    @Test
    void eventsOfADeletedOfferingAreDropped() {
        event(deletedOffering);
        event(null);

        assertEquals(1, calendarEventDao.deleteByLectureOfferingIdIn(List.of(deletedOffering)));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM calendar_events WHERE title = ?", Integer.class, MARK));
    }

    @Test
    void slotsOfADeletedOfferingAreDropped() {
        jdbc.update("INSERT INTO schedule_slots (id, lecture_offering_id, day_of_week, start_time, end_time, online) "
                + "VALUES (?, ?, 'MONDAY', '09:00', '10:00', false)", UUID.randomUUID(), deletedOffering);

        assertEquals(1, scheduleSlotDao.deleteByLectureOfferingIdIn(List.of(deletedOffering)));
    }

    @Test
    void enrollmentsOfADeletedOfferingAreDropped() {
        enroll(user, deletedOffering);

        assertEquals(1, enrollmentDao.deleteByLectureOfferingIdIn(List.of(deletedOffering)));
    }

    @Test
    void enrollmentsOfADeletedUserAreFound() {
        var enrollment = enroll(deletedUser, offering);

        assertEquals(List.of(enrollment), enrollmentDao.findByUserId(deletedUser).stream().map(Enrollment::getId).toList());
    }

    @Test
    void enrollmentOfADeletedUserExists() {
        enroll(deletedUser, offering);

        assertTrue(enrollmentDao.existsByUserIdAndLectureOfferingId(deletedUser, offering));
    }

    @Test
    void enrollmentIsFoundByItsKeysEvenIfTheOfferingIsDeleted() {
        var enrollment = enroll(user, deletedOffering);

        assertEquals(enrollment, enrollmentDao.findByUserIdAndLectureOfferingId(user, deletedOffering).orElseThrow().getId());
    }

    @Test
    void refreshTokensOfADeletedUserAreRevoked() {
        jdbc.update("INSERT INTO refresh_tokens (id, token_hash, user_id, family_id, expires_at, created_at) "
                + "VALUES (?, ?, ?, ?, now() + interval '1 day', now())", UUID.randomUUID(), MARK, deletedUser, UUID.randomUUID());

        assertEquals(1, refreshTokenDao.revokeAllForUser(deletedUser, Instant.now()));
    }

    @Test
    void offeringsOfADeletedLectureAreFound() {
        var orphan = offering(deletedLecture, null, 1, false);

        assertEquals(List.of(orphan), lectureOfferingDao.findByLectureId(deletedLecture).stream().map(LectureOffering::getId).toList());
    }

    @Test
    void offeringOfADeletedLectureIsFoundByItsKeys() {
        var orphan = offering(deletedLecture, null, 1, false);

        assertEquals(orphan, lectureOfferingDao.findByLectureIdAndAcademicYearAndSemesterAndGroupNumber(
                deletedLecture, YEAR, Semester.FALL, 1).orElseThrow().getId());
    }

    @Test
    void offeringsOfADeletedStaffMemberAreFound() {
        var staff = UUID.randomUUID();
        jdbc.update("INSERT INTO staff (id, is_deleted, created_at, updated_at, first_name, last_name, slug, version) "
                + "VALUES (?, true, now(), now(), 'Test', 'Hoca', ?, 0)", staff, MARK);
        var taught = offering(lecture, staff, 3, false);

        assertEquals(List.of(taught), lectureOfferingDao.findByStaff(staff, null, null).stream().map(LectureOffering::getId).toList());
    }

    private void assertAllPagesReachable(List<UUID> expected) {
        var seen = new ArrayList<UUID>();
        for (var number = 0; number < 3; number++) {
            var page = search(null, null, number, 2);
            assertEquals(5, page.getTotalElements(), "totalElements on page " + number);
            assertEquals(3, page.getTotalPages(), "totalPages on page " + number);
            seen.addAll(ids(page));
        }

        assertEquals(sorted(expected), sorted(seen));
        assertEquals(1, search(null, null, 2, 2).getNumberOfElements(), "last page");
    }

    private Page<LectureNote> search(UUID lectureId, UUID uploaderId, int page, int size) {
        return lectureNoteDao.search(List.of(NoteReviewStatus.values()), false, List.of(NoteType.OTHER),
                lectureId, null, null, uploaderId, MARK, PageRequest.of(page, size, Sort.by("id")));
    }

    private List<UUID> eventIds(List<UUID> offeringIds) {
        return sorted(calendarEventDao.findInRangeForOfferings(EVENT_AT.minusDays(1), EVENT_AT.plusDays(1), offeringIds).stream()
                .map(CalendarEvent::getId)
                .toList());
    }

    private static List<UUID> ids(Page<LectureNote> page) {
        return sorted(page.getContent().stream().map(LectureNote::getId).toList());
    }

    private static List<UUID> sorted(List<UUID> ids) {
        var copy = new ArrayList<>(ids);
        Collections.sort(copy);
        return copy;
    }

    private UUID user(boolean deleted) {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, is_deleted, first_name, last_name, email, is_email_verified, provider) "
                + "VALUES (?, ?, 'Test', 'Student', ?, true, 'YTU_MAIL')", id, deleted, MARK + id + "@std.yildiz.edu.tr");
        return id;
    }

    private UUID lecture(boolean deleted) {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO lectures (id, is_deleted, created_at, updated_at, code, name, slug, weekly_hours, local_credit, version) "
                + "VALUES (?, ?, now(), now(), ?, ?, ?, 0, 0, 0)", id, deleted, MARK + id, MARK, MARK + id);
        return id;
    }

    private UUID offering(UUID lectureId, UUID staffId, int group, boolean deleted) {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO lecture_offerings (id, is_deleted, created_at, updated_at, lecture_id, staff_id, academic_year, semester, group_number) "
                + "VALUES (?, ?, now(), now(), ?, ?, ?, 'FALL', ?)", id, deleted, lectureId, staffId, YEAR, group);
        return id;
    }

    private List<UUID> notes(UUID lectureId, UUID uploaderId) {
        return Collections.nCopies(5, lectureId).stream().map(id -> note(id, uploaderId, null)).toList();
    }

    private UUID note(UUID lectureId, UUID uploaderId, UUID offeringId) {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO lecture_notes (id, is_deleted, created_at, updated_at, title, review_status, type, view_count, "
                        + "lecture_id, created_by_id, lecture_offering_id) VALUES (?, false, now(), now(), ?, 'APPROVED', 'OTHER', 0, ?, ?, ?)",
                id, MARK, lectureId, uploaderId, offeringId);
        return id;
    }

    private UUID event(UUID offeringId) {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO calendar_events (id, type, title, starts_at, all_day, lecture_offering_id) VALUES (?, ?, ?, ?, false, ?)",
                id, offeringId == null ? "ACADEMIC" : "EXAM", MARK, EVENT_AT, offeringId);
        return id;
    }

    private void gradeResult(UUID offeringId) {
        jdbc.update("INSERT INTO grade_results (id, is_deleted, created_at, updated_at, lecture_offering_id, exam_period, ranges_changed) "
                + "VALUES (?, false, now(), now(), ?, 'NORMAL', false)", UUID.randomUUID(), offeringId);
    }

    private void examStatistic(UUID offeringId) {
        jdbc.update("INSERT INTO exam_statistics (id, is_deleted, created_at, updated_at, lecture_offering_id, exam_type, "
                + "total_student_count, attended_student_count, failed_by_absence_count) "
                + "VALUES (?, false, now(), now(), ?, 'MIDTERM_1', 10, 9, 1)", UUID.randomUUID(), offeringId);
    }

    private UUID enroll(UUID userId, UUID offeringId) {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO enrollments (id, user_id, lecture_offering_id, created_at) VALUES (?, ?, ?, now())", id, userId, offeringId);
        return id;
    }
}
