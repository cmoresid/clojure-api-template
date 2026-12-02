(ns com.example.auth.throttle
  "Limits attempts per key (an email or an IP) over a sliding window, in
  Postgres, so no Redis is needed. Keys are hashed so no emails or IPs are
  stored in plain text. An edge/WAF rate limit is still a good idea."
  (:require [com.example.auth.store :as store]
            [com.example.auth.tokens :as tokens]
            [com.example.database.interface :as database])
  (:import (java.time Duration Instant)))

(defn attempt-key
  "A throttle key like \"login:email:<sha256>\", or nil when `value` is nil."
  [scope kind value]
  (when value
    (str scope ":" kind ":" (tokens/sha256-hex (str value)))))

(defn check!
  "Throws a 429 if any of `attempt-keys` has reached the limit in the window."
  [{:keys [db clock auth-config]} attempt-keys]
  (let [{:keys [max-attempts window-minutes]} (:throttle auth-config)
        attempt-keys (remove nil? attempt-keys)
        now (Instant/now clock)
        window (Duration/ofMinutes window-minutes)]
    (when (seq attempt-keys)
      (when-let [blocked (->> (database/execute! db (store/count-attempts attempt-keys (.minus now window)))
                              (filter #(>= (:attempts %) max-attempts))
                              seq)]
        (let [retry-after (->> blocked
                               (map #(.toSeconds (Duration/between now (.plus ^Instant (:oldest %) window))))
                               (apply max)
                               (max 1))]
          (throw (ex-info "Too many attempts. Try again later."
                          {:type                :error/too-many-requests
                           :code                :too-many-attempts
                           :retry-after-seconds retry-after})))))))

(defn record!
  "Records an attempt against each key."
  [{:keys [db clock]} attempt-keys]
  (when-let [attempt-keys (seq (remove nil? attempt-keys))]
    (database/execute! db (store/insert-attempts attempt-keys (Instant/now clock)))))

(defn clear!
  "Forgets the attempts recorded against `attempt-keys`."
  [{:keys [db]} attempt-keys]
  (when-let [attempt-keys (seq (remove nil? attempt-keys))]
    (database/execute! db (store/delete-attempts attempt-keys))))
