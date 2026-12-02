(ns com.example.email.interface-test
  (:require [clojure.test :refer [deftest is]]
            [com.example.email.interface :as email]))

(deftest memory-sender-test
  (let [sender (email/create-sender {:type :memory :from "app@example.com" :async? false})]
    (email/send! sender {:to "a@example.com" :subject "Hi" :text "Hello"})
    (is (= [{:from "app@example.com" :to "a@example.com" :subject "Hi" :text "Hello"}]
           (email/sent-messages sender)))))

(deftest async-sender-test
  (let [sender (email/create-sender {:type :memory :from "app@example.com" :async? true})]
    (email/send! sender {:to "a@example.com" :subject "Hi" :text "Hello"})
    (email/stop! sender)
    (is (= 1 (count (email/sent-messages sender))))))
