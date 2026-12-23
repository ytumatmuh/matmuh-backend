package com.matmuh.matmuhsite.dataAccess.abstracts;

import com.matmuh.matmuhsite.entities.AcademicTerm;
import com.matmuh.matmuhsite.entities.Semester;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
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
            """)
    Page<AcademicTerm> filter(@Param("academicYear") String academicYear,
                              @Param("semester") Semester semester,
                              Pageable pageable);
}
