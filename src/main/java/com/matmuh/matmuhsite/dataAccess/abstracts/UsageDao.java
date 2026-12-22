package com.matmuh.matmuhsite.dataAccess.abstracts;

import com.matmuh.matmuhsite.entities.User;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

// "students": okulun Microsoft hesabıyla açılmış (YTU_MAIL) ve ADMIN/EDITOR rolü olmayan hesaplar;
// siteyi işleten ekip kendi sayısını şişirmesin.
public interface UsageDao extends Repository<User, UUID> {

    String STUDENT_ID = """
            CASE WHEN u.provider = com.matmuh.matmuhsite.entities.AuthProvider.YTU_MAIL
                  AND com.matmuh.matmuhsite.entities.Role.ROLE_ADMIN NOT MEMBER OF u.authorities
                  AND com.matmuh.matmuhsite.entities.Role.ROLE_EDITOR NOT MEMBER OF u.authorities
                 THEN u.id END
            """;

    String USER_COUNTS = "SELECT COUNT(DISTINCT u.id) AS total, COUNT(DISTINCT " + STUDENT_ID + ") AS students ";

    interface UserCounts {
        long getTotal();

        long getStudents();
    }

    interface WeeklyCounts extends UserCounts {
        LocalDate getWeekStart();
    }

    interface NoteCounts {
        long getPending();

        long getApproved();

        long getRejected();

        long getViews();
    }

    @Query(USER_COUNTS + "FROM User u WHERE u.id <> :systemUserId")
    UserCounts countRegistered(@Param("systemUserId") UUID systemUserId);

    @Query(USER_COUNTS + "FROM RefreshToken t JOIN t.user u WHERE u.id <> :systemUserId AND t.createdAt >= :since")
    UserCounts countSignedInSince(@Param("systemUserId") UUID systemUserId, @Param("since") Instant since);

    // Küçük harf: Hibernate işlev adını JVM diliyle küçültür, Türkçe'de MIN "mın" olur.
    @Query("SELECT min(t.createdAt) FROM RefreshToken t")
    Instant findFirstSignInTime();

    // users'ta kayıt tarihi yok; Microsoft ile kayıt ilk girişle aynı anda olduğu için ilk token sayılır.
    @Query(nativeQuery = true, value = """
            SELECT CAST(date_trunc('week', first_sign_in.at AT TIME ZONE :zone) AS date) AS "weekStart",
                   COUNT(*) AS "total",
                   COUNT(*) FILTER (WHERE first_sign_in.student) AS "students"
            FROM (SELECT MIN(t.created_at) AS at,
                         COALESCE(u.provider = 'YTU_MAIL', false) AND NOT EXISTS (
                             SELECT 1 FROM authorities a
                             WHERE a.user_id = u.id AND a.role IN ('ROLE_ADMIN', 'ROLE_EDITOR')) AS student
                  FROM refresh_tokens t
                  JOIN users u ON u.id = t.user_id
                  WHERE u.is_deleted = false AND u.id <> :systemUserId
                  GROUP BY u.id) first_sign_in
            WHERE first_sign_in.at >= :since
            GROUP BY 1
            """)
    List<WeeklyCounts> countFirstSignInsByWeek(@Param("systemUserId") UUID systemUserId,
                                               @Param("since") Instant since,
                                               @Param("zone") String zone);

    @Query("""
            SELECT COUNT(CASE WHEN n.status = com.matmuh.matmuhsite.entities.NoteReviewStatus.PENDING THEN 1 END) AS pending,
                   COUNT(CASE WHEN n.status = com.matmuh.matmuhsite.entities.NoteReviewStatus.APPROVED THEN 1 END) AS approved,
                   COUNT(CASE WHEN n.status = com.matmuh.matmuhsite.entities.NoteReviewStatus.REJECTED THEN 1 END) AS rejected,
                   COALESCE(SUM(n.viewCount), 0) AS views
            FROM LectureNote n
            """)
    NoteCounts countLectureNotes();

    @Query(USER_COUNTS + "FROM LectureNote n JOIN n.createdBy u WHERE u.id <> :systemUserId")
    UserCounts countNoteUploaders(@Param("systemUserId") UUID systemUserId);

    // Silinmişlik açıkça yazılı: Hibernate alanı kullanılmayan JOIN'i atıyor, @SQLRestriction da onunla gidiyor.
    @Query("SELECT COUNT(e) FROM Enrollment e JOIN e.user u JOIN e.lectureOffering o "
            + "WHERE u.id <> :systemUserId AND u.deleted = false AND o.deleted = false")
    long countEnrollments(@Param("systemUserId") UUID systemUserId);

    @Query(USER_COUNTS + "FROM Enrollment e JOIN e.user u JOIN e.lectureOffering o "
            + "WHERE u.id <> :systemUserId AND u.deleted = false AND o.deleted = false")
    UserCounts countEnrolledUsers(@Param("systemUserId") UUID systemUserId);

    @Query("""
            SELECT COUNT(DISTINCT COALESCE(i.translationGroupId, i.id))
            FROM CollectionItem i
            WHERE i.collectionKey = :collectionKey AND i.archived = false
            """)
    long countPublished(@Param("collectionKey") String collectionKey);
}
