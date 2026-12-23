package com.matmuh.matmuhsite.dataAccess.abstracts;

import com.matmuh.matmuhsite.core.helpers.SearchText;
import com.matmuh.matmuhsite.entities.InstructionLanguage;
import com.matmuh.matmuhsite.entities.LectureOffering;
import com.matmuh.matmuhsite.entities.Semester;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface LectureOfferingDao extends JpaRepository<LectureOffering, UUID>{

    @EntityGraph(attributePaths = {"gradeResults", "gradeResults.gradeDistributions", "examStatistics"})
    Optional<LectureOffering> findWithDetailsById(UUID id);

    // fk(): `ilişki.id` ile süzmek hedefi boş ya da silinmiş satırı düşürür (bkz. LectureNoteDao).
    @Query("SELECT o FROM LectureOffering o WHERE fk(o.lecture) = :lectureId")
    List<LectureOffering> findByLectureId(@Param("lectureId") UUID lectureId);


    @EntityGraph(attributePaths = {"gradeResults", "gradeResults.gradeDistributions", "examStatistics"})
    @Query("""
            SELECT o FROM LectureOffering o
            WHERE fk(o.lecture) = :lectureId
              AND o.academicYear = :academicYear
              AND o.semester = :semester
              AND o.groupNumber = :groupNumber
            """)
    Optional<LectureOffering> findByLectureIdAndAcademicYearAndSemesterAndGroupNumber(
            @Param("lectureId") UUID lectureId,
            @Param("academicYear") String academicYear,
            @Param("semester") Semester semester,
            @Param("groupNumber") int groupNumber);

    // Elle açılmış kopyalar olabilir, bu yüzden liste: tek sonuç bekleyen sorgu kopyada hata verir.
    @Query("""
            SELECT o.id FROM LectureOffering o
            WHERE fk(o.lecture) = :lectureId
              AND o.academicYear = :academicYear
              AND o.semester = :semester
              AND o.groupNumber = :groupNumber
            ORDER BY o.createdAt, o.id
            """)
    List<UUID> findIdsByKey(@Param("lectureId") UUID lectureId,
                            @Param("academicYear") String academicYear,
                            @Param("semester") Semester semester,
                            @Param("groupNumber") int groupNumber);

    // Eşzamanlı iki yazma da "bu dönem kaydı yok" görüp ikinciyi açabilir; dersin satırı onları sıraya koyar.
    @Query(nativeQuery = true, value = "SELECT id FROM lectures WHERE id = :lectureId FOR NO KEY UPDATE")
    UUID lockLecture(@Param("lectureId") UUID lectureId);

    // Native: Hibernate 7.4 JPQL'deki `SET o.staff = null` için yanlış kolonu boşaltıyor (bkz. LectureNoteDao, HHH-21067).
    @Modifying
    @Query(nativeQuery = true, value = """
            UPDATE lecture_offerings SET staff_id = NULL, instructor_raw_name = :instructorName
            WHERE staff_id = :staffId AND is_deleted = false
            """)
    int replaceStaffWithName(@Param("staffId") UUID staffId, @Param("instructorName") String instructorName);

    // Native: Hibernate 7.2 fk()'yi SELECT'te çalıştıramıyor. Dönem enum değil metin döner.
    @Query(nativeQuery = true, value = """
            SELECT o.lecture_id, o.academic_year, o.semester
            FROM lecture_offerings o
            WHERE o.is_deleted = false
              AND o.lecture_id IN (:lectureIds)
              AND (EXISTS (SELECT 1 FROM grade_results g WHERE g.lecture_offering_id = o.id AND g.is_deleted = false)
                   OR EXISTS (SELECT 1 FROM exam_statistics e WHERE e.lecture_offering_id = o.id AND e.is_deleted = false))
            """)
    List<Object[]> findTermsWithStatistics(@Param("lectureIds") Collection<UUID> lectureIds);

    @EntityGraph(attributePaths = {"lecture", "staff", "gradeResults", "gradeResults.gradeDistributions", "examStatistics"})
    @Query("""
            SELECT o FROM LectureOffering o
            WHERE fk(o.staff) = :staffId
              AND (CAST(:academicYear AS String) IS NULL OR o.academicYear = CAST(:academicYear AS String))
              AND (:semester IS NULL OR o.semester = :semester)
            ORDER BY o.academicYear DESC, o.semester ASC
            """)
    List<LectureOffering> findByStaff(@Param("staffId") UUID staffId,
                                           @Param("academicYear") String academicYear,
                                           @Param("semester") Semester semester);

    // Ders ve personel alt sorguda: silinmiş kayıt orada elenir, ilişkisi boş dönem kaydı listeden düşmez.
    @Query("""
            SELECT o FROM LectureOffering o
            WHERE (CAST(:lectureCode AS String) IS NULL OR fk(o.lecture) IN (
                       SELECT l.id FROM Lecture l WHERE LOWER(l.code) = LOWER(CAST(:lectureCode AS String))))
              AND (CAST(:academicYear AS String) IS NULL OR o.academicYear = CAST(:academicYear AS String))
              AND (:semester IS NULL OR o.semester = :semester)
              AND (:groupNumber IS NULL OR o.groupNumber = :groupNumber)
              AND (CAST(:staffSlug AS String) IS NULL OR fk(o.staff) IN (
                       SELECT s.id FROM Staff s WHERE s.slug = CAST(:staffSlug AS String)))
              AND (:language IS NULL OR o.language = :language)
              AND (:searched = false OR o.id IN :found)
            """)
    Page<LectureOffering> filterMatching(@Param("lectureCode") String lectureCode,
                                 @Param("academicYear") String academicYear,
                                 @Param("semester") Semester semester,
                                 @Param("groupNumber") Integer groupNumber,
                                 @Param("staffSlug") String staffSlug,
                                 @Param("language") InstructionLanguage language,
                                 @Param("searched") boolean searched,
                                 @Param("found") Collection<UUID> found,
                                 Pageable pageable);

    // Hoca adı ekrandaki gibi: bağlı personel varsa onun adı, yoksa ham ad (bkz. InstructorNames).
    // concat_ws('-', …) kaydın adresidir (LectureOfferingCollectionProvider.slugOf).
    @Query(nativeQuery = true, value = "SELECT o.id FROM lecture_offerings o "
            + "LEFT JOIN lectures l ON l.id = o.lecture_id AND l.is_deleted = false "
            + "LEFT JOIN staff s ON s.id = o.staff_id AND s.is_deleted = false WHERE o.is_deleted = false AND " + SearchText.FOLDED_START
            + "l.name, CASE WHEN s.id IS NULL THEN o.instructor_raw_name ELSE concat_ws(' ', s.first_name, s.last_name) END, "
            + "concat_ws('-', l.code, o.academic_year, o.semester, o.group_number), "
            + "CASE o.semester WHEN 'FALL' THEN 'Güz' WHEN 'SPRING' THEN 'Bahar' WHEN 'SUMMER' THEN 'Yaz' END"
            + SearchText.MATCHES)
    List<UUID> findIdsByWords(@Param("words") String words);

    default Page<LectureOffering> filter(String lectureCode, String academicYear, Semester semester, Integer groupNumber,
                                         String staffSlug, InstructionLanguage language, String words, Pageable pageable) {
        var hits = SearchText.find(words, this::findIdsByWords);
        return filterMatching(lectureCode, academicYear, semester, groupNumber, staffSlug, language,
                hits.searched(), hits.ids(), pageable);
    }

}
