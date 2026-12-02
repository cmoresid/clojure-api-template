(ns com.example.rest-api.api.admin
  "Admin-only endpoints: an example of role-based access."
  (:require [com.example.rest-api.schemas :as schemas :refer [User]]
            [com.example.user.interface :as user]
            [com.example.web.interface :as web]))

(def UserPage
  [:map
   [:items [:vector #'User]]
   [:next-cursor (web/describe [:maybe :uuid] "Pass as `after` to get the next page; null on the last page.")]])

(defn- list-users
  [{:keys [deps parameters]}]
  (let [{:keys [limit after]} (:query parameters)]
    {:status 200
     :body   (user/list-users (:db deps) {:limit (or limit schemas/default-limit) :after after})}))

(def routes
  [{:path       "/api/admin/users"
    :method     :get
    :name       :admin/list-users
    :summary    "List all users"
    :tags       ["Admin"]
    :auth       {:roles #{:admin}}
    :parameters {:query [:map
                         [:limit {:optional true} schemas/Limit]
                         [:after {:optional true} :uuid]]}
    :responses  {200 {:description "A page of users" :body #'UserPage}}
    :handler    list-users}])
