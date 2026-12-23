package com.matmuh.matmuhsite.dataAccess.abstracts;

import com.matmuh.matmuhsite.entities.Role;
import com.matmuh.matmuhsite.entities.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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
public interface UserDao extends JpaRepository<User, UUID> {
    Optional<User> findByUsername(String username);

    // Aynı adresle birden çok canlı satır olabilir (kolonda tekillik yok); hata vermek yerine hep aynı satır döner.
    default Optional<User> findByEmail(String email) {
        return oldestSpelled(email, findAllWithAddress(email));
    }

    default Optional<User> oldestSpelled(String email, List<User> users) {
        return oldestOf(users.stream().filter(user -> user.getEmail().equals(email)).toList());
    }

    default Optional<User> oldestOf(List<User> users) {
        if (users.size() < 2) {
            return users.stream().findFirst();
        }
        var oldest = findOldestId(users.stream().map(User::getId).toList());
        return users.stream().filter(user -> user.getId().equals(oldest)).findFirst();
    }

    @Query("SELECT u FROM User u WHERE lower(u.email) = lower(:email)")
    List<User> findAllWithAddress(@Param("email") String email);

    // users'ta kayıt tarihi yok; ilk giriş (ilk yenileme token'ı) onun yerine geçer. Hiç girilmemiş satır en sonda.
    @Query(nativeQuery = true, value = """
            SELECT u.id FROM users u LEFT JOIN refresh_tokens t ON t.user_id = u.id
            WHERE u.id IN (:ids)
            GROUP BY u.id
            ORDER BY min(t.created_at) NULLS LAST, u.id
            LIMIT 1
            """)
    UUID findOldestId(@Param("ids") Collection<UUID> ids);

    // Adres başına sıraya sokar, işlem bitince kendiliğinden bırakılır. FROM'da: void sonucu Hibernate okuyamaz.
    @Query(nativeQuery = true, value = "SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(lower(:email), 0))")
    Integer lockAddress(@Param("email") String email);

    // Varlık üzerinden yazmak bütün kolonları yazar ve o anda konan engeli geri alırdı.
    @Modifying(clearAutomatically = true)
    @Query("UPDATE User u SET u.department = :department WHERE u.id = :id")
    void updateDepartment(@Param("id") UUID id, @Param("department") String department);

    @Query("""
            SELECT u FROM User u
            WHERE (:role IS NULL OR :role MEMBER OF u.authorities)
              AND (:blocked IS NULL
                   OR (:blocked = TRUE AND u.blockedAt IS NOT NULL)
                   OR (:blocked = FALSE AND u.blockedAt IS NULL))
              AND (CAST(:search AS String) IS NULL
                   OR LOWER(u.email) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%'))
                   OR LOWER(CONCAT(u.firstName, ' ', u.lastName)) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')))
            """)
    Page<User> search(@Param("role") Role role, @Param("search") String search,
                      @Param("blocked") Boolean blocked, Pageable pageable);
}
