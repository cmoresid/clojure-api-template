(ns com.example.openapi.interface
  "OpenAPI 3.1 documentation generated from route data, plus the docs UI."
  (:require [com.example.openapi.core :as core]
            [com.example.openapi.docs-page :as docs-page]))

(defn generate
  "Returns the OpenAPI document (data) for `routes`. Routes with
  :openapi/exclude? are left out. `info`: :title, :version, :description,
  :servers [{:url ...}], :cookie-name (the session cookie, for the security scheme)."
  [routes info]
  (core/generate routes info))

(defn docs-html
  "The Stoplight Elements page. `opts`: :title, :spec-url."
  [opts]
  (docs-page/html opts))

(def docs-content-security-policy
  "The CSP header value the docs page needs."
  docs-page/content-security-policy)
