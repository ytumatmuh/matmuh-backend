package com.matmuh.matmuhsite.dataAccess.abstracts;

import com.matmuh.matmuhsite.business.abstracts.CmsCollectionProvider;
import com.matmuh.matmuhsite.business.concretes.AcademicTermCollectionProvider;
import com.matmuh.matmuhsite.business.concretes.LectureOfferingCollectionProvider;
import com.matmuh.matmuhsite.business.concretes.StaffCollectionProvider;
import com.matmuh.matmuhsite.core.dtos.cms.response.CollectionItemDto;
import com.matmuh.matmuhsite.core.helpers.CollectionSortParser.CollectionSort;
import com.matmuh.matmuhsite.core.helpers.PageableSanitizer;
import com.matmuh.matmuhsite.dataAccess.abstracts.cms.CollectionItemDao;
import com.matmuh.matmuhsite.entities.AcademicTerm;
import com.matmuh.matmuhsite.entities.ElectiveGroup;
import com.matmuh.matmuhsite.entities.Lecture;
import com.matmuh.matmuhsite.entities.LectureNote;
import com.matmuh.matmuhsite.entities.LectureOffering;
import com.matmuh.matmuhsite.entities.NoteReviewStatus;
import com.matmuh.matmuhsite.entities.NoteType;
import com.matmuh.matmuhsite.entities.Role;
import com.matmuh.matmuhsite.entities.Semester;
import com.matmuh.matmuhsite.entities.Staff;
import com.matmuh.matmuhsite.entities.User;
import com.matmuh.matmuhsite.entities.cms.CollectionItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Canlıda 300 dönem kaydının altısı iki sayfada birden çıkıyor, altısı hiç çıkmıyordu: sıralama anahtarı
// eşit satırların sırası sayfadan sayfaya değişiyordu. Her liste, eşitlik sayfa sınırına denk gelecek
// şekilde baştan sona okunur ve her kaydı tam bir kez vermeli.
@SpringBootTest
class StablePagingDbTest {

    private static final String MARK = "stable-paging-test";
    private static final int COUNT = 300;
    private static final int PAGE = 100;

    @Autowired
    private LectureOfferingCollectionProvider offeringProvider;
    @Autowired
    private StaffCollectionProvider staffProvider;
    @Autowired
    private AcademicTermCollectionProvider termProvider;

    @Autowired
    private LectureDao lectureDao;
    @Autowired
    private LectureOfferingDao lectureOfferingDao;
    @Autowired
    private StaffDao staffDao;
    @Autowired
    private ElectiveGroupDao electiveGroupDao;
    @Autowired
    private LectureNoteDao lectureNoteDao;
    @Autowired
    private UserDao userDao;
    @Autowired
    private AcademicTermDao academicTermDao;
    @Autowired
    private CollectionItemDao collectionItemDao;
    @Autowired
    private JdbcTemplate jdbc;

    // Değerler sırayla değişir: hazır sıralı gelen satırları Postgres her sayfada aynı düzende bırakır
    // ve hata görünmez. Küçük değerin 150 satırı 100'lük ilk sayfanın sınırını aşar.
    private static <T> T alternate(int index, T smaller, T larger) {
        return index % 2 == 0 ? larger : smaller;
    }

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM lecture_notes WHERE title LIKE ?", MARK + "%");
        jdbc.update("DELETE FROM lecture_offerings WHERE instructor_raw_name = ?", MARK);
        jdbc.update("DELETE FROM lectures WHERE name LIKE ?", MARK + "%");
        jdbc.update("DELETE FROM staff WHERE last_name LIKE ?", MARK + "%");
        jdbc.update("DELETE FROM elective_groups WHERE name LIKE ?", MARK + "%");
        jdbc.update("DELETE FROM authorities WHERE user_id IN (SELECT id FROM users WHERE last_name LIKE ?)", MARK + "%");
        jdbc.update("DELETE FROM users WHERE last_name LIKE ?", MARK + "%");
        jdbc.update("DELETE FROM academic_terms WHERE start_date = DATE '2095-09-21'");
        jdbc.update("DELETE FROM collection_items WHERE updated_by = ?", MARK);
    }

    @Test
    void everyOfferingAppearsOnceAcrossTheCmsPages() {
        var ids = seedOfferings();

        assertEachOnce(ids, walk(offeringProvider, PAGE));
    }

    // Ofset, limitin katı olmayınca aşağı yuvarlanıyor ve önceki sayfa bir daha dönüyordu.
    @Test
    void anOffsetThatIsNotAMultipleOfTheLimitStartsWhereItSays() {
        seedOfferings();

        var all = ids(offeringProvider, 0, 200);

        assertEquals(all.subList(30, 130), ids(offeringProvider, 30, PAGE));
    }

    @Test
    void everyStaffMemberAppearsOnceAcrossTheCmsPagesAndTheRestPages() {
        var ids = staffDao.saveAll(IntStream.range(0, COUNT).mapToObj(i -> Staff.builder()
                .firstName("P" + i).lastName(alternate(i, MARK + "-a", MARK + "-b")).academicTitle(alternate(i, "Dr.", "Prof.")).slug(MARK + "-" + i).build()).toList())
                .stream().map(Staff::getId).toList();

        assertEachOnce(ids, walk(staffProvider, PAGE));
        for (var field : List.of("lastName", "academicTitle")) {
            assertEachOnce(ids, walk(field, page -> staffDao.search(MARK, null, null, page).map(Staff::getId)));
        }
    }

    @Test
    void everyLectureAppearsOnceForASortChosenByTheCaller() {
        var ids = seedLectures().stream().map(Lecture::getId).toList();

        for (var field : List.of("name", "term", "semester", "ects")) {
            assertEachOnce(ids, walk(field, page -> lectureDao
                    .search(null, null, null, null, null, null, MARK, page).map(Lecture::getId)));
        }
    }

    @Test
    void everyElectiveGroupAppearsOnceForASortChosenByTheCaller() {
        var ids = electiveGroupDao.saveAll(IntStream.range(0, COUNT).mapToObj(i -> ElectiveGroup.builder()
                .code(MARK + "-" + i).name(alternate(i, MARK + "-a", MARK + "-b")).slug(MARK + "-" + i)
                .term(alternate(i, 1, 2)).ects(alternate(i, BigDecimal.ONE, BigDecimal.TEN)).build()).toList())
                .stream().map(ElectiveGroup::getId).toList();

        for (var field : List.of("name", "term", "ects")) {
            assertEachOnce(ids, walk(field, page -> electiveGroupDao
                    .search(null, null, null, MARK, page).map(ElectiveGroup::getId)));
        }
    }

    @Test
    void everyNoteAppearsOnceForASortChosenByTheCaller() {
        var lecture = lectureDao.save(Lecture.builder().code(MARK).name(MARK).slug(MARK).build());
        var ids = lectureNoteDao.saveAll(IntStream.range(0, COUNT).mapToObj(i -> {
            var note = new LectureNote();
            note.setTitle(alternate(i, MARK + "-a", MARK + "-b"));
            note.setViewCount(alternate(i, 1, 2));
            note.setStatus(alternate(i, NoteReviewStatus.APPROVED, NoteReviewStatus.PENDING));
            note.setLecture(lecture);
            return note;
        }).toList()).stream().map(LectureNote::getId).toList();

        for (var field : List.of("title", "viewCount", "status")) {
            assertEachOnce(ids, walk(field, page -> lectureNoteDao.search(Set.of(NoteReviewStatus.values()), false,
                    Set.of(NoteType.OTHER), lecture.getId(), null, null, null, null, page).map(LectureNote::getId)));
        }
    }

    @Test
    void everyUserAppearsOnceForASortChosenByTheCaller() {
        var ids = userDao.saveAll(IntStream.range(0, COUNT).mapToObj(i -> User.builder()
                .email(MARK + "-" + i + "@std.yildiz.edu.tr").firstName(alternate(i, "Ad", "Bd"))
                .lastName(alternate(i, MARK + "-a", MARK + "-b"))
                .authorities(Set.of(Role.ROLE_USER)).build()).toList())
                .stream().map(User::getId).toList();

        for (var field : List.of("firstName", "lastName")) {
            assertEachOnce(ids, walk(field, page -> userDao.search(null, MARK, null, page).map(User::getId)));
        }
    }

    @Test
    void everyTermAppearsOnceWhenTermsStartOnTheSameDay() {
        var ids = academicTermDao.saveAll(IntStream.range(0, 12).mapToObj(i -> AcademicTerm.builder()
                .academicYear((2095 + i / 3) + "-" + (2096 + i / 3)).semester(Semester.values()[i % 3])
                .startDate(LocalDate.of(2095, 9, 21)).endDate(LocalDate.of(2096, 1, 16)).build()).toList())
                .stream().map(AcademicTerm::getId).toList();

        var read = walk(termProvider, 5);

        assertEachOnce(ids, read);
        assertEquals(ids.stream().map(UUID::toString).sorted().toList(),
                read.stream().filter(ids::contains).map(UUID::toString).toList());
    }

    // jsonb koleksiyonlar zaten tekil slug ile bitiyor; bu test o son anahtarı sabitler.
    @Test
    void everyJsonbItemAppearsOnceWhenTheSortFieldTies() {
        var mapper = JsonMapper.builder().build();
        var ids = collectionItemDao.saveAll(IntStream.range(0, COUNT).mapToObj(i -> CollectionItem.builder()
                .collectionKey(MARK).slug(MARK + "-" + i).data(mapper.createObjectNode()
                        .put("publishedAt", alternate(i, "2026-12-21", "2026-12-22")).put("featured", i % 2 == 0)).updatedBy(MARK).build()).toList())
                .stream().map(CollectionItem::getId).toList();

        for (var sort : List.of(new CollectionSort(null, "publishedAt", true),
                new CollectionSort(null, "featured", true, true))) {
            var read = new ArrayList<UUID>();
            for (var offset = 0; offset < COUNT; offset += PAGE) {
                collectionItemDao.searchByFilter(MARK, null, List.of(sort), false, null, List.of(), null, offset, PAGE)
                        .forEach(item -> read.add(item.getId()));
            }
            assertEachOnce(ids, read);
        }
    }

    private List<UUID> seedOfferings() {
        var lectures = seedLectures();
        return lectureOfferingDao.saveAll(IntStream.range(0, COUNT).mapToObj(i -> LectureOffering.builder()
                .lecture(lectures.get(i)).academicYear("2098-2099").semester(Semester.FALL)
                .groupNumber(alternate(i, 1, 2)).instructorRawName(MARK).build()).toList())
                .stream().map(LectureOffering::getId).toList();
    }

    private List<Lecture> seedLectures() {
        return lectureDao.saveAll(IntStream.range(0, COUNT).mapToObj(i -> Lecture.builder()
                .code(MARK + "-" + i).name(alternate(i, MARK + "-a", MARK + "-b")).slug(MARK + "-" + i)
                .term(alternate(i, 1, 2)).semester(alternate(i, Semester.FALL, Semester.SPRING))
                .ects(alternate(i, BigDecimal.ONE, BigDecimal.TEN)).build()).toList());
    }

    private List<UUID> walk(CmsCollectionProvider provider, int limit) {
        var read = new ArrayList<UUID>();
        for (var offset = 0; offset < provider.count(); offset += limit) {
            read.addAll(ids(provider, offset, limit));
        }
        return read;
    }

    private List<UUID> ids(CmsCollectionProvider provider, int offset, int limit) {
        return provider.list(null, null, null, List.of(), offset, limit).getItems().stream().map(CollectionItemDto::getId).toList();
    }

    private List<UUID> walk(String field, Function<Pageable, Page<UUID>> query) {
        var read = new ArrayList<UUID>();
        for (var page = 0; page * PAGE < COUNT; page++) {
            var requested = PageRequest.of(page, PAGE, Sort.by(field));
            read.addAll(query.apply(PageableSanitizer.sanitize(requested, Set.of(field), field)).getContent());
        }
        return read;
    }

    private void assertEachOnce(List<UUID> expected, List<UUID> read) {
        var distinct = new HashSet<>(read);
        assertEquals(read.size(), distinct.size(), "records shown twice");
        assertTrue(distinct.containsAll(expected), () -> "records never shown: "
                + expected.stream().filter(id -> !distinct.contains(id)).count());
    }
}
