(ns com.example.rest-api.api.health
  (:require [com.example.database.interface :as database]
            [com.example.web.interface :as web]))

(def Health
  [:map [:status [:enum :ok]]])

(defn- live
  [_request]
  {:status 200 :body {:status :ok}})

(defn- ready
  [{:keys [deps]}]
  (if (database/healthy? (:db deps))
    {:status 200 :body {:status :ok}}
    (throw (ex-info "The database is unavailable." {:type :error/service-unavailable :code :database-unavailable}))))

(def routes
  [{:path      "/health"
    :method    :get
    :name      :health/live
    :summary   "Liveness: the process is up"
    :tags      ["Health"]
    :auth      :public
    :responses {200 {:description "Up" :body #'Health}}
    :handler   live}
   {:path      "/health/ready"
    :method    :get
    :name      :health/ready
    :summary   "Readiness: the database is reachable"
    :tags      ["Health"]
    :auth      :public
    :responses {200 {:description "Ready" :body #'Health}
                503 {:description "Not ready" :body web/Problem}}
    :handler   ready}])
