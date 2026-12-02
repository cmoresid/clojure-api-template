(ns com.example.auth.interface
  "Authentication (email + password, opaque server-side sessions) and
  route-level authorization. Functions take `deps`: {:db :clock :email
  :auth-config}. Failures are thrown as ex-info with an :error/* :type."
  (:require [com.example.auth.authorization :as authorization]
            [com.example.auth.core :as core]
            [com.example.auth.passwords :as passwords]))

(defn register!
  "{:email :password :ip}. Always returns nil (see core/register!)."
  [deps registration]
  (core/register! deps registration))

(defn verify-email!
  "Verifies the email for an email-verification token. Returns the user."
  [deps token]
  (core/verify-email! deps token))

(defn resend-verification!
  [deps identity]
  (core/resend-verification! deps identity))

(defn login!
  "{:email :password :ip :user-agent} -> {:user :token :expires-at :max-age-seconds}."
  [deps credentials]
  (core/login! deps credentials))

(defn authenticate
  "The identity for a session token, or nil:
  {:user-id :email :role :email-verified? :session-id}."
  [deps token]
  (core/authenticate deps token))

(defn logout!
  [deps identity]
  (core/logout! deps identity))

(defn logout-everywhere!
  [deps identity]
  (core/logout-everywhere! deps identity))

(defn change-password!
  "{:current-password :new-password}. Signs out the user's other sessions."
  [deps identity passwords]
  (core/change-password! deps identity passwords))

(defn request-password-reset!
  "{:email :ip}. Always returns nil."
  [deps request]
  (core/request-password-reset! deps request))

(defn reset-password!
  "{:token :password}. Signs out every session."
  [deps reset]
  (core/reset-password! deps reset))

(defn delete-expired!
  "Housekeeping: removes dead sessions, tokens and attempts."
  [deps]
  (core/delete-expired! deps))

(defn authorize
  "Throws unless `identity` meets a route's :auth requirement
  (:public, :user, :verified or {:roles #{...}})."
  [requirement identity]
  (authorization/authorize requirement identity))

(defn hash-password
  "Hashes a password (for seeding users, e.g. in tests or the REPL)."
  [argon2 password]
  (passwords/hash-password argon2 password))
