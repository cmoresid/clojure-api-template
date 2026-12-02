(ns com.example.web.coercion
  "Validates and coerces requests against a route's :parameters, and strips and
  validates responses against its :responses. Decoders and validators are
  compiled once per route, when the router is built."
  (:require [camel-snake-kebab.core :as csk]
            [clojure.string :as str]
            [com.example.web.json :as json]
            [io.pedestal.interceptor :refer [interceptor]]
            [io.pedestal.log :as log]
            [malli.core :as m]
            [malli.error :as me]
            [malli.transform :as mt]
            [malli.util :as mu]))

;; ---------------------------------------------------------------------------
;; Human-readable errors. Malli's messages describe what was expected and never
;; echo the submitted value (it could be a password).

(def ^:private error-messages
  (assoc me/default-errors
         ::m/missing-key {:error/message "is required"}
         ::m/extra-key {:error/message "is not allowed"}
         :enum {:error/fn (fn [{:keys [schema]} _]
                            (str "should be one of: " (str/join ", " (map name (m/children schema)))))}))

(defn- path->field
  [path]
  (str/join "." (map #(if (keyword? %) (json/wire-key %) (str %)) path)))

(defn- flatten-errors
  "Turns humanized errors ({:a {:b [\"msg\"]}, :items [nil {:c [\"msg\"]}]}) into
  [path message] pairs."
  [errors path]
  (cond
    (map? errors) (mapcat (fn [[k v]]
                            (flatten-errors v (if (= :malli/error k) path (conj path k))))
                          errors)
    (every? string? errors) [[path (first errors)]]
    (sequential? errors) (mapcat (fn [i e] (when e (flatten-errors e (conj path i))))
                                 (range) errors)
    :else [[path "is invalid"]]))

(defn humanize
  "Turns a Malli explanation into {\"field.path\" \"message\"}. `location` names
  the field when the whole value is wrong (e.g. \"body\")."
  [explanation location]
  (into (sorted-map)
        (map (fn [[path message]]
               [(if (seq path) (path->field path) location) message]))
        (flatten-errors (me/humanize explanation {:errors error-messages}) [])))

(defn- validation-error
  [errors]
  (ex-info "The request is invalid." {:type   :error/validation
                                      :code   :validation-failed
                                      :errors errors}))

;; ---------------------------------------------------------------------------
;; Requests

(defn- coercer
  "A function that decodes a value with `transformer`, then validates it,
  throwing a 400 with field errors."
  [schema transformer location]
  (let [decode  (m/decoder schema transformer)
        explain (m/explainer schema)]
    (fn [value]
      (let [decoded (decode value)]
        (when-let [explanation (explain decoded)]
          (throw (validation-error (humanize explanation location))))
        decoded))))

(def ^:private query-transformer
  ;; Unknown query parameters are ignored.
  (mt/transformer mt/strip-extra-keys-transformer mt/string-transformer))

(defn- strict
  "Closes every map in `schema` (also through var references), so unknown body
  keys are rejected rather than silently ignored."
  [schema]
  (mu/closed-schema schema {::m/walk-refs true ::m/walk-schema-refs true}))

(defn- request-coercers
  [{:keys [path query body]}]
  (cond-> {}
    path (assoc :path (coercer path mt/string-transformer "path"))
    query (assoc :query (coercer query query-transformer "query"))
    body (assoc :body (coercer (strict body) mt/json-transformer "body"))))

(defn- kebab-keys
  [m]
  (update-keys (or m {}) csk/->kebab-case-keyword))

(defn- json-request?
  [request]
  (some-> (:content-type request) str/lower-case (str/starts-with? "application/json")))

(defn- coerce-body
  [request coerce]
  (cond
    (contains? request :json-body)
    (coerce (:json-body request))

    (and (:content-type request) (not (json-request? request)))
    (throw (ex-info "Send the request body as application/json."
                    {:type :error/unsupported-media-type :code :unsupported-media-type}))

    :else
    (throw (validation-error {"body" "is required"}))))

(defn- coerce-request
  [request {:keys [path query body]}]
  (assoc request :parameters
         (cond-> {}
           path (assoc :path (path (kebab-keys (:path-params request))))
           query (assoc :query (query (kebab-keys (:query-params request))))
           body (assoc :body (coerce-body request body)))))

(defn request-coercer
  "An interceptor that puts the coerced :parameters {:path :query :body} on the
  request, or nil if the route has no :parameters. Path and body must match
  exactly; unknown query parameters are ignored."
  [{:keys [parameters]}]
  (when (seq parameters)
    (let [coercers (request-coercers parameters)]
      (interceptor
       {:name  ::coerce-request
        :enter (fn [context]
                 (update context :request coerce-request coercers))}))))

;; ---------------------------------------------------------------------------
;; Responses

(defn- response-checkers
  "status -> {:strip :explain} for statuses with a body schema, nil otherwise."
  [responses]
  (into {}
        (map (fn [[status {:keys [body]}]]
               [status (when body
                         {:strip   (m/decoder body mt/strip-extra-keys-transformer)
                          :explain (m/explainer body)})]))
        responses))

(defn- coerce-response
  [response checkers route-name]
  (let [{:keys [status body]} response]
    (when-not (contains? checkers status)
      (throw (ex-info (str "Response status " status " is not documented for " route-name)
                      {:route route-name :status status})))
    (if-let [{:keys [strip explain]} (get checkers status)]
      (let [stripped (strip body)]
        (when-let [explanation (explain stripped)]
          (log/error :msg "Response does not match its schema"
                     :route route-name
                     :errors (humanize explanation "body"))
          (throw (ex-info "Response does not match its schema" {:route route-name})))
        (assoc response :body stripped))
      response)))

(defn response-coercer
  "An interceptor that strips keys the response schema doesn't declare (so
  internal fields can't leak) and validates the rest. An undocumented status
  is a bug: 500."
  [{:keys [responses name]}]
  (let [checkers (response-checkers responses)]
    (interceptor
     {:name  ::coerce-response
      :leave (fn [context]
               (update context :response coerce-response checkers name))})))
