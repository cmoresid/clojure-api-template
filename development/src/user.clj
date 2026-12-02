(ns user
  "The REPL's starting namespace. Start a REPL with `bb dev`, then:

    (go)      start the dev system (API on http://localhost:8080, docs at /docs)
    (reset)   reload changed code and restart
    (halt)    stop it

    (migrate) / (rollback) / (create-migration \"add-things\")
    (promote-to-admin! \"you@example.com\")"
  (:require [com.example.database.interface :as database]
            [com.example.rest-api.system :as system]
            [com.example.user.interface :as user]
            [integrant.repl :as ir]
            [integrant.repl.state :as state]))

(ir/set-prep! #(system/config :dev))

(def go ir/go)
(def halt ir/halt)
(def reset ir/reset)

(defn db
  "The running system's datasource."
  []
  (or (:app/db state/system) (throw (ex-info "The system isn't running; (go) first" {}))))

(defn migrate
  []
  (database/migrate! (db)))

(defn rollback
  []
  (database/rollback! (db)))

(defn create-migration
  [migration-name]
  (database/create-migration! migration-name))

(defn promote-to-admin!
  [email]
  (if-let [found (user/find-by-email (db) email)]
    (user/set-role! (db) (:id found) :admin)
    (throw (ex-info (str "No user with email " email) {}))))

(comment
  (go)
  (reset)
  (halt))
