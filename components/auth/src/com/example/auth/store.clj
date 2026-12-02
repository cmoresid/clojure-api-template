(ns com.example.auth.store
  "SQL for sessions, one-time tokens and auth attempts (HoneySQL maps).")

;; --- Sessions ---------------------------------------------------------------

(defn insert-session
  [row]
  {:insert-into :sessions :values [row] :returning [:*]})

(defn select-active-session
  [token-hash now]
  {:select [[:s.id :session-id]
            :s.last-seen-at
            :s.expires-at
            :s.absolute-expires-at
            [:u.id :user-id]
            :u.email
            :u.role
            :u.email-verified-at]
   :from   [[:sessions :s]]
   :join   [[:users :u] [:= :u.id :s.user-id]]
   :where  [:and
            [:= :s.token-hash token-hash]
            [:= :s.revoked-at nil]
            [:> :s.expires-at now]
            [:> :s.absolute-expires-at now]]})

(defn touch-session
  [session-id now expires-at]
  {:update :sessions
   :set    {:last-seen-at now :expires-at expires-at}
   :where  [:= :id session-id]})

(defn revoke-session
  [session-id now]
  {:update :sessions
   :set    {:revoked-at now}
   :where  [:and [:= :id session-id] [:= :revoked-at nil]]})

(defn revoke-user-sessions
  "Revokes all of a user's sessions, except `keep-session-id` if given."
  [user-id now keep-session-id]
  {:update :sessions
   :set    {:revoked-at now}
   :where  (cond-> [:and [:= :user-id user-id] [:= :revoked-at nil]]
             keep-session-id (conj [:<> :id keep-session-id]))})

(defn delete-dead-sessions
  [now]
  {:delete-from :sessions
   :where       [:or [:<= :expires-at now] [:<= :absolute-expires-at now] [:<> :revoked-at nil]]})

;; --- One-time tokens ---------------------------------------------------------

(defn insert-one-time-token
  [row]
  {:insert-into :one-time-tokens :values [row]})

(defn use-up-tokens
  "Marks a user's outstanding tokens for `purpose` as used, so only the newest works."
  [user-id purpose now]
  {:update :one-time-tokens
   :set    {:used-at now}
   :where  [:and [:= :user-id user-id] [:= :purpose purpose] [:= :used-at nil]]})

(defn consume-one-time-token
  "Uses a token if it's valid, returning its user-id. Atomic, so a token can
  only ever be used once."
  [token-hash purpose now]
  {:update    :one-time-tokens
   :set       {:used-at now}
   :where     [:and
               [:= :token-hash token-hash]
               [:= :purpose purpose]
               [:= :used-at nil]
               [:> :expires-at now]]
   :returning [:user-id]})

(defn delete-dead-tokens
  [now]
  {:delete-from :one-time-tokens
   :where       [:or [:<= :expires-at now] [:<> :used-at nil]]})

;; --- Attempts (throttling) ---------------------------------------------------

(defn insert-attempts
  [attempt-keys now]
  {:insert-into :auth-attempts
   :values      (mapv (fn [k] {:key k :attempted-at now}) attempt-keys)})

(defn count-attempts
  [attempt-keys since]
  {:select   [:key [[:count :*] :attempts] [[:min :attempted-at] :oldest]]
   :from     [:auth-attempts]
   :where    [:and [:in :key attempt-keys] [:> :attempted-at since]]
   :group-by [:key]})

(defn delete-attempts
  [attempt-keys]
  {:delete-from :auth-attempts :where [:in :key attempt-keys]})

(defn delete-attempts-before
  [before]
  {:delete-from :auth-attempts :where [:< :attempted-at before]})
