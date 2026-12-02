(ns com.example.test-support.db
  (:require [clojure.string :as str]
            [com.example.database.interface :as database]))

(def ^:dynamic *db* nil)

(defn test-database-url
  []
  (or (System/getenv "TEST_DATABASE_URL")
      "jdbc:postgresql://localhost:5432/app_test?user=claude"))

(defn with-test-db
  [f]
  (let [datasource (database/create-datasource {:jdbc-url          (test-database-url)
                                                :maximum-pool-size 4})]
    (try
      (database/migrate! datasource)
      (binding [*db* datasource]
        (f))
      (finally
        (database/close-datasource! datasource)))))

(defn db
  []
  (or *db* (throw (ex-info "No test database; add the with-test-db fixture" {}))))

(defn truncate!
  [datasource]
  (let [tables (->> (database/execute! datasource
                                       ["select tablename from pg_tables
                                         where schemaname = 'public'
                                           and tablename <> 'schema_migrations'"])
                    (map :tablename))]
    (when (seq tables)
      (database/execute! datasource
                         [(str "truncate table " (str/join ", " tables) " cascade")]))))
