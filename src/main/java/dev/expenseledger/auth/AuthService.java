package dev.expenseledger.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class AuthService {
    private static final Duration SESSION_TTL = Duration.ofHours(1);

    private final AuthRepository repository;
    private final PasswordEncoder passwords;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final String dummyPasswordHash;

    AuthService(AuthRepository repository, PasswordEncoder passwords, Clock clock) {
        this.repository = repository;
        this.passwords = passwords;
        this.clock = clock;
        this.dummyPasswordHash = passwords.encode(UUID.randomUUID().toString());
    }

    RegisteredAccount register(String email, String password) {
        String normalizedEmail = email.toLowerCase(Locale.ROOT);
        UUID id = UUID.randomUUID();
        if (!repository.insertAccount(id, normalizedEmail, passwords.encode(password))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email is already registered");
        }
        return new RegisteredAccount(id, normalizedEmail);
    }

    Session login(String email, String password) {
        AuthRepository.Account account = repository.findAccount(email.toLowerCase(Locale.ROOT))
                .orElse(null);
        String passwordHash = account == null ? dummyPasswordHash : account.passwordHash();
        if (!passwords.matches(password, passwordHash) || account == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }

        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        OffsetDateTime expiresAt = OffsetDateTime.now(clock).plus(SESSION_TTL);
        repository.insertSession(hash(token), account.id(), expiresAt);
        return new Session(token, "Bearer", expiresAt.toInstant());
    }

    Optional<UUID> findActiveAccount(String token) {
        return repository.findActiveSession(hash(token), OffsetDateTime.now(clock));
    }

    void logout(String token) {
        repository.deleteSession(hash(token));
    }

    @Scheduled(initialDelayString = "PT1H", fixedDelayString = "PT1H")
    void deleteExpiredSessions() {
        repository.deleteExpiredSessions(OffsetDateTime.now(clock));
    }

    private static byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException cause) {
            throw new IllegalStateException("SHA-256 must be available", cause);
        }
    }

    record RegisteredAccount(UUID id, String email) {}

    record Session(String accessToken, String tokenType, Instant expiresAt) {
        @Override
        public String toString() {
            return "Session[expiresAt=" + expiresAt + "]";
        }
    }
}
