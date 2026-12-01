-- One account per email and per username regardless of case.
-- Before this, "Luca" and "luca" (or Foo@x.de and foo@x.de) could both register.
-- If this fails on an existing database, find the duplicates with:
--   SELECT lower(email), count(*) FROM user_data GROUP BY 1 HAVING count(*) > 1;
--   SELECT lower(username), count(*) FROM user_data GROUP BY 1 HAVING count(*) > 1;
CREATE UNIQUE INDEX IF NOT EXISTS uk_user_data_email_lower ON user_data (lower(email));
CREATE UNIQUE INDEX IF NOT EXISTS uk_user_data_username_lower ON user_data (lower(username));
