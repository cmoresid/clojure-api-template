(ns com.example.test-support.interface
  "Helpers shared by tests: a migrated test database and a controllable clock.
  Only on the classpath in tests (see the :test alias in projects/api/deps.edn)."
  (:require [com.example.test-support.clock :as clock]
            [com.example.test-support.db :as db]))

(defn test-database-url
  "JDBC URL of the test database (TEST_DATABASE_URL, or the docker compose default)."
  []
  (db/test-database-url))

(defn with-test-db
  "A :once fixture: creates a pool for the test database, migrates it and binds
  it to `*db*` (read it with `(db)`)."
  [f]
  (db/with-test-db f))

(defn db
  "The test database bound by `with-test-db`."
  []
  (db/db))

(defn truncate!
  "An :each fixture (or a plain call with a datasource): empties every table."
  ([f]
   (db/truncate! (db/db))
   (f))
  ([datasource _]
   (db/truncate! datasource)))

(defn mutable-clock
  "A java.time.Clock that stays at `instant` until moved with `advance!`/`set!`."
  [instant]
  (clock/mutable-clock instant))

(defn advance!
  "Moves a mutable clock forward by a java.time.Duration."
  [clock duration]
  (clock/advance! clock duration))

(defn set-instant!
  "Moves a mutable clock to `instant`."
  [clock instant]
  (clock/set-instant! clock instant))
