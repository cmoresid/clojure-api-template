(ns com.example.auth.sessions
  "Server-side sessions. The client holds an opaque token; we store its hash.
  Sessions expire after an idle timeout (which slides as they're used) and at
  an absolute cap, and can be revoked at any time."
  (:require [com.example.auth.store :as store]
            [com.example.auth.tokens :as tokens]
            [com.example.database.interface :as database])
  (:import (java.time Duration Instant)))

(def token-prefix "ses_")

(defn- earliest
  [^Instant a ^Instant b]
  (if (.isBefore a b) a b))

(defn- truncate
  [s n]
  (when s (subs s 0 (min n (count s)))))

(defn create!
  "Starts a session for `user-id`. Returns {:token :expires-at :max-age-seconds}."
  [{:keys [db clock auth-config]} user-id {:keys [ip user-agent]}]
  (let [{:keys [idle-timeout-days absolute-timeout-days]} (:session auth-config)
        now (Instant/now clock)
        token (tokens/generate token-prefix)
        absolute-end (.plus now (Duration/ofDays absolute-timeout-days))
        idle-end (earliest (.plus now (Duration/ofDays idle-timeout-days)) absolute-end)]
    (database/execute-one! db (store/insert-session {:user-id             user-id
                                                     :token-hash          (tokens/sha256 token)
                                                     :created-at          now
                                                     :last-seen-at        now
                                                     :expires-at          idle-end
                                                     :absolute-expires-at absolute-end
                                                     :ip ip
                                                     :user-agent          (truncate user-agent 255)}))
    {:token           token
     :expires-at      idle-end
     :max-age-seconds (.toSeconds (Duration/ofDays absolute-timeout-days))}))

(defn- touch!
  "Slides the idle timeout, at most once per touch interval to limit writes."
  [{:keys [db auth-config]} session ^Instant now]
  (let [{:keys [idle-timeout-days touch-interval-minutes]} (:session auth-config)]
    (when-not (.isAfter (.plus ^Instant (:last-seen-at session) (Duration/ofMinutes touch-interval-minutes)) now)
      (database/execute-one! db (store/touch-session (:session-id session)
                                                     now
                                                     (earliest (.plus now (Duration/ofDays idle-timeout-days))
                                                               (:absolute-expires-at session)))))))

(defn authenticate
  "The identity for a session token, or nil if it isn't a live session:
  {:user-id :email :role :email-verified? :session-id}."
  [{:keys [db clock] :as deps} token]
  (when (tokens/well-formed? token-prefix token)
    (let [now (Instant/now clock)]
      (when-let [session (database/execute-one! db (store/select-active-session (tokens/sha256 token) now))]
        (touch! deps session now)
        {:user-id         (:user-id session)
         :email           (:email session)
         :role            (keyword (:role session))
         :email-verified? (some? (:email-verified-at session))
         :session-id      (:session-id session)}))))

(defn revoke!
  [{:keys [db clock]} session-id]
  (database/execute-one! db (store/revoke-session session-id (Instant/now clock))))

(defn revoke-all!
  "Revokes every session of the user, except `keep-session-id` (may be nil)."
  [{:keys [db clock]} user-id keep-session-id]
  (database/execute-one! db (store/revoke-user-sessions user-id (Instant/now clock) keep-session-id)))
