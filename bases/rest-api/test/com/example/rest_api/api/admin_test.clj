(ns com.example.rest-api.api.admin-test
  (:require [clojure.test :refer [deftest is use-fixtures]]
            [com.example.rest-api.test-system :as ts :refer [request!]]))

(use-fixtures :once ts/with-system)
(use-fixtures :each ts/reset-state)

(deftest admin-only-test
  (let [member (ts/sign-in! "member@example.com")
        admin  (do (ts/register! "admin@example.com")
                   (ts/make-admin! "admin@example.com")
                   (ts/sign-in! "admin@example.com"))]
    (is (= 401 (:status (request! :get "/api/admin/users"))))
    (is (= "forbidden" (get-in (request! :get "/api/admin/users" {:token member}) [:body :code])))
    (let [{:keys [status body]} (request! :get "/api/admin/users" {:token admin})]
      (is (= 200 status))
      (is (= #{"member@example.com" "admin@example.com"} (set (map :email (:items body)))))
      (is (not-any? :password-hash (:items body))))))
