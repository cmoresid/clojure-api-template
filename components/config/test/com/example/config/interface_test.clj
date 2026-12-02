(ns com.example.config.interface-test
  (:require [clojure.test :refer [deftest is testing]]
            [com.example.config.interface :as config]
            [integrant.core :as ig]))

(deftest read-config-test
  (testing "resolves profiles and #ig/ref"
    (let [dev  (config/read-config "com/example/config/test_config.edn" :dev)
          prod (config/read-config "com/example/config/test_config.edn" :prod)]
      (is (= 1 (:value dev)))
      (is (= 2 (:value prod)))
      (is (= (ig/ref :app/db) (get-in dev [:system :app/server :db])))))

  (testing "rejects unknown profiles"
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Unknown profile"
                          (config/read-config "com/example/config/test_config.edn" :staging))))

  (testing "fails clearly when the file is missing"
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"not found"
                          (config/read-config "config/nope.edn" :dev)))))
