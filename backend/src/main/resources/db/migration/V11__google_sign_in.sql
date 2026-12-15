-- Sign in with Google (DESIGN.md §5.4, §6.7). A user may link one Google account, identified by the ID token's `sub`
-- (never by email). An ACTIVE user needs a password, a linked Google account, or both (A8); a Google account belongs to
-- at most one user (A9).

ALTER TABLE app_user
    ADD COLUMN google_subject VARCHAR(255),
    ADD CONSTRAINT app_user_google_subject_key UNIQUE (google_subject),
    DROP CONSTRAINT app_user_active_has_password,
    ADD CONSTRAINT app_user_active_can_sign_in
        CHECK (status <> 'ACTIVE' OR password_hash IS NOT NULL OR google_subject IS NOT NULL);
