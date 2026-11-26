package com.lance.ledger.business;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Memberships and the per-request checks built on them (DESIGN.md §5.4). {@code business_membership} has no row-level
 * security; every query here names its business or user. Native queries return quoted camel-case aliases so the
 * projections map reliably.
 */
public interface MembershipRepository extends JpaRepository<Membership, Long> {

	/** One member of a business, joined with the user. */
	interface MemberRow {
		Long getUserId();

		String getEmail();

		String getDisplayName();

		String getRole();

		boolean getActive();

		String getUserStatus();
	}

	/** One business in a user's list. */
	interface MyBusinessRow {
		Long getId();

		String getName();

		String getStatus();

		String getRole();
	}

	/** A count per id. */
	interface CountRow {
		Long getId();

		Long getCount();
	}

	Optional<Membership> findByBusinessIdAndUserId(Long businessId, Long userId);

	/** A1: an active membership of an ACTIVE user. */
	@Query(value = """
			SELECT EXISTS (
			    SELECT 1 FROM business_membership m JOIN app_user u ON u.id = m.user_id
			     WHERE m.business_id = :businessId AND m.user_id = :userId AND m.active AND u.status = 'ACTIVE')
			""", nativeQuery = true)
	boolean isActiveMember(@Param("userId") long userId, @Param("businessId") long businessId);

	/** An active membership of an ACTIVE user with {@code role}. */
	@Query(value = """
			SELECT EXISTS (
			    SELECT 1 FROM business_membership m JOIN app_user u ON u.id = m.user_id
			     WHERE m.business_id = :businessId AND m.user_id = :userId AND m.active AND m.role = :role
			       AND u.status = 'ACTIVE')
			""", nativeQuery = true)
	boolean hasActiveRole(@Param("userId") long userId, @Param("businessId") long businessId,
			@Param("role") String role);

	/**
	 * A4: business admins of {@code businessId} other than {@code userId} that count (active membership, user not
	 * deactivated; invited users count). Call after locking the business row.
	 */
	@Query(value = """
			SELECT count(*) FROM business_membership m JOIN app_user u ON u.id = m.user_id
			 WHERE m.business_id = :businessId AND m.user_id <> :userId AND m.active AND m.role = 'BUSINESS_ADMIN'
			   AND u.status <> 'DEACTIVATED'
			""", nativeQuery = true)
	long countOtherAdmins(@Param("businessId") long businessId, @Param("userId") long userId);

	/** Businesses where {@code userId} is an active business admin, in id order (the order rows are locked in). */
	@Query(value = """
			SELECT business_id FROM business_membership
			 WHERE user_id = :userId AND active AND role = 'BUSINESS_ADMIN' ORDER BY business_id
			""", nativeQuery = true)
	List<Long> businessesAdministeredBy(@Param("userId") long userId);

	/**
	 * Members of a business, by email. Null {@code active} means "any". {@code pattern} is a lower-case LIKE pattern
	 * with {@code !} as the escape character, matched against email and display name.
	 */
	@Query(value = """
			SELECT u.id AS "userId", u.email AS "email", u.display_name AS "displayName", m.role AS "role",
			       m.active AS "active", u.status AS "userStatus"
			  FROM business_membership m JOIN app_user u ON u.id = m.user_id
			 WHERE m.business_id = :businessId
			   AND (CAST(:active AS BOOLEAN) IS NULL OR m.active = :active)
			   AND (lower(u.email) LIKE :pattern ESCAPE '!' OR lower(u.display_name) LIKE :pattern ESCAPE '!')
			 ORDER BY u.email
			""", nativeQuery = true)
	List<MemberRow> members(@Param("businessId") long businessId, @Param("active") Boolean active,
			@Param("pattern") String pattern);

	@Query(value = """
			SELECT u.id AS "userId", u.email AS "email", u.display_name AS "displayName", m.role AS "role",
			       m.active AS "active", u.status AS "userStatus"
			  FROM business_membership m JOIN app_user u ON u.id = m.user_id
			 WHERE m.business_id = :businessId AND m.user_id = :userId
			""", nativeQuery = true)
	Optional<MemberRow> member(@Param("businessId") long businessId, @Param("userId") long userId);

	/** The user's active memberships, by business name. Suspended businesses are included, with their status. */
	@Query(value = """
			SELECT b.id AS "id", b.name AS "name", b.status AS "status", m.role AS "role"
			  FROM business_membership m JOIN business b ON b.id = m.business_id
			 WHERE m.user_id = :userId AND m.active
			 ORDER BY b.name, b.id
			""", nativeQuery = true)
	List<MyBusinessRow> businessesOf(@Param("userId") long userId);

	@Query(value = """
			SELECT business_id AS "id", count(*) AS "count" FROM business_membership
			 WHERE active AND business_id IN (:businessIds) GROUP BY business_id
			""", nativeQuery = true)
	List<CountRow> activeMembersPerBusiness(@Param("businessIds") Collection<Long> businessIds);

	@Query(value = """
			SELECT user_id AS "id", count(*) AS "count" FROM business_membership
			 WHERE active AND user_id IN (:userIds) GROUP BY user_id
			""", nativeQuery = true)
	List<CountRow> activeBusinessesPerUser(@Param("userIds") Collection<Long> userIds);

}
