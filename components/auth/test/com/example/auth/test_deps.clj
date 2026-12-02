(ns com.example.auth.test-deps
  "deps for auth tests: the test database, a mutable clock and a memory mailer."
  (:require [com.example.email.interface :as email]
            [com.example.test-support.interface :as ts])
  (:import (java.time Instant)))

(def auth-config
  {:app-url  "https://app.example.com"
   :session  {:idle-timeout-days 14 :absolute-timeout-days 30 :touch-interval-minutes 60}
   :password {:min-length 15 :max-length 128}
   ;; Cheap parameters so tests are fast. Production uses far stronger ones.
   :argon2   {:memory 1024 :iterations 1 :parallelism 1}
   :throttle {:max-attempts 3 :window-minutes 15}})

(defn fresh-deps
  []
  {:db          (ts/db)
   :clock       (ts/mutable-clock (Instant/parse "2026-06-01T12:00:00Z"))
   :email       (email/create-sender {:type :memory :from "app@example.com" :async? false})
   :auth-config auth-config})

(defn last-email
  [deps]
  (last (email/sent-messages (:email deps))))

(defn link-token
  "The token in the last email's link."
  [deps]
  (second (re-find #"#token=(\S+)" (:text (last-email deps)))))
