(ns com.example.rest-api.system-test
  (:require [clojure.test :refer [deftest is]]
            [com.example.rest-api.system :as system]))

(deftest prod-config-requires-env-test
  ;; DATABASE_URL, APP_URL and PUBLIC_URL aren't set in tests.
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Invalid configuration"
                        (system/config :prod))))
