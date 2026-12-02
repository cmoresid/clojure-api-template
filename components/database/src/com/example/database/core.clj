(ns com.example.database.core
  (:require [honey.sql :as sql]
            [next.jdbc :as jdbc]
            [next.jdbc.date-time :as date-time]
            [next.jdbc.result-set :as rs])
  (:import (com.zaxxer.hikari HikariConfig HikariDataSource)))

;; Read timestamptz columns as java.time.Instant (writing Instants works once
;; next.jdbc.date-time is loaded).
(date-time/read-as-instant)

(def ^:private query-opts
  {:builder-fn rs/as-unqualified-kebab-maps})

(defn create-datasource
  [{:keys [jdbc-url maximum-pool-size]}]
  (let [config (doto (HikariConfig.)
                 (.setJdbcUrl jdbc-url)
                 (.setMaximumPoolSize (or maximum-pool-size 10))
                 (.setPoolName "app-db"))]
    (HikariDataSource. config)))

(defn close-datasource!
  [^HikariDataSource datasource]
  (.close datasource))

(defn- ->sql
  [query]
  (if (map? query)
    (sql/format query)
    query))

(defn execute!
  [db query]
  (jdbc/execute! db (->sql query) query-opts))

(defn execute-one!
  [db query]
  (jdbc/execute-one! db (->sql query) query-opts))

(defn healthy?
  [db]
  (try
    (= 1 (:ok (execute-one! db ["select 1 as ok"])))
    (catch Exception _
      false)))
