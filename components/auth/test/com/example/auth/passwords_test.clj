(ns com.example.auth.passwords-test
  (:require [clojure.test :refer [deftest is testing]]
            [com.example.auth.passwords :as passwords]
            [com.example.auth.tokens :as tokens]))

(def policy {:min-length 15 :max-length 128})
(def argon2 {:memory 1024 :iterations 1 :parallelism 1})

(deftest policy-test
  (is (nil? (passwords/policy-error policy "correct horse battery staple" "a@b.co")))
  (is (= "must be at least 15 characters" (passwords/policy-error policy "short" nil)))
  (is (= "must be at most 128 characters" (passwords/policy-error policy (apply str (repeat 129 "x")) nil)))
  (is (= "must not be your email address" (passwords/policy-error policy "Someone@Example.com" "someone@example.com")))
  (testing "length counts characters, not UTF-16 units"
    (is (some? (passwords/policy-error policy (apply str (repeat 14 "😀")) nil))))
  (testing "common passwords are rejected"
    (is (= "is too common" (passwords/policy-error policy "000000000000000" nil)))))

(deftest hashing-test
  (let [hash (passwords/hash-password argon2 "correct horse battery staple")]
    (is (re-find #"^argon2id\$" hash))
    (is (= {:valid true :update false} (passwords/check-password argon2 "correct horse battery staple" hash)))
    (is (false? (:valid (passwords/check-password argon2 "wrong" hash))))
    (testing "a hash made with old parameters is flagged for rehashing"
      (is (:update (passwords/check-password (assoc argon2 :memory 2048) "correct horse battery staple" hash))))))

(deftest tokens-test
  (let [token (tokens/generate "ses_")]
    (is (re-matches #"ses_[A-Za-z0-9_-]{43}" token))
    (is (not= token (tokens/generate "ses_")))
    (is (= 32 (alength (tokens/sha256 token))))
    (is (tokens/well-formed? "ses_" token))
    (is (not (tokens/well-formed? "rst_" token)))
    (is (not (tokens/well-formed? "ses_" (apply str "ses_" (repeat 200 "a")))))))
