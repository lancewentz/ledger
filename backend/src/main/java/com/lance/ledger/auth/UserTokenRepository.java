package com.lance.ledger.auth;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface UserTokenRepository extends JpaRepository<UserToken, Long> {

	/** Locks the row, so two requests using the same link at once can't both succeed. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<UserToken> findByTokenHash(String tokenHash);

	/** Reads a token without locking it, to check a link before it is used. */
	@Query("select t from UserToken t where t.tokenHash = :tokenHash")
	Optional<UserToken> peekByTokenHash(@Param("tokenHash") String tokenHash);

	/** Marks the user's unused tokens of {@code purpose} as used, so only the newest link works. */
	@Modifying(flushAutomatically = true)
	@Query("""
			update UserToken t set t.usedAt = :now
			where t.userId = :userId and t.purpose = :purpose and t.usedAt is null
			""")
	int supersede(@Param("userId") long userId, @Param("purpose") UserToken.Purpose purpose,
			@Param("now") Instant now);

}
