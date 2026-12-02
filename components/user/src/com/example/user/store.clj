(ns com.example.user.store
  "SQL for the users table (HoneySQL maps).")

(defn insert-user
  [row]
  {:insert-into :users
   :values      [row]
   :on-conflict [:email]
   :do-nothing  true
   :returning   [:*]})

(defn select-by-id
  [user-id]
  {:select [:*] :from [:users] :where [:= :id user-id]})

(defn select-by-email
  [email]
  {:select [:*] :from [:users] :where [:= :email email]})

(defn update-user
  [user-id changes]
  {:update    :users
   :set       (assoc changes :updated-at [:now])
   :where     [:= :id user-id]
   :returning [:*]})

(defn select-page
  [{:keys [limit after]}]
  (cond-> {:select   [:*]
           :from     [:users]
           :order-by [[:id :asc]]
           :limit    limit}
    after (assoc :where [:> :id after])))
