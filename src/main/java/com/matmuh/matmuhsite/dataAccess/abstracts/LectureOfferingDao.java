package com.matmuh.matmuhsite.dataAccess.abstracts;

import com.matmuh.matmuhsite.entities.LectureOffering;
import com.matmuh.matmuhsite.entities.Semester;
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

}
