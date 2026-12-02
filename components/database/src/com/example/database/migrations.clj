(ns com.example.database.migrations
  (:require [migratus.core :as migratus]))

(def ^:private migration-dir "database/migrations")

(defn- migratus-config
  [db]
  {:store         :database
   :migration-dir migration-dir
   :db            {:datasource db}})

(defn migrate!
  [db]
  (migratus/migrate (migratus-config db)))

(defn rollback!
  [db]
  (migratus/rollback (migratus-config db)))

(defn create!
  [migration-name]
  (migratus/create {:migration-dir (str "components/database/resources/" migration-dir)}
                   migration-name))
