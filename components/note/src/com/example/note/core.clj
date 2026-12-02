(ns com.example.note.core
  (:require [com.example.database.interface :as database]
            [com.example.note.store :as store]))

(defn create-note!
  [db user-id {:keys [title body]}]
  (database/execute-one! db (store/insert-note {:user-id user-id :title title :body (or body "")})))

(defn find-note
  [db user-id note-id]
  (database/execute-one! db (store/select-note user-id note-id)))

(defn list-notes
  [db user-id {:keys [limit before]}]
  (let [rows (database/execute! db (store/select-page user-id {:limit (inc limit) :before before}))
        page (take limit rows)]
    {:items       (vec page)
     :next-cursor (when (> (count rows) limit) (:id (last page)))}))

(defn update-note!
  [db user-id note-id changes]
  (if (seq changes)
    (database/execute-one! db (store/update-note user-id note-id (select-keys changes [:title :body])))
    (find-note db user-id note-id)))

(defn delete-note!
  [db user-id note-id]
  (pos? (:next.jdbc/update-count (database/execute-one! db (store/delete-note user-id note-id)))))
