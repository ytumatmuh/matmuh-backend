package com.matmuh.matmuhsite.dataAccess.abstracts;

import com.matmuh.matmuhsite.entities.Enrollment;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface EnrollmentDao extends JpaRepository<Enrollment, UUID> {

    // fk(): `ilişki.id` ile süzmek hedefi boş ya da silinmiş satırı düşürür (bkz. LectureNoteDao).
    @EntityGraph(attributePaths = {"lectureOffering", "lectureOffering.lecture", "lectureOffering.staff"})
    @Query("SELECT e FROM Enrollment e WHERE fk(e.user) = :userId")
    List<Enrollment> findByUserId(@Param("userId") UUID userId);

    @Query("SELECT e FROM Enrollment e WHERE fk(e.user) = :userId AND fk(e.lectureOffering) = :lectureOfferingId")
    Optional<Enrollment> findByUserIdAndLectureOfferingId(@Param("userId") UUID userId,
                                                          @Param("lectureOfferingId") UUID lectureOfferingId);


    @Query("""
            SELECT COUNT(e) > 0 FROM Enrollment e
            JOIN e.lectureOffering o
            WHERE fk(e.user) = :userId AND o.id = :lectureOfferingId
            """)
    boolean existsByUserIdAndLectureOfferingId(@Param("userId") UUID userId,
                                               @Param("lectureOfferingId") UUID lectureOfferingId);

    @Modifying
    @Query("DELETE FROM Enrollment e WHERE fk(e.lectureOffering) IN :offeringIds")
    int deleteByLectureOfferingIdIn(@Param("offeringIds") Collection<UUID> offeringIds);
}
