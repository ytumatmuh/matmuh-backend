package com.matmuh.matmuhsite.business.concretes;

import com.matmuh.matmuhsite.business.abstracts.RefreshTokenService;
import com.matmuh.matmuhsite.core.exceptions.InvalidCredentialsException;
import com.matmuh.matmuhsite.dataAccess.abstracts.UserDao;
import com.matmuh.matmuhsite.entities.Role;
import com.matmuh.matmuhsite.entities.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

// Havuzda tek bağlantı: iptal ikinci bir bağlantı isterse istek zaman aşımına düşer. Eşzamanlı
// tekrar kullanımlar gerçek havuzu da bu yolla kilitleyebiliyordu.
@SpringBootTest(properties = {
        "spring.datasource.hikari.maximum-pool-size=1",
        "spring.datasource.hikari.connection-timeout=2000"})
class RefreshTokenReuseTest {

    @Autowired
    RefreshTokenService refreshTokens;

    @Autowired
    UserDao userDao;

    @Autowired
    JdbcTemplate jdbc;

    private User user;

    @BeforeEach
    void createUser() {
        user = userDao.save(User.builder()
                .email("reuse-" + UUID.randomUUID() + "@std.yildiz.edu.tr")
                .firstName("Reuse")
                .lastName("Test")
                .authorities(Set.of(Role.ROLE_USER))
                .build());
    }

    @AfterEach
    void removeUser() {
        jdbc.update("DELETE FROM refresh_tokens WHERE user_id = ?", user.getId());
        jdbc.update("DELETE FROM authorities WHERE user_id = ?", user.getId());
        jdbc.update("DELETE FROM users WHERE id = ?", user.getId());
    }

    private int liveTokens() {
        return jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NULL",
                Integer.class, user.getId());
    }

    @Test
    void reusingARetiredTokenRevokesTheWholeFamilyForGood() {
        var first = refreshTokens.issueTokens(user).getRefreshToken();
        var second = refreshTokens.rotate(first).getRefreshToken();
        assertEquals(1, liveTokens());

        var reused = assertThrows(InvalidCredentialsException.class, () -> refreshTokens.rotate(first));

        assertEquals("auth.refresh.reused", reused.getMessage());
        assertEquals(0, liveTokens());
        assertThrows(InvalidCredentialsException.class, () -> refreshTokens.rotate(second));
    }

    @Test
    void anotherSessionOfTheSameUserSurvives() {
        var stolen = refreshTokens.issueTokens(user).getRefreshToken();
        var other = refreshTokens.issueTokens(user).getRefreshToken();
        refreshTokens.rotate(stolen);
        assertThrows(InvalidCredentialsException.class, () -> refreshTokens.rotate(stolen));

        refreshTokens.rotate(other);

        assertEquals(1, liveTokens());
    }
}
