(ns com.example.rest-api.api.health-test
  (:require [clojure.test :refer [deftest is use-fixtures]]
            [com.example.rest-api.test-system :as ts :refer [request!]]))

(use-fixtures :once ts/with-system)

(deftest health-test
  (is (= {:status 200 :body {:status "ok"}} (select-keys (request! :get "/health") [:status :body])))
  (is (= 200 (:status (request! :get "/health/ready")))))
