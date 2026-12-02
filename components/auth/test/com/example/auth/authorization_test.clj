(ns com.example.auth.authorization-test
  (:require [clojure.test :refer [deftest is testing]]
            [com.example.auth.interface :as auth]))

(defn- outcome
  [requirement identity]
  (try
    (auth/authorize requirement identity)
    :ok
    (catch clojure.lang.ExceptionInfo e
      (or (:code (ex-data e)) :invalid))))

(def member {:user-id 1 :role :user :email-verified? true})
(def unverified (assoc member :email-verified? false))
(def admin (assoc member :role :admin))

(deftest authorize-test
  (testing ":public lets anyone in"
    (is (= :ok (outcome :public nil))))
  (testing ":user needs a session"
    (is (= :unauthenticated (outcome :user nil)))
    (is (= :ok (outcome :user unverified))))
  (testing ":verified needs a verified email"
    (is (= :unauthenticated (outcome :verified nil)))
    (is (= :email-not-verified (outcome :verified unverified)))
    (is (= :ok (outcome :verified member))))
  (testing "roles"
    (is (= :unauthenticated (outcome {:roles #{:admin}} nil)))
    (is (= :forbidden (outcome {:roles #{:admin}} member)))
    (is (= :ok (outcome {:roles #{:admin}} admin))))
  (testing "a missing or unknown requirement fails closed"
    (is (= :invalid (outcome nil member)))
    (is (= :invalid (outcome :admin admin)))
    (is (= :invalid (outcome {:roles [:admin]} admin)))))
