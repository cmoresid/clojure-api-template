(ns com.example.web.routes
  "Turns route data into a Pedestal router. A route looks like:

    {:path       \"/api/notes/:id\"
     :method     :get
     :name       :notes/get
     :summary    \"Get a note\"
     :tags       [\"Notes\"]
     :auth       :user
     :parameters {:path [:map [:id :uuid]]}
     :responses  {200 {:description \"The note\" :body #'Note}}
     :handler    get-note}

  Schemas are Malli. Refer to a named schema through its var (#'Note) and the
  docs show it as a reusable component.

  Each route's interceptor chain is: authorize -> coerce request -> coerce
  response -> handler. Handlers are plain functions of the request and return
  a response map; failures are thrown as ex-info (see com.example.web.errors)."
  (:require [com.example.web.coercion :as coercion]
            [io.pedestal.http.route :as route]
            [io.pedestal.http.route.definition.table :as table]
            [io.pedestal.interceptor :refer [interceptor]]))

(defn- authorizer
  [route authorize]
  (when authorize
    (interceptor
     {:name  ::authorize
      :enter (fn [context]
               (authorize (:auth route) (:request context))
               context)})))

(defn- handler-interceptor
  [{:keys [name handler]}]
  (interceptor
   {:name  name
    :enter (fn [context]
             (assoc context :response (handler (:request context))))}))

(defn- route->table-row
  [route {:keys [authorize]}]
  (let [interceptors (->> [(authorizer route authorize)
                           (coercion/request-coercer route)
                           (coercion/response-coercer route)
                           (handler-interceptor route)]
                          (remove nil?)
                          vec)]
    [(:path route) (:method route) interceptors :route-name (:name route)]))

(defn router-interceptors
  "The routing interceptors for `routes`. `opts`:
   :authorize (fn [auth-requirement request]) - throws if the request may not
              use a route with that :auth value."
  [routes opts]
  [(route/router (route/expand-routes (table/table-routes (mapv #(route->table-row % opts) routes)))
                 :sawtooth)
   route/path-params-decoder])
