(ns com.example.rest-api.api.docs-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [com.example.rest-api.routes :as routes]
            [com.example.rest-api.test-system :as ts]
            [com.example.web.interface :as web])
  (:import (io.swagger.parser OpenAPIParser)
           (io.swagger.v3.parser.core.models ParseOptions)))

(use-fixtures :once ts/with-system)

(deftest every-route-is-declared-properly-test
  (doseq [{:keys [name auth summary tags responses]} routes/api-routes]
    (testing (str name)
      (is (some? auth) "declares :auth")
      (is (some? summary) "has a summary")
      (is (seq tags) "has tags")
      (is (seq responses) "documents its responses"))))

(deftest openapi-test
  (let [{:keys [status headers body]} (web/response-for (ts/component :app/connector) :get "/openapi.json")
        result (.readContents (OpenAPIParser.) body nil (doto (ParseOptions.) (.setResolve true)))]
    (is (= 200 status))
    (is (= "application/json" (get headers "Content-Type")))
    (testing "the served document is valid OpenAPI 3.1"
      (is (= [] (vec (.getMessages result))))
      (is (= "3.1.0" (.getOpenapi (.getOpenAPI result)))))
    (testing "every API route is documented"
      (is (= (count routes/api-routes)
             (->> (.getPaths (.getOpenAPI result)) vals (mapcat #(.readOperations %)) count))))))

(deftest docs-page-test
  (let [{:keys [status headers body]} (web/response-for (ts/component :app/connector) :get "/docs")]
    (is (= 200 status))
    (is (re-find #"<elements-api" body))
    (is (re-find #"script-src https://cdn.jsdelivr.net" (get headers "Content-Security-Policy")))))
