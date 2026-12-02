(ns com.example.openapi.interface-test
  (:require [clojure.test :refer [deftest is testing]]
            [com.example.openapi.interface :as openapi]
            [com.example.web.interface :as web])
  (:import (io.swagger.parser OpenAPIParser)
           (io.swagger.v3.parser.core.models ParseOptions)))

(def Thing
  [:map
   [:id :uuid]
   [:display-name [:string {:min 1 :max 50}]]
   [:count :int]
   [:created-at web/Timestamp]
   [:kind [:enum :big :small]]
   [:parent-id {:optional true} [:maybe :uuid]]])

(def routes
  [{:path       "/things/:thing-id"
    :method     :get
    :name       :things/get
    :summary    "Get a thing"
    :tags       ["Things"]
    :auth       :user
    :parameters {:path  [:map [:thing-id :uuid]]
                 :query [:map [:page-size {:optional true} [:int {:min 1 :max 100}]]]}
    :responses  {200 {:description "The thing" :body #'Thing}
                 404 {:description "No such thing" :body web/Problem}}
    :handler    identity}
   {:path       "/things"
    :method     :post
    :name       :things/create
    :summary    "Create a thing"
    :tags       ["Things"]
    :auth       {:roles #{:admin}}
    :parameters {:body [:map [:display-name [:string {:min 1 :max 50}]]]}
    :responses  {201 {:description "Created" :body #'Thing}}
    :handler    identity}
   {:path       "/things"
    :method     :get
    :name       :things/list
    :summary    "List things"
    :tags       ["Things"]
    :auth       :user
    :parameters {:query [:map [:q {:optional true} :string]]}
    :responses  {200 {:description "Things" :body [:vector #'Thing]}}
    :handler    identity}
   {:path             "/hidden"
    :method           :get
    :name             :hidden
    :auth             :public
    :openapi/exclude? true
    :responses        {200 {:description "OK"}}
    :handler          identity}])

(def doc
  (openapi/generate routes {:title       "Test API"
                            :version     "1.0.0"
                            :servers     [{:url "http://localhost:8080"}]
                            :cookie-name "__Host-session"}))

(defn- parse-messages
  [document]
  (let [options (doto (ParseOptions.) (.setResolve true))
        result  (.readContents (OpenAPIParser.) (web/encode-json-plain document) nil options)]
    (vec (.getMessages result))))

(deftest generate-test
  (testing "the document is valid OpenAPI 3.1"
    (is (= "3.1.0" (:openapi doc)))
    (is (= [] (parse-messages doc)))
    (is (seq (parse-messages (dissoc doc :info))) "the parser does report problems"))

  (testing "paths, parameters and named schemas use wire (camelCase) names"
    (let [op (get-in doc [:paths "/things/{thingId}" "get"])]
      (is (= "thingsGet" (:operationId op)))
      (is (= [{:name "thingId" :in "path" :required true :schema {:type "string" :format "uuid"}}
              {:name     "pageSize"
               :in       "query"
               :required false
               :schema   {:type "integer" :minimum 1 :maximum 100}}]
             (:parameters op)))
      (is (= {:$ref "#/components/schemas/Thing"}
             (get-in op [:responses "200" :content "application/json" :schema]))))
    (let [thing (get-in doc [:components :schemas "Thing"])]
      (is (= #{"id" "displayName" "count" "createdAt" "kind" "parentId"} (set (keys (:properties thing)))))
      (is (= ["id" "displayName" "count" "createdAt" "kind"] (:required thing)))
      (is (= {:type "string" :enum ["big" "small"]} (get-in thing [:properties "kind"])))
      (is (= {:type "string" :minLength 1 :maxLength 50} (get-in thing [:properties "displayName"])))
      (is (= {:type "string" :format "date-time"} (get-in thing [:properties "createdAt"])))))

  (testing "auth requirements become security and standard error responses"
    (let [get-op    (get-in doc [:paths "/things/{thingId}" "get"])
          create-op (get-in doc [:paths "/things" "post"])]
      (is (= [{"bearerAuth" []} {"cookieAuth" []}] (:security get-op)))
      (is (= #{"200" "400" "401" "404"} (set (keys (:responses get-op)))))
      (is (= #{"201" "400" "401" "403"} (set (keys (:responses create-op)))))
      (is (contains? (get-in get-op [:responses "404" :content]) "application/problem+json"))))

  (testing "a route with only query parameters"
    (is (= [{:name "q" :in "query" :required false :schema {:type "string"}}]
           (get-in doc [:paths "/things" "get" :parameters]))))

  (testing "excluded routes are left out"
    (is (nil? (get-in doc [:paths "/hidden"])))))

(deftest name-collision-test
  (let [other (intern (create-ns 'other.schemas) 'Thing [:map [:x :string]])]
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"both named Thing"
                          (openapi/generate (conj routes (assoc (first routes)
                                                                :path "/other" :name :other
                                                                :responses {200 {:description "x" :body other}}))
                                            {:title "x" :version "1"})))))

(deftest docs-html-test
  (let [html (openapi/docs-html {:title "<API>" :spec-url "/openapi.json"})]
    (is (re-find #"integrity=\"sha384-" html))
    (is (re-find #"&lt;API&gt;" html))
    (is (re-find #"apiDescriptionUrl=\"/openapi.json\"" html))))
