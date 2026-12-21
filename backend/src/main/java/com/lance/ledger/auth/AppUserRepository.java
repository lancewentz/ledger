package com.lance.ledger.auth;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** {@code app_user} has no row-level security: login and system-admin code read it across businesses. */
public interface AppUserRepository extends JpaRepository<AppUser, Long> {

	/** {@code email} must already be lower-case (see {@link Emails#normalize}). */
	Optional<AppUser> findByEmail(String email);

	/** The user who linked this Google account (ID token {@code sub}), if any (v1.3). */
	Optional<AppUser> findByGoogleSubject(String googleSubject);

	boolean existsByGoogleSubject(String googleSubject);

	boolean existsBySystemAdminTrueAndStatusNot(UserStatus status);

	/**
	 * Filtered list for system admins. Null {@code status} or {@code systemAdmin} means "any". {@code pattern} is a
	 * lower-case LIKE pattern with {@code !} as the escape character, matched against email and display name.
	 */
	@Query("""
			select u from AppUser u
			where (:status is null or u.status = :status)
			  and (:systemAdmin is null or u.systemAdmin = :systemAdmin)
			  and (lower(u.email) like :pattern escape '!' or lower(u.displayName) like :pattern escape '!')
			""")
	Page<AppUser> search(@Param("status") UserStatus status, @Param("systemAdmin") Boolean systemAdmin,
			@Param("pattern") String pattern, Pageable pageable);

	/**
	 * Ids of the system admins that are not deactivated, locking their rows. Concurrent deactivations therefore run one
	 * after the other, and the second one sees the first one's result, so together they can't remove the last system
	 * admin (A5).
	 */
	@Query(value = """
			SELECT id FROM app_user WHERE system_admin AND status <> 'DEACTIVATED' ORDER BY id FOR UPDATE
			""", nativeQuery = true)
	List<Long> lockRemainingSystemAdmins();

	/**
	 * Stores the time of a successful login (V12). A plain UPDATE of one column, so it changes neither
	 * {@code updated_at} nor {@code credentials_changed_at}; pending entity changes are flushed first.
	 */
	@Modifying(flushAutomatically = true)
	@Query(value = "UPDATE app_user SET last_login_at = :at WHERE id = :id", nativeQuery = true)
	void recordLogin(@Param("id") long id, @Param("at") Instant at);

}
