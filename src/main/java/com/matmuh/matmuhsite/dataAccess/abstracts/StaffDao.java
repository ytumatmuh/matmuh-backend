package com.matmuh.matmuhsite.dataAccess.abstracts;

import com.matmuh.matmuhsite.core.helpers.SearchText;
import com.matmuh.matmuhsite.entities.Staff;
import com.matmuh.matmuhsite.entities.StaffGroup;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface StaffDao extends JpaRepository<Staff, UUID> {

    @Query("""
            SELECT s FROM Staff s
            WHERE (CAST(:search AS String) IS NULL
                   OR LOWER(s.firstName) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%'))
                   OR LOWER(s.lastName) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%'))
                   OR LOWER(s.email) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%'))
                   OR LOWER(CONCAT(s.firstName, ' ', s.lastName)) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%'))
                   OR LOWER(CONCAT(s.lastName, ' ', s.firstName)) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')))
              AND (:group IS NULL OR :group MEMBER OF s.groups)
              AND (CAST(:academicTitle AS String) IS NULL
                   OR LOWER(s.academicTitle) = LOWER(CAST(:academicTitle AS String)))
            """)
    Page<Staff> search(@Param("search") String search,
                       @Param("group") StaffGroup group,
                       @Param("academicTitle") String academicTitle,
                       Pageable pageable);



    @Query("""
            SELECT s FROM Staff s
            WHERE (CAST(:firstName AS String) IS NULL
                   OR LOWER(s.firstName) LIKE LOWER(CONCAT('%', CAST(:firstName AS String), '%')))
              AND (CAST(:lastName AS String) IS NULL
                   OR LOWER(s.lastName) LIKE LOWER(CONCAT('%', CAST(:lastName AS String), '%')))
              AND (CAST(:email AS String) IS NULL
                   OR LOWER(s.email) LIKE LOWER(CONCAT('%', CAST(:email AS String), '%')))
              AND (CAST(:avesisLink AS String) IS NULL
                   OR LOWER(s.avesisLink) LIKE LOWER(CONCAT('%', CAST(:avesisLink AS String), '%')))
              AND (:group IS NULL OR :group MEMBER OF s.groups)
              AND (CAST(:academicTitle AS String) IS NULL
                   OR LOWER(s.academicTitle) = LOWER(CAST(:academicTitle AS String)))
              AND (:searched = false OR s.id IN :found)
            """)
    Page<Staff> filterMatching(@Param("firstName") String firstName,
                            @Param("lastName") String lastName,
                            @Param("email") String email,
                            @Param("avesisLink") String avesisLink,
                            @Param("group") StaffGroup group,
                            @Param("academicTitle") String academicTitle,
                            @Param("searched") boolean searched,
                            @Param("found") Collection<UUID> found,
                            Pageable pageable);

    @Query(nativeQuery = true, value = "SELECT s.id FROM staff s WHERE s.is_deleted = false AND " + SearchText.FOLDED_START
            + "s.academic_title, s.first_name, s.last_name, s.email, s.slug"
            + SearchText.MATCHES)
    List<UUID> findIdsByWords(@Param("words") String words);

    default Page<Staff> filter(String firstName, String lastName, String email, String avesisLink,
                               StaffGroup group, String academicTitle, String words, Pageable pageable) {
        var hits = SearchText.find(words, this::findIdsByWords);
        return filterMatching(firstName, lastName, email, avesisLink, group, academicTitle,
                hits.searched(), hits.ids(), pageable);
    }

    Optional<Staff> findBySlug(String slug);

    boolean existsBySlug(String slug);

    // Silme ile dönem kaydına hoca atama bu satırda sıraya girer; yoksa kayıt silinmiş hocaya bağlı kalabilir.
    // Kişi silinmişse boş döner.
    @Query(nativeQuery = true, value = "SELECT id FROM staff WHERE id = :staffId AND is_deleted = false FOR NO KEY UPDATE")
    UUID lockStaff(@Param("staffId") UUID staffId);
}
