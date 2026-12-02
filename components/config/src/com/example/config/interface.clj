(ns com.example.config.interface
  "Reads the application's aero configuration."
  (:require [com.example.config.core :as core]))

(defn read-config
  "Reads the aero config at `resource` (a classpath path) for `profile`
  (:dev, :test or :prod). Supports aero's tags plus `#ig/ref` for Integrant."
  [resource profile]
  (core/read-config resource profile))

(defn profile-from-env
  "Returns the profile keyword named by the APP_ENV environment variable, or :dev."
  []
  (core/profile-from-env))
