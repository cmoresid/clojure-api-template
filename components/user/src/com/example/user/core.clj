(ns com.example.user.core
  (:require [clojure.string :as str]
            [com.example.database.interface :as database]
            [com.example.user.store :as store]))

(defn normalize-email
  [email]
  (some-> email str/trim str/lower-case))

(defn- ->user
  [row]
  (some-> row (update :role keyword)))

(defn create-user!
  [db {:keys [email password-hash role] :or {role :user}}]
  (->user (database/execute-one! db (store/insert-user {:email         (normalize-email email)
                                                        :password-hash password-hash
                                                        :role          (name role)}))))

(defn find-by-id
  [db user-id]
  (->user (database/execute-one! db (store/select-by-id user-id))))

(defn find-by-email
  [db email]
  (->user (database/execute-one! db (store/select-by-email (normalize-email email)))))

(defn set-password-hash!
  [db user-id password-hash]
  (->user (database/execute-one! db (store/update-user user-id {:password-hash password-hash}))))

(defn mark-email-verified!
  [db user-id now]
  (->user (database/execute-one! db (store/update-user user-id {:email-verified-at [:coalesce :email-verified-at now]}))))

(defn set-role!
  [db user-id role]
  (->user (database/execute-one! db (store/update-user user-id {:role (name role)}))))

(defn list-users
  [db {:keys [limit after]}]
  (let [rows (database/execute! db (store/select-page {:limit (inc limit) :after after}))
        page (take limit rows)]
    {:items       (mapv ->user page)
     :next-cursor (when (> (count rows) limit) (:id (last page)))}))
