(ns com.example.database.interface-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [com.example.database.interface :as database]
            [com.example.test-support.interface :as ts]))

(use-fixtures :once ts/with-test-db)
(use-fixtures :each ts/truncate!)

(deftest queries-test
  (testing "HoneySQL maps and raw vectors both work, with kebab-case keys"
    (let [db (ts/db)]
      (is (database/healthy? db))
      (is (= {:one-value 1} (database/execute-one! db ["select 1 as one_value"])))
      (is (= [{:n 1} {:n 2}]
             (database/execute! db {:select [[:n :n]]
                                    :from   [[[:unnest [:array [1 2]]] :n]]}))))))

(deftest with-transaction-test
  (let [db       (ts/db)
        user-row {:email "tx@example.com" :password-hash "x"}]
    (testing "rolls back when the body throws"
      (is (thrown? clojure.lang.ExceptionInfo
                   (database/with-transaction [tx db]
                     (database/execute-one! tx {:insert-into :users :values [user-row]})
                     (throw (ex-info "boom" {})))))
      (is (nil? (database/execute-one! db {:select [:id] :from [:users]}))))

    (testing "commits otherwise, and timestamps are Instants"
      (database/with-transaction [tx db]
        (database/execute-one! tx {:insert-into :users :values [user-row]}))
      (is (instance? java.time.Instant
                     (:created-at (database/execute-one! db {:select [:created-at] :from [:users]})))))))
