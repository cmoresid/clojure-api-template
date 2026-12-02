(ns com.example.web.json
  "JSON on the wire is camelCase; inside the app keys are kebab-case keywords."
  (:require [camel-snake-kebab.core :as csk]
            [jsonista.core :as json]))

(defn- encode-key
  [k]
  (if (keyword? k)
    (csk/->camelCaseString k)
    (str k)))

(def ^:private wire-mapper
  (json/object-mapper {:encode-key-fn encode-key
                       :decode-key-fn csk/->kebab-case-keyword}))

(def ^:private plain-mapper
  (json/object-mapper {}))

(defn encode
  "Encodes `value` as a JSON string with camelCase keys."
  [value]
  (json/write-value-as-string value wire-mapper))

(defn encode-plain
  "Encodes `value` as JSON, keeping keys exactly as they are (e.g. an OpenAPI document)."
  [value]
  (json/write-value-as-string value plain-mapper))

(defn decode
  "Decodes JSON (a string, bytes or stream) into data with kebab-case keyword keys."
  [input]
  (json/read-value input wire-mapper))

(defn wire-key
  "The wire (camelCase) name of a Clojure key."
  [k]
  (encode-key k))
