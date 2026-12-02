(ns com.example.auth.tokens
  "Opaque random tokens. Only their SHA-256 hash is ever stored, so a database
  leak doesn't hand out working sessions or reset links."
  (:require [clojure.string :as str])
  (:import (java.nio.charset StandardCharsets)
           (java.security MessageDigest SecureRandom)
           (java.util Base64 HexFormat)))

(def ^:private random (SecureRandom.))

(def ^:private max-length 100)

(defn generate
  "A new token: `prefix` followed by 256 random bits, base64url-encoded."
  [prefix]
  (let [bytes (byte-array 32)]
    (.nextBytes ^SecureRandom random bytes)
    (str prefix (.encodeToString (.withoutPadding (Base64/getUrlEncoder)) bytes))))

(defn sha256
  "The SHA-256 digest of a string, as bytes."
  ^bytes [^String s]
  (.digest (MessageDigest/getInstance "SHA-256") (.getBytes s StandardCharsets/UTF_8)))

(defn sha256-hex
  [s]
  (.formatHex (HexFormat/of) (sha256 s)))

(defn well-formed?
  "A cheap check before touching the database."
  [prefix token]
  (and (string? token)
       (<= (count token) max-length)
       (str/starts-with? token prefix)))
