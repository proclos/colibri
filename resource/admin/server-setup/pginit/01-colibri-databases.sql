-- colibri: runs once, when PostgreSQL initialises an empty data directory (POSTGRES_DB creates colibri).
-- The XML setting the colibri database needs (resource/doc/deployment.md §7: large project XML fails under xmloption
-- content). colibristore and colibridrill are left to the application: it creates them at start-up when they are
-- missing, colibristore with the aggregates first and last of temporary.sql (TaskController.checkTemporaryPersistence).
ALTER DATABASE colibri SET xmloption = document;
