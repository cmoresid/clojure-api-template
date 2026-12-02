(ns com.example.rest-api.http
  "Assembles the HTTP server: the interceptor chain and the routes."
  (:require [clojure.string :as str]
            [com.example.auth.interface :as auth]
            [com.example.rest-api.routes :as routes]
            [com.example.rest-api.session :as session]
            [com.example.web.interface :as web]))

(defn- origin
  "https://example.com/some/path -> https://example.com"
  [url]
  (let [uri (java.net.URI. url)]
    (str (.getScheme uri) "://" (.getAuthority uri))))

(defn- parse-origins
  [s]
  (->> (str/split (or s "") #",")
       (map str/trim)
       (remove str/blank?)
       (map origin)))

(defn- authorize
  [requirement request]
  (auth/authorize requirement (:identity request)))

(defn create-connector
  "The Jetty connector for the API. `deps` holds the running components."
  [{:keys [host port db clock email auth-config http-config]}]
  (let [handler-deps    {:db db :clock clock :email email :auth-config auth-config :http-config http-config}
        api-origin      (origin (:public-url http-config))
        browser-origins (set (cons (origin (:app-url auth-config)) (parse-origins (:allowed-origins http-config))))
        all-routes      (routes/routes http-config (get-in auth-config [:cookie :name]))]
    (web/create-connector
     {:host         host
      :port         port
      :interceptors (concat (remove nil? [web/request-log
                                          web/security-headers
                                          (web/cors (disj browser-origins api-origin))
                                          web/json-response
                                          web/error-handler
                                          web/not-found
                                          web/query-params
                                          (web/origin-check (conj browser-origins api-origin))
                                          (web/json-body (:max-body-bytes http-config))
                                          (web/inject-deps handler-deps)
                                          session/authenticate])
                            (web/router-interceptors all-routes {:authorize authorize}))})))
