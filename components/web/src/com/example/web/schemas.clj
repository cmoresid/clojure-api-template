(ns com.example.web.schemas
  "Shared building blocks for wire schemas (Malli). Most constraints need no
  helper: [:string {:min 1 :max 200}] and [:int {:min 1 :max 100}] validate
  *and* show up in the OpenAPI docs."
  (:require [malli.util :as mu])
  (:import (java.time Instant)))

(def Problem
  "An RFC 9457 problem. `code` is a stable machine-readable error code and
  `errors` maps field names to messages."
  [:map {:description "An error (RFC 9457 problem details)."}
   [:type :string]
   [:title :string]
   [:status :int]
   [:detail {:optional true} :string]
   [:code {:optional true} :string]
   [:errors {:optional true} [:map-of :string :string]]])

(def Email
  "An email address (a light syntax check; proof of ownership comes from verification)."
  [:re {:error/message "should be a valid email address"
        :json-schema   {:type "string" :format "email" :maxLength 254}}
   #"^(?=.{1,254}$)[^\s@]+@[^\s@]+\.[^\s@]+$"])

(defn- parse-instant
  [x]
  (if (string? x)
    (try
      (Instant/parse x)
      (catch Exception _
        x))
    x))

(def Timestamp
  "A java.time.Instant; an RFC 3339 date-time string on the wire."
  [:fn {:error/message "should be an RFC 3339 date-time"
        :json-schema   {:type "string" :format "date-time"}
        :decode/json   parse-instant
        :decode/string parse-instant}
   #(instance? Instant %)])

(defn describe
  "Adds a description to `schema` for the docs."
  [schema description]
  (mu/update-properties schema assoc :description description))
