(ns com.example.auth.passwords
  "Password hashing (argon2id) and the password policy (NIST SP 800-63B: a
  minimum length, a generous maximum, no composition rules, and a blocklist of
  common passwords)."
  (:require [buddy.hashers :as hashers]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(defn- hash-options
  [argon2]
  (assoc argon2 :alg :argon2id))

(defn hash-password
  "Hashes a password with argon2id. `argon2`: {:memory (KiB) :iterations :parallelism}."
  [argon2 password]
  (hashers/derive password (hash-options argon2)))

(defn check-password
  "Returns {:valid bool, :update bool}; :update is true when the hash was made
  with different argon2 parameters and should be replaced."
  [argon2 password password-hash]
  (hashers/verify password password-hash (hash-options argon2)))

(def ^:private dummy-hash
  (memoize (fn [argon2] (hash-password argon2 "not a real password; used for timing"))))

(defn burn-time!
  "Spends as long as a real password check, so an unknown email can't be told
  apart from a wrong password by timing."
  [argon2 password]
  (check-password argon2 password (dummy-hash argon2))
  nil)

(def ^:private common-passwords
  (delay
    (with-open [reader (io/reader (io/resource "auth/common-passwords.txt"))]
      (into #{} (map str/lower-case) (line-seq reader)))))

(defn- length
  [^String s]
  (.codePointCount s 0 (count s)))

(defn policy-error
  "Why `password` is not acceptable, or nil. `policy`: {:min-length :max-length}."
  [{:keys [min-length max-length]} password email]
  (let [lower (str/lower-case password)]
    (cond
      (< (length password) min-length) (str "must be at least " min-length " characters")
      (> (length password) max-length) (str "must be at most " max-length " characters")
      (contains? @common-passwords lower) "is too common"
      (and email (= lower (str/lower-case email))) "must not be your email address")))
