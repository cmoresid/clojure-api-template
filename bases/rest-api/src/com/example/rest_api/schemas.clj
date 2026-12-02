(ns com.example.rest-api.schemas
  "Wire schemas (Malli) shared by several route modules. Field names are
  kebab-case here and camelCase on the wire. Refer to them through their var
  (#'User) so the docs show them as one shared component."
  (:require [com.example.web.interface :as web]))

(def User
  [:map {:description "A user account."}
   [:id :uuid]
   [:email :string]
   [:role [:enum :user :admin]]
   [:email-verified-at [:maybe web/Timestamp]]
   [:created-at web/Timestamp]])

(def Message
  [:map [:message :string]])

(def Password
  [:string {:min         1
            :max         1024
            :description "At least 15 characters (checked by the password policy, which also rejects common passwords)."}])

(def Limit
  [:int {:min 1 :max 100 :description "Page size (default 20)."}])

(def default-limit 20)
