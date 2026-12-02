(ns com.example.web.interface
  "HTTP plumbing: route data -> Pedestal routes, request/response coercion with
  Malli, problem+json errors, JSON, security headers, CSRF checks and cookies.
  Knows nothing about the app's domain."
  (:refer-clojure :exclude [error-handler])
  (:require [com.example.web.errors :as errors]
            [com.example.web.interceptors :as interceptors]
            [com.example.web.json :as json]
            [com.example.web.routes :as routes]
            [com.example.web.schemas :as schemas]
            [com.example.web.server :as server]
            [io.pedestal.http.route :as route]))

;; --- Server ----------------------------------------------------------------

(defn create-connector
  "Creates an (unstarted) Jetty connector. `opts`: :host, :port, :interceptors
  (the full chain, ending with `router-interceptors`), :stop-timeout-ms."
  [opts]
  (server/create-connector opts))

(defn start!
  "Starts the connector; returns it."
  [connector]
  (server/start! connector))

(defn stop!
  "Stops the connector."
  [connector]
  (server/stop! connector))

(defn response-for
  "Runs a request through the connector's interceptors without a network (for
  tests). Header names must be lowercase strings or keywords. `opts`: :headers, :body."
  ([connector method url]
   (server/response-for connector method url {}))
  ([connector method url opts]
   (server/response-for connector method url opts)))

;; --- Routing ---------------------------------------------------------------

(defn router-interceptors
  "The routing interceptors for a vector of route maps (see com.example.web.routes).
  `opts`: :authorize (fn [auth-requirement request]), which throws to deny."
  [routes opts]
  (routes/router-interceptors routes opts))

;; --- Global interceptors (see com.example.web.interceptors for the order) --

(def request-log interceptors/request-log)
(def security-headers interceptors/security-headers)
(def json-response interceptors/json-response)
(def error-handler errors/error-handler)
(def not-found interceptors/not-found)
(def query-params route/query-params)

(defn json-body
  "Parses JSON request bodies up to `max-bytes`."
  [max-bytes]
  (interceptors/json-body max-bytes))

(defn inject-deps
  "Puts `deps` on every request as :deps."
  [deps]
  (interceptors/inject-deps deps))

(defn origin-check
  "Rejects cross-site unsafe requests not from `allowed-origins` (a set)."
  [allowed-origins]
  (interceptors/origin-check allowed-origins))

(defn cors
  "CORS for `allowed-origins`, or nil when empty."
  [allowed-origins]
  (interceptors/cors allowed-origins))

;; --- Errors ----------------------------------------------------------------

(defn problem-response
  "A problem+json response map. `opts`: :detail, :code, :errors, :headers."
  [status opts]
  (errors/problem-response status opts))

(def error-statuses
  "Error :type keyword -> HTTP status."
  errors/statuses)

;; --- Requests, cookies and JSON --------------------------------------------

(defn client-ip
  "The client's IP, honouring X-Forwarded-For only when `trust-proxy?`."
  [request trust-proxy?]
  (interceptors/client-ip request trust-proxy?))

(defn cookie
  "The value of a request cookie, or nil."
  [request cookie-name]
  (interceptors/cookie request cookie-name))

(defn set-cookie-header
  "A Set-Cookie header value (HttpOnly, SameSite=Lax). Keys: :name, :value,
  :max-age-seconds, :secure?."
  [opts]
  (interceptors/set-cookie-header opts))

(defn encode-json
  "Encodes data as JSON with camelCase keys."
  [value]
  (json/encode value))

(defn encode-json-plain
  "Encodes data as JSON with keys unchanged."
  [value]
  (json/encode-plain value))

(defn decode-json
  "Decodes JSON into data with kebab-case keyword keys."
  [input]
  (json/decode input))

(defn wire-key
  "The camelCase wire name of a kebab-case key."
  [k]
  (json/wire-key k))

;; --- Schemas (Malli) -----------------------------------------------------

(def Problem
  "The problem+json error body. A var, so the docs show it as one shared component."
  #'schemas/Problem)

(def Email
  "An email address."
  schemas/Email)

(def Timestamp
  "A java.time.Instant (an RFC 3339 string on the wire)."
  schemas/Timestamp)

(defn describe
  "Adds a description to a schema for the docs."
  [schema description]
  (schemas/describe schema description))
