(ns com.example.rest-api.api.docs
  "Serves the OpenAPI document and the docs UI. Both are built once, from the
  same route data that drives routing and validation."
  (:require [com.example.openapi.interface :as openapi]
            [com.example.web.interface :as web]))

(def ^:private info
  {:title       "Example API"
   :version     "0.1.0"
   :description "A Clojure API template: Pedestal, Integrant, Malli, next.jdbc and Polylith."})

(defn routes
  "The docs routes for `api-routes`."
  [api-routes {:keys [public-url cookie-name]}]
  (let [spec (web/encode-json-plain (openapi/generate api-routes (assoc info
                                                                        :servers [{:url public-url}]
                                                                        :cookie-name cookie-name)))
        html (openapi/docs-html {:title (:title info) :spec-url "/openapi.json"})]
    [{:path             "/openapi.json"
      :method           :get
      :name             :docs/openapi
      :auth             :public
      :openapi/exclude? true
      :responses        {200 {:description "The OpenAPI document"}}
      :handler          (fn [_]
                          {:status 200 :headers {"Content-Type" "application/json"} :body spec})}
     {:path             "/docs"
      :method           :get
      :name             :docs/ui
      :auth             :public
      :openapi/exclude? true
      :responses        {200 {:description "The API docs"}}
      :handler          (fn [_]
                          {:status  200
                           :headers {"Content-Type"            "text/html; charset=utf-8"
                                     "Content-Security-Policy" openapi/docs-content-security-policy}
                           :body    html})}]))
