package dev.expenseledger.auth;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class AuthRepository {
    private final JdbcClient database;

    AuthRepository(JdbcClient database) {
        this.database = database;
    }

    boolean insertAccount(UUID id, String email, String passwordHash) {
        return database.sql("""
                INSERT INTO accounts (id, email, password_hash)
                VALUES (:id, :email, :passwordHash)
                ON CONFLICT (email) DO NOTHING
                """)
                .param("id", id)
                .param("email", email)
                .param("passwordHash", passwordHash)
                .update() == 1;
    }

    Optional<Account> findAccount(String email) {
        return database.sql("""
                SELECT id, password_hash FROM accounts WHERE email = :email
                """)
                .param("email", email)
                .query((row, index) -> new Account(
                        row.getObject("id", UUID.class), row.getString("password_hash")))
                .optional();
    }

    void insertSession(byte[] tokenHash, UUID accountId, OffsetDateTime expiresAt) {
        database.sql("""
                INSERT INTO sessions (token_hash, account_id, expires_at)
                VALUES (:tokenHash, :accountId, :expiresAt)
                """)
                .param("tokenHash", tokenHash)
                .param("accountId", accountId)
                .param("expiresAt", expiresAt)
                .update();
    }

    Optional<UUID> findActiveSession(byte[] tokenHash, OffsetDateTime now) {
        return database.sql("""
                SELECT account_id FROM sessions
                WHERE token_hash = :tokenHash AND expires_at > :now
                """)
                .param("tokenHash", tokenHash)
                .param("now", now)
                .query(UUID.class)
                .optional();
    }

    void deleteSession(byte[] tokenHash) {
        database.sql("DELETE FROM sessions WHERE token_hash = :tokenHash")
                .param("tokenHash", tokenHash)
                .update();
    }

    void deleteExpiredSessions(OffsetDateTime now) {
        database.sql("DELETE FROM sessions WHERE expires_at <= :now")
                .param("now", now)
                .update();
    }

    record Account(UUID id, String passwordHash) {}
}
