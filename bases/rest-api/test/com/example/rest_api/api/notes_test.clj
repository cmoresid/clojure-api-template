(ns com.example.rest-api.api.notes-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [com.example.rest-api.test-system :as ts :refer [request!]]))

(use-fixtures :once ts/with-system)
(use-fixtures :each ts/reset-state)

(deftest requires-sign-in-test
  (let [{:keys [status headers body]} (request! :get "/api/notes")]
    (is (= 401 status))
    (is (= "application/problem+json" (get headers "Content-Type")))
    (is (= "unauthenticated" (:code body)))))

(deftest crud-test
  (let [token   (ts/sign-in! "ada@example.com")
        created (request! :post "/api/notes" {:token token :body {:title "First" :body "Hello"}})
        id      (get-in created [:body :id])
        path    (str "/api/notes/" id)]
    (testing "create"
      (is (= 201 (:status created)))
      (is (= path (get-in created [:headers "Location"])))
      (is (= #{:id :title :body :created-at :updated-at} (set (keys (:body created))))))

    (testing "read"
      (is (= (:body created) (:body (request! :get path {:token token})))))

    (testing "update"
      (let [{:keys [status body]} (request! :patch path {:token token :body {:title "Renamed"}})]
        (is (= 200 status))
        (is (= ["Renamed" "Hello"] [(:title body) (:body body)]))))

    (testing "delete"
      (is (= 204 (:status (request! :delete path {:token token}))))
      (is (= 404 (:status (request! :get path {:token token})))))))

(deftest ownership-test
  (let [ada  (ts/sign-in! "ada@example.com")
        bob  (ts/sign-in! "bob@example.com")
        path (str "/api/notes/" (get-in (request! :post "/api/notes" {:token ada :body {:title "Ada's"}}) [:body :id]))]
    (testing "other users' notes look like they don't exist"
      (is (= 404 (:status (request! :get path {:token bob}))))
      (is (= 404 (:status (request! :patch path {:token bob :body {:title "Mine now"}}))))
      (is (= 404 (:status (request! :delete path {:token bob}))))
      (is (= [] (get-in (request! :get "/api/notes" {:token bob}) [:body :items]))))
    (is (= "Ada's" (get-in (request! :get path {:token ada}) [:body :title])))))

(deftest pagination-test
  (let [token (ts/sign-in! "ada@example.com")]
    (doseq [i (range 3)]
      (request! :post "/api/notes" {:token token :body {:title (str "note " i)}}))
    (let [page-1 (:body (request! :get "/api/notes?limit=2" {:token token}))
          page-2 (:body (request! :get (str "/api/notes?limit=2&before=" (:next-cursor page-1)) {:token token}))]
      (is (= ["note 2" "note 1"] (map :title (:items page-1))))
      (is (= ["note 0"] (map :title (:items page-2))))
      (is (nil? (:next-cursor page-2))))
    (testing "query parameters are validated"
      (is (= {:limit "should be at most 100"}
             (get-in (request! :get "/api/notes?limit=500" {:token token}) [:body :errors]))))))

(deftest validation-test
  (let [token (ts/sign-in! "ada@example.com")]
    (is (= {:title "is required"} (get-in (request! :post "/api/notes" {:token token :body {}}) [:body :errors])))
    (is (= {:id "should be a uuid"} (get-in (request! :get "/api/notes/123" {:token token}) [:body :errors])))))
