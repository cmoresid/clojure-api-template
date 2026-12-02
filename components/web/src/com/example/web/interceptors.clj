(ns com.example.web.interceptors
  "The global interceptors every request passes through, outermost first:

    request-log -> security-headers -> json-response -> error-handler -> not-found
    -> query-params -> origin-check -> json-body -> inject-deps -> (app interceptors) -> router"
  (:require [clojure.string :as str]
            [com.example.web.errors :as errors]
            [com.example.web.json :as json]
            [io.pedestal.interceptor :refer [interceptor]]
            [io.pedestal.log :as log])
  (:import (java.io InputStream)))

;; ---------------------------------------------------------------------------
;; Logging

(def ^:private safe-request-id #"[A-Za-z0-9._-]{1,64}")

(def request-log
  "Gives each request an id (reusing a safe incoming X-Request-Id), echoes it in
  the response, and logs method, path, status and duration. Query strings are
  not logged, as they can contain secrets."
  (interceptor
   {:name  ::request-log
    :enter (fn [context]
             (let [incoming   (get-in context [:request :headers "x-request-id"])
                   request-id (if (and incoming (re-matches safe-request-id incoming))
                                incoming
                                (str (random-uuid)))]
               (-> context
                   (assoc ::started (System/nanoTime))
                   (assoc-in [:request :request-id] request-id))))
    :leave (fn [context]
             (let [{:keys [request-method uri request-id]} (:request context)
                   status (get-in context [:response :status])]
               (log/info :method request-method
                         :uri uri
                         :status status
                         :ms (quot (- (System/nanoTime) (::started context)) 1000000)
                         :request-id request-id)
               (assoc-in context [:response :headers "X-Request-Id"] request-id)))}))

;; ---------------------------------------------------------------------------
;; Security headers

(def default-security-headers
  "Sent on every response unless the route set its own value."
  {"Strict-Transport-Security"    "max-age=31536000; includeSubDomains"
   "X-Content-Type-Options"       "nosniff"
   "X-Frame-Options"              "DENY"
   "Referrer-Policy"              "no-referrer"
   "Content-Security-Policy"      "default-src 'none'; frame-ancestors 'none'"
   "Cross-Origin-Opener-Policy"   "same-origin"
   "Cross-Origin-Resource-Policy" "same-origin"
   "Cache-Control"                "no-store"})

(def security-headers
  (interceptor
   {:name  ::security-headers
    :leave (fn [context]
             (update-in context [:response :headers] #(merge default-security-headers %)))}))

;; ---------------------------------------------------------------------------
;; JSON

(def json-response
  "Encodes collection bodies as JSON (camelCase keys). String bodies pass through."
  (interceptor
   {:name  ::json-response
    :leave (fn [context]
             (let [body (get-in context [:response :body])]
               (if (coll? body)
                 (-> context
                     (assoc-in [:response :body] (json/encode body))
                     (update-in [:response :headers] #(merge {"Content-Type" "application/json"} %)))
                 context)))}))

(defn- content-length
  [request]
  (some-> (get-in request [:headers "content-length"]) parse-long))

(defn- read-bounded
  "Reads at most max-bytes from the stream; nil if the body is larger."
  [^InputStream in max-bytes]
  (let [bytes (.readNBytes in (int (inc max-bytes)))]
    (when (<= (alength bytes) max-bytes)
      bytes)))

(defn- too-large
  [max-bytes]
  (ex-info (str "The request body must be at most " max-bytes " bytes.")
           {:type :error/payload-too-large :code :payload-too-large}))

(defn json-body
  "Parses an application/json request body into :json-body (kebab-case keys).
  Bodies over `max-bytes` get a 413 and malformed JSON a 400."
  [max-bytes]
  (interceptor
   {:name  ::json-body
    :enter (fn [context]
             (let [{:keys [body content-type] :as request} (:request context)]
               (if (and body content-type
                        (str/starts-with? (str/lower-case content-type) "application/json"))
                 (do
                   (when (some-> (content-length request) (> max-bytes))
                     (throw (too-large max-bytes)))
                   (let [bytes (or (read-bounded body max-bytes) (throw (too-large max-bytes)))]
                     (if (zero? (alength ^bytes bytes))
                       context
                       (let [parsed (try
                                      (json/decode bytes)
                                      (catch Exception _
                                        (throw (ex-info "The request body is not valid JSON."
                                                        {:type :error/bad-request :code :malformed-json}))))]
                         (assoc-in context [:request :json-body] parsed)))))
                 context)))}))

;; ---------------------------------------------------------------------------
;; Routing helpers

(def not-found
  "Responds 404 when no route matched."
  (interceptor
   {:name  ::not-found
    :leave (fn [context]
             (if (:response context)
               context
               (assoc context :response
                      (errors/problem-response 404 {:detail "No such endpoint."
                                                    :code   :no-such-endpoint}))))}))

(defn inject-deps
  "Makes `deps` (the app's components: db, clock, ...) available to handlers as
  (:deps request)."
  [deps]
  (interceptor
   {:name  ::inject-deps
    :enter (fn [context]
             (assoc-in context [:request :deps] deps))}))

;; ---------------------------------------------------------------------------
;; CSRF and CORS

(def ^:private safe-methods #{:get :head :options})

(defn- bearer-request?
  [request]
  (some-> (get-in request [:headers "authorization"]) str/lower-case (str/starts-with? "bearer ")))

(defn cross-site-request?
  "True if an unsafe, cookie-capable request came from a page we don't trust.
  Requests with a Bearer token are exempt (browsers never attach those on their
  own). Requests with neither Origin nor Sec-Fetch-Site come from non-browser
  clients, which can't carry a victim's cookies, so they're allowed."
  [request allowed-origins]
  (let [origin     (get-in request [:headers "origin"])
        fetch-site (get-in request [:headers "sec-fetch-site"])]
    (boolean
     (and (not (safe-methods (:request-method request)))
          (not (bearer-request? request))
          (cond
            origin (not (contains? allowed-origins origin))
            fetch-site (not (#{"same-origin" "none"} fetch-site))
            :else false)))))

(defn origin-check
  "Rejects cross-site unsafe requests (CSRF defence in depth, on top of
  SameSite cookies). `allowed-origins` is a set like #{\"https://app.example.com\"}."
  [allowed-origins]
  (interceptor
   {:name  ::origin-check
    :enter (fn [context]
             (if (cross-site-request? (:request context) allowed-origins)
               (throw (ex-info "Cross-site requests are not allowed."
                               {:type :error/forbidden :code :cross-site-request}))
               context))}))

(def ^:private cors-preflight-headers
  {"Access-Control-Allow-Methods" "GET, POST, PUT, PATCH, DELETE"
   "Access-Control-Allow-Headers" "Authorization, Content-Type, X-Request-Id"
   "Access-Control-Max-Age"       "600"})

(defn- cors-headers
  [origin]
  {"Access-Control-Allow-Origin"      origin
   "Access-Control-Allow-Credentials" "true"
   "Access-Control-Expose-Headers"    "Location, Retry-After, X-Request-Id"})

(defn cors
  "Lets pages on `allowed-origins` (a set) read responses, with credentials,
  and answers their preflight requests. Requests from other origins get no
  CORS headers (so browsers won't expose responses to them); unsafe ones are
  refused by `origin-check`. Returns nil when there are no allowed origins."
  [allowed-origins]
  (when (seq allowed-origins)
    (interceptor
     {:name  ::cors
      :enter (fn [context]
               (let [{:keys [request-method headers]} (:request context)
                     origin (get headers "origin")]
                 (if (and (= :options request-method)
                          (contains? allowed-origins origin)
                          (get headers "access-control-request-method"))
                   (assoc context :response {:status 204 :headers cors-preflight-headers})
                   context)))
      :leave (fn [context]
               (let [origin (get-in context [:request :headers "origin"])]
                 (cond-> (assoc-in context [:response :headers "Vary"] "Origin")
                   (contains? allowed-origins origin)
                   (update-in [:response :headers] merge (cors-headers origin)))))})))

;; ---------------------------------------------------------------------------
;; Request helpers

(defn client-ip
  "The client's IP address. With `trust-proxy?`, the address the (single, trusted)
  reverse proxy put last in X-Forwarded-For."
  [request trust-proxy?]
  (or (when trust-proxy?
        (some-> (get-in request [:headers "x-forwarded-for"])
                (str/split #",")
                last
                str/trim
                not-empty))
      (:remote-addr request)))

(defn cookie
  "The value of the cookie named `cookie-name` in the request, or nil."
  [request cookie-name]
  (some (fn [pair]
          (let [[k v] (str/split (str/trim pair) #"=" 2)]
            (when (= k cookie-name) v)))
        (some-> (get-in request [:headers "cookie"]) (str/split #";"))))

(defn set-cookie-header
  "A Set-Cookie header value. Always HttpOnly and SameSite=Lax."
  [{:keys [name value max-age-seconds secure?]}]
  (str name "=" value
       "; Path=/"
       "; Max-Age=" max-age-seconds
       "; HttpOnly"
       "; SameSite=Lax"
       (when secure? "; Secure")))
