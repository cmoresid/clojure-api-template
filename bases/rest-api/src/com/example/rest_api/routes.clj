(ns com.example.rest-api.routes
  "Every route in the API. Add a new module's routes to `api-routes`."
  (:require [com.example.rest-api.api.admin :as admin]
            [com.example.rest-api.api.auth :as auth]
            [com.example.rest-api.api.docs :as docs]
            [com.example.rest-api.api.health :as health]
            [com.example.rest-api.api.notes :as notes]))

(def api-routes
  (vec (concat health/routes
               auth/routes
               notes/routes
               admin/routes)))

(defn routes
  "All routes, including the docs when they're enabled."
  [{:keys [docs-enabled? public-url]} cookie-name]
  (cond-> api-routes
    docs-enabled? (into (docs/routes api-routes {:public-url public-url :cookie-name cookie-name}))))
