(ns com.example.database.interface
  "Postgres access: a connection pool, query helpers and migrations.

  Queries are HoneySQL maps (or raw [sql & params] vectors). Results are
  maps with unqualified kebab-case keys, and timestamps come back as
  java.time.Instant. Every function takes `db` first: a DataSource, or a
  transaction from `with-transaction`."
  (:require [com.example.database.core :as core]
            [com.example.database.migrations :as migrations]
            [next.jdbc]))

(defn create-datasource
  "Creates a HikariCP connection pool. `opts`: :jdbc-url, :maximum-pool-size."
  [opts]
  (core/create-datasource opts))

(defn close-datasource!
  "Closes the connection pool."
  [datasource]
  (core/close-datasource! datasource))

(defn execute!
  "Runs `query` and returns all rows."
  [db query]
  (core/execute! db query))

(defn execute-one!
  "Runs `query` and returns the first row, or nil."
  [db query]
  (core/execute-one! db query))

(defmacro with-transaction
  "Runs body in a transaction: `(with-transaction [tx db] ...)`. Pass `tx`
  to every query that should be part of it. Rolls back if body throws."
  [binding & body]
  `(next.jdbc/with-transaction ~binding ~@body))

(defn healthy?
  "True if the database answers a trivial query."
  [db]
  (core/healthy? db))

(defn migrate!
  "Applies all pending migrations."
  [db]
  (migrations/migrate! db))

(defn rollback!
  "Rolls back the most recent migration."
  [db]
  (migrations/rollback! db))

(defn create-migration!
  "Creates empty up/down migration files for `migration-name` under
  components/database/resources/database/migrations."
  [migration-name]
  (migrations/create! migration-name))
