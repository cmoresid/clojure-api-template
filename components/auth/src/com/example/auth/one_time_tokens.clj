(ns com.example.auth.one-time-tokens
  "Single-use, expiring tokens for links in emails (password reset, email
  verification). Issuing a new one invalidates the user's earlier ones."
  (:require [com.example.auth.store :as store]
            [com.example.auth.tokens :as tokens]
            [com.example.database.interface :as database])
  (:import (java.time Instant)))

(def ^:private prefixes
  {"password-reset"     "rst_"
   "email-verification" "vfy_"})

(defn issue!
  "Creates a token for `purpose` (\"password-reset\" or \"email-verification\")
  that expires after `ttl` (a java.time.Duration). Returns the token."
  [{:keys [db clock]} user-id purpose ttl]
  (let [now   (Instant/now clock)
        token (tokens/generate (prefixes purpose))]
    (database/execute-one! db (store/use-up-tokens user-id purpose now))
    (database/execute-one! db (store/insert-one-time-token {:user-id    user-id
                                                            :purpose    purpose
                                                            :token-hash (tokens/sha256 token)
                                                            :expires-at (.plus now ttl)
                                                            :created-at now}))
    token))

(defn consume!
  "Uses up a valid token, returning its user-id; nil if it's unknown, expired or used."
  [{:keys [db clock]} token purpose]
  (when (tokens/well-formed? (prefixes purpose) token)
    (:user-id (database/execute-one! db (store/consume-one-time-token (tokens/sha256 token)
                                                                      purpose
                                                                      (Instant/now clock))))))
