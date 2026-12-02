(ns com.example.user.interface-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [com.example.test-support.interface :as ts]
            [com.example.user.interface :as user]))

(use-fixtures :once ts/with-test-db)
(use-fixtures :each ts/truncate!)

(deftest create-and-find-test
  (let [db      (ts/db)
        created (user/create-user! db {:email " Ada@Example.com " :password-hash "hash"})]
    (testing "emails are normalized and the role defaults to :user"
      (is (= "ada@example.com" (:email created)))
      (is (= :user (:role created)))
      (is (nil? (:email-verified-at created))))

    (testing "lookups are case-insensitive"
      (is (= (:id created) (:id (user/find-by-email db "ADA@example.com"))))
      (is (= created (user/find-by-id db (:id created)))))

    (testing "a taken email returns nil"
      (is (nil? (user/create-user! db {:email "ada@example.com" :password-hash "other"}))))))

(deftest updates-test
  (let [db           (ts/db)
        {:keys [id]} (user/create-user! db {:email "u@example.com" :password-hash "old"})
        first-time   #inst "2026-01-01T00:00:00Z"]
    (is (= "new" (:password-hash (user/set-password-hash! db id "new"))))
    (is (= :admin (:role (user/set-role! db id :admin))))
    (testing "verification keeps the first timestamp"
      (user/mark-email-verified! db id (.toInstant first-time))
      (user/mark-email-verified! db id (java.time.Instant/now))
      (is (= (.toInstant first-time) (:email-verified-at (user/find-by-id db id)))))))

(deftest list-users-test
  (let [db (ts/db)]
    (doseq [i (range 5)]
      (user/create-user! db {:email (str "user" i "@example.com") :password-hash "x"}))
    (let [page-1 (user/list-users db {:limit 3})
          page-2 (user/list-users db {:limit 3 :after (:next-cursor page-1)})]
      (is (= ["user0@example.com" "user1@example.com" "user2@example.com"] (map :email (:items page-1))))
      (is (= ["user3@example.com" "user4@example.com"] (map :email (:items page-2))))
      (is (nil? (:next-cursor page-2))))))
