package com.matmuh.matmuhsite.dataAccess.abstracts;

import com.matmuh.matmuhsite.core.helpers.SearchText;
import com.matmuh.matmuhsite.entities.AcademicTerm;
import com.matmuh.matmuhsite.entities.Semester;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AcademicTermDao extends JpaRepository<AcademicTerm, UUID> {

    Optional<AcademicTerm> findByAcademicYearAndSemester(String academicYear, Semester semester);

    List<AcademicTerm> findByStartDateLessThanEqualAndEndDateGreaterThanEqual(LocalDate to, LocalDate from);

    List<AcademicTerm> findAllByOrderByStartDateDescIdAsc();

    @Query("""
            SELECT t FROM AcademicTerm t
            WHERE (CAST(:academicYear AS String) IS NULL OR t.academicYear = CAST(:academicYear AS String))
              AND (:semester IS NULL OR t.semester = :semester)
              AND (:searched = false OR t.id IN :found)
            """)
    Page<AcademicTerm> filterMatching(@Param("academicYear") String academicYear,
                              @Param("semester") Semester semester,
                              @Param("searched") boolean searched,
                              @Param("found") Collection<UUID> found,
                              Pageable pageable);

    @Query(nativeQuery = true, value = "SELECT t.id FROM academic_terms t WHERE " + SearchText.FOLDED_START
            + "concat_ws('-', t.academic_year, t.semester), "
            + "CASE t.semester WHEN 'FALL' THEN 'Güz' WHEN 'SPRING' THEN 'Bahar' WHEN 'SUMMER' THEN 'Yaz' END"
            + SearchText.MATCHES)
    List<UUID> findIdsByWords(@Param("words") String words);

    default Page<AcademicTerm> filter(String academicYear, Semester semester, String words, Pageable pageable) {
        var hits = SearchText.find(words, this::findIdsByWords);
        return filterMatching(academicYear, semester, hits.searched(), hits.ids(), pageable);
    }
}
