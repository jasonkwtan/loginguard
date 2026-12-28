ALTER TABLE users ADD COLUMN disposable BOOLEAN NOT NULL DEFAULT FALSE;

-- Cascade removes authenticated sessions atomically with the account. It also
-- prevents a concurrent sign-in from saving a session for the deleted email.
-- Check new writes without requiring an inventory of historical orphan sessions.
ALTER TABLE spring_session
    ADD CONSTRAINT spring_session_user_fk FOREIGN KEY (principal_name)
    REFERENCES users (email) ON DELETE CASCADE NOT VALID;
