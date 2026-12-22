package com.matmuh.matmuhsite.dataAccess.abstracts;

import com.matmuh.matmuhsite.entities.Lecture;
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

    @EntityGraph(attributePaths = {"lectureOffering", "lectureOffering.staff", "createdBy", "approvedBy", "file"})
    List<LectureNote> findByLectureAndStatus(Lecture lecture, NoteReviewStatus status);


    @EntityGraph(attributePaths = {"lectureOffering", "lectureOffering.staff", "createdBy", "approvedBy", "file"})
    @Query("""
            SELECT n FROM LectureNote n
            WHERE n.lecture = :lecture
              AND n.status = :status
              AND (:filterByType = false OR n.type IN :types)
            """)
    List<LectureNote> findVisibleByLecture(@Param("lecture") Lecture lecture,
                                           @Param("status") NoteReviewStatus status,
                                           @Param("filterByType") boolean filterByType,
                                           @Param("types") Collection<NoteType> types);

    long countByCreatedByIdAndStatus(UUID createdById, NoteReviewStatus status);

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

    @Modifying
    @Query("UPDATE LectureNote n SET n.lectureOffering = null WHERE n.lectureOffering.id IN :offeringIds")
    int detachFromOfferings(@Param("offeringIds") Collection<UUID> offeringIds);

    @Query("""
            SELECT n.lecture.id, COUNT(n)
            FROM LectureNote n
            WHERE n.status = com.matmuh.matmuhsite.entities.NoteReviewStatus.APPROVED
              AND n.lecture.id IN :lectureIds
            GROUP BY n.lecture.id
            """)
    List<Object[]> countApprovedByLectureIds(@Param("lectureIds") Collection<UUID> lectureIds);

    Page<LectureNote> findByLectureAndStatus(Lecture lecture, NoteReviewStatus status, Pageable pageable);

    @Query(value = """
            SELECT n FROM LectureNote n
            LEFT JOIN FETCH n.lectureOffering o
            LEFT JOIN FETCH o.staff i
            LEFT JOIN FETCH n.createdBy
            LEFT JOIN FETCH n.approvedBy
            LEFT JOIN FETCH n.file
            WHERE n.status IN :statuses
              AND (:filterByType = false OR n.type IN :types)
              AND (:lectureId IS NULL OR n.lecture.id = :lectureId)
              AND (:offeringId IS NULL OR o.id = :offeringId)
              AND (:staffId IS NULL OR i.id = :staffId)
              AND (:uploaderId IS NULL OR n.createdBy.id = :uploaderId)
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
              AND (:lectureId IS NULL OR n.lecture.id = :lectureId)
              AND (:offeringId IS NULL OR o.id = :offeringId)
              AND (:staffId IS NULL OR i.id = :staffId)
              AND (:uploaderId IS NULL OR n.createdBy.id = :uploaderId)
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
