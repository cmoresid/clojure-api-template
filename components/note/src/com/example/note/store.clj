(ns com.example.note.store
  "SQL for the notes table (HoneySQL maps).")

(defn insert-note
  [row]
  {:insert-into :notes :values [row] :returning [:*]})

(defn select-note
  [user-id note-id]
  {:select [:*] :from [:notes] :where [:and [:= :user-id user-id] [:= :id note-id]]})

(defn select-page
  "Keyset pagination: ids are UUIDv7, so ordering by id is ordering by creation."
  [user-id {:keys [limit before]}]
  {:select   [:*]
   :from     [:notes]
   :where    (cond-> [:and [:= :user-id user-id]]
               before (conj [:< :id before]))
   :order-by [[:id :desc]]
   :limit    limit})

(defn update-note
  [user-id note-id changes]
  {:update    :notes
   :set       (assoc changes :updated-at [:now])
   :where     [:and [:= :user-id user-id] [:= :id note-id]]
   :returning [:*]})

(defn delete-note
  [user-id note-id]
  {:delete-from :notes :where [:and [:= :user-id user-id] [:= :id note-id]]})
