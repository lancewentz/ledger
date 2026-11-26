-- Users, memberships and roles (DESIGN.md §5.4, §6.4). Login is by email. A user belongs to businesses through
-- memberships, each with a role; system admins have no memberships (A6). Every business keeps at least one business
-- admin (A4) and, once any exists, at least one system admin remains (A5). The service layer checks A4–A6 first,
-- holding row locks; these triggers are the backstop.

-- --- app_user -------------------------------------------------------------------------------------------------------

ALTER TABLE app_user
    ADD COLUMN email                  VARCHAR(254),
    ADD COLUMN status                 VARCHAR(12)  NOT NULL DEFAULT 'ACTIVE'
                                      CHECK (status IN ('INVITED','ACTIVE','DEACTIVATED')),
    ADD COLUMN system_admin           BOOLEAN      NOT NULL DEFAULT FALSE,
    -- A7: tokens carry this value; changing it (password change or reset) invalidates every earlier token.
    ADD COLUMN credentials_changed_at TIMESTAMPTZ  NOT NULL DEFAULT date_trunc('milliseconds', now()),
    ADD COLUMN updated_at             TIMESTAMPTZ  NOT NULL DEFAULT now();

UPDATE app_user SET email = lower(username) || '@ledger.local';
-- The Phase 3 placeholder user can never log in; its entries keep their created_by.
UPDATE app_user SET status = 'DEACTIVATED' WHERE username = 'system';

ALTER TABLE app_user
    ALTER COLUMN email SET NOT NULL,
    ADD CONSTRAINT app_user_email_key UNIQUE (email),
    ADD CONSTRAINT app_user_email_lower CHECK (email = lower(email)),
    ALTER COLUMN password_hash DROP NOT NULL,          -- NULL while INVITED
    ADD CONSTRAINT app_user_active_has_password CHECK (status <> 'ACTIVE' OR password_hash IS NOT NULL),
    DROP COLUMN username;

-- --- business_membership --------------------------------------------------------------------------------------------

CREATE TABLE business_membership (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    business_id BIGINT      NOT NULL REFERENCES business(id),
    user_id     BIGINT      NOT NULL REFERENCES app_user(id),
    role        VARCHAR(16) NOT NULL CHECK (role IN ('BUSINESS_ADMIN','USER')),
    active      BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (business_id, user_id)
);
CREATE INDEX idx_membership_user ON business_membership (user_id);

-- Before v1.1 every logged-in user could do everything, so each existing active user becomes a business admin of each
-- existing business (in practice: the dev demo user and Demo Company). An empty database gets nothing.
INSERT INTO business_membership (business_id, user_id, role)
SELECT b.id, u.id, 'BUSINESS_ADMIN'
  FROM business b CROSS JOIN app_user u
 WHERE u.status = 'ACTIVE';

-- Already covered by V6's ALTER DEFAULT PRIVILEGES; stated so the grant is visible next to the table.
GRANT SELECT, INSERT, UPDATE ON business_membership TO ledger_app;

-- --- A4: every business has an admin --------------------------------------------------------------------------------

-- A business admin counts while the membership is active and the user is not DEACTIVATED (invited admins count, which
-- is how a new business gets its first admin).
CREATE FUNCTION assert_business_has_admin(p_business_id BIGINT) RETURNS void
LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM business_membership m
          JOIN app_user u ON u.id = m.user_id
         WHERE m.business_id = p_business_id
           AND m.active
           AND m.role = 'BUSINESS_ADMIN'
           AND u.status <> 'DEACTIVATED') THEN
        RAISE EXCEPTION 'Business % would have no business admin', p_business_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'business_has_admin';
    END IF;
END;
$$;

CREATE FUNCTION business_check_has_admin() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    PERFORM assert_business_has_admin(NEW.id);
    RETURN NULL;
END;
$$;

CREATE FUNCTION membership_check_business_has_admin() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    PERFORM assert_business_has_admin(NEW.business_id);
    IF TG_OP = 'UPDATE' AND OLD.business_id <> NEW.business_id THEN
        PERFORM assert_business_has_admin(OLD.business_id);
    END IF;
    RETURN NULL;
END;
$$;

CREATE FUNCTION user_check_businesses_have_admin() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    v_business_id BIGINT;
BEGIN
    IF NEW.status = 'DEACTIVATED' THEN
        FOR v_business_id IN
            SELECT business_id FROM business_membership
             WHERE user_id = NEW.id AND role = 'BUSINESS_ADMIN' AND active
        LOOP
            PERFORM assert_business_has_admin(v_business_id);
        END LOOP;
    END IF;
    RETURN NULL;
END;
$$;

-- Deferred to commit, so a business and its first admin membership can be inserted in one transaction.
CREATE CONSTRAINT TRIGGER business_has_admin
    AFTER INSERT ON business
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION business_check_has_admin();

CREATE CONSTRAINT TRIGGER membership_business_has_admin
    AFTER INSERT OR UPDATE ON business_membership
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION membership_check_business_has_admin();

CREATE CONSTRAINT TRIGGER user_businesses_have_admin
    AFTER UPDATE OF status ON app_user
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION user_check_businesses_have_admin();

-- --- A5: once there is a system admin, one remains -----------------------------------------------------------------

CREATE FUNCTION user_check_system_has_admin() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS (SELECT 1 FROM app_user WHERE system_admin)
       AND NOT EXISTS (SELECT 1 FROM app_user WHERE system_admin AND status <> 'DEACTIVATED') THEN
        RAISE EXCEPTION 'The last system admin cannot be deactivated'
            USING ERRCODE = 'check_violation', CONSTRAINT = 'system_has_admin';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER system_has_admin
    AFTER UPDATE OF status, system_admin ON app_user
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION user_check_system_has_admin();

-- --- A6: system admins have no memberships -------------------------------------------------------------------------

CREATE FUNCTION membership_reject_system_admin() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS (SELECT 1 FROM app_user WHERE id = NEW.user_id AND system_admin) THEN
        RAISE EXCEPTION 'User % is a system admin and cannot be a member of a business', NEW.user_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'system_admin_has_no_membership';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER membership_not_system_admin
    BEFORE INSERT OR UPDATE OF user_id ON business_membership
    FOR EACH ROW EXECUTE FUNCTION membership_reject_system_admin();

CREATE FUNCTION user_reject_system_admin_with_membership() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.system_admin AND EXISTS (SELECT 1 FROM business_membership WHERE user_id = NEW.id) THEN
        RAISE EXCEPTION 'User % has business memberships and cannot become a system admin', NEW.id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'system_admin_has_no_membership';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER system_admin_without_membership
    BEFORE UPDATE OF system_admin ON app_user
    FOR EACH ROW EXECUTE FUNCTION user_reject_system_admin_with_membership();
