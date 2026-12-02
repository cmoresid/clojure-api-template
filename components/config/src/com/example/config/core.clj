(ns com.example.config.core
  (:require [aero.core :as aero]
            [clojure.java.io :as io]
            [integrant.core :as ig]))

(defmethod aero/reader 'ig/ref
  [_opts _tag value]
  (ig/ref value))

(def ^:private profiles #{:dev :test :prod})

(defn read-config
  [resource profile]
  (when-not (profiles profile)
    (throw (ex-info (str "Unknown profile " profile) {:profile profile :allowed profiles})))
  (let [url (or (io/resource resource)
                (throw (ex-info (str "Config not found on the classpath: " resource)
                                {:resource resource})))]
    (aero/read-config url {:profile profile})))

(defn profile-from-env
  []
  (keyword (or (System/getenv "APP_ENV") "dev")))
