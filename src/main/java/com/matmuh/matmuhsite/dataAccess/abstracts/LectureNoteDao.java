package com.matmuh.matmuhsite.dataAccess.abstracts;

import com.matmuh.matmuhsite.entities.LectureNote;
import com.matmuh.matmuhsite.entities.NoteReviewStatus;
import com.matmuh.matmuhsite.entities.NoteType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface LectureNoteDao extends JpaRepository<LectureNote, UUID> {

    // Süzme fk() ile: Hibernate 7.4'ten beri `ilişki.id` hedef tabloya inner join atar ve hedefin
    // @SQLRestriction'ını uygular; ilişkisi boş ya da hedefi silinmiş satırlar sessizce düşer.
    @EntityGraph(attributePaths = {"lectureOffering", "lectureOffering.staff", "createdBy", "approvedBy", "file"})
    @Query("""
            SELECT n FROM LectureNote n
            WHERE fk(n.lecture) = :lectureId
              AND n.status = :status
              AND (:filterByType = false OR n.type IN :types)
            """)
    List<LectureNote> findVisibleByLecture(@Param("lectureId") UUID lectureId,
                                           @Param("status") NoteReviewStatus status,
                                           @Param("filterByType") boolean filterByType,
                                           @Param("types") Collection<NoteType> types);

    @Query("SELECT COUNT(n) FROM LectureNote n WHERE fk(n.createdBy) = :createdById AND n.status = :status")
    long countByCreatedByIdAndStatus(@Param("createdById") UUID createdById, @Param("status") NoteReviewStatus status);

    // @SQLRestriction silinen notları gizler; yükle-sil-yükle döngüsü de sayılsın diye native.
    @Query(nativeQuery = true, value = "SELECT COUNT(*) FROM lecture_notes WHERE created_by_id = :userId AND created_at >= :since")
    long countUploadsSince(@Param("userId") UUID userId, @Param("since") LocalDateTime since);

    @Query(nativeQuery = true, value = "SELECT id FROM users WHERE id = :userId FOR NO KEY UPDATE")
    UUID lockUploader(@Param("userId") UUID userId);

    interface FileOwner {
        UUID getNoteId();

        UUID getUploaderId();

        String getStatus();

        boolean getDeleted();

        boolean getOriginal();
    }

    // Silinmiş not da bulunmalı: bulunamayan anahtar "nota ait değil" sayılıp açılırdı.
    @Query(nativeQuery = true, value = """
            SELECT n.id AS "noteId",
                   n.created_by_id AS "uploaderId",
                   n.review_status AS "status",
                   n.is_deleted AS "deleted",
                   COALESCE(m.file_url = :storageKey, false) AS "original"
            FROM lecture_notes n
            LEFT JOIN media m ON m.id = n.file_id
            WHERE m.file_url = :storageKey OR n.preview_url = :storageKey
            """)
    List<FileOwner> findOwnersOfFile(@Param("storageKey") String storageKey);


    @Modifying
    @Query("UPDATE LectureNote n SET n.viewCount = n.viewCount + 1 WHERE n.id = :id")
    void incrementViewCount(@Param("id") UUID id);

    // Native: Hibernate 7.4 JPQL'deki `SET n.lectureOffering = null` için notun id'sini null yapan SQL üretiyor (HHH-21067).
    @Modifying
    @Query(nativeQuery = true, value = """
            UPDATE lecture_notes SET lecture_offering_id = NULL
            WHERE lecture_offering_id IN (:offeringIds) AND is_deleted = false
            """)
    int detachFromOfferings(@Param("offeringIds") Collection<UUID> offeringIds);

    // Native: Hibernate 7.2 fk()'yi SELECT'te çalıştıramıyor.
    @Query(nativeQuery = true, value = """
            SELECT lecture_id, COUNT(*)
            FROM lecture_notes
            WHERE is_deleted = false
              AND review_status = 'APPROVED'
              AND lecture_id IN (:lectureIds)
            GROUP BY lecture_id
            """)
    List<Object[]> countApprovedByLectureIds(@Param("lectureIds") Collection<UUID> lectureIds);

    @Query(value = """
            SELECT n FROM LectureNote n
            LEFT JOIN FETCH n.lectureOffering o
            LEFT JOIN FETCH o.staff i
            LEFT JOIN FETCH n.createdBy u
            LEFT JOIN FETCH n.approvedBy
            LEFT JOIN FETCH n.file
            WHERE n.status IN :statuses
              AND (:filterByType = false OR n.type IN :types)
              AND (:lectureId IS NULL OR fk(n.lecture) = :lectureId)
              AND (:offeringId IS NULL OR o.id = :offeringId)
              AND (:staffId IS NULL OR i.id = :staffId)
              AND (:uploaderId IS NULL OR u.id = :uploaderId)
              AND (CAST(:search AS String) IS NULL
                   OR LOWER(n.title) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%'))
                   OR LOWER(n.description) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')))
            """,
            countQuery = """
            SELECT COUNT(n) FROM LectureNote n
            LEFT JOIN n.lectureOffering o
            LEFT JOIN o.staff i
            WHERE n.status IN :statuses
              AND (:filterByType = false OR n.type IN :types)
              AND (:lectureId IS NULL OR fk(n.lecture) = :lectureId)
              AND (:offeringId IS NULL OR o.id = :offeringId)
              AND (:staffId IS NULL OR i.id = :staffId)
              AND (:uploaderId IS NULL OR fk(n.createdBy) = :uploaderId)
              AND (CAST(:search AS String) IS NULL
                   OR LOWER(n.title) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%'))
                   OR LOWER(n.description) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')))
            """)
    Page<LectureNote> search(@Param("statuses") Collection<NoteReviewStatus> statuses,
                             @Param("filterByType") boolean filterByType,
                             @Param("types") Collection<NoteType> types,
                             @Param("lectureId") UUID lectureId,
                             @Param("offeringId") UUID offeringId,
                             @Param("staffId") UUID staffId,
                             @Param("uploaderId") UUID uploaderId,
                             @Param("search") String search,
                             Pageable pageable);
}
