(ns com.example.openapi.core
  "Builds an OpenAPI 3.1 document from route data (see com.example.web.routes).
  Malli schemas become JSON Schema (2020-12, which OpenAPI 3.1 uses). Schemas
  referenced through a var (#'Note) become reusable components/schemas entries."
  (:require [camel-snake-kebab.core :as csk]
            [clojure.string :as str]
            [clojure.walk :as walk]
            [com.example.web.interface :as web]
            [malli.core :as m]
            [malli.json-schema :as json-schema]))

;; ---------------------------------------------------------------------------
;; Schemas

(def ^:private ref-root "#/components/schemas/")

(defn- short-name
  "com.example.rest-api.api.notes..Note -> Note"
  [full-name]
  (last (str/split full-name #"[./]")))

(defn- fix-node
  "Adapts Malli's JSON Schema to our wire format: camelCase property names,
  string enum values and short component names."
  [x]
  (if (map? x)
    (cond-> x
      (map? (:properties x)) (update :properties update-keys csk/->camelCaseString)
      (vector? (:required x)) (update :required #(mapv csk/->camelCaseString %))
      (vector? (:enum x)) (update :enum #(mapv (fn [v] (if (keyword? v) (name v) v)) %))
      (string? (:$ref x)) (update :$ref #(str ref-root (short-name %))))
    x))

(defn- json-schema
  "The JSON Schema for a Malli schema. Definitions of referenced (var) schemas
  are collected in the `definitions` atom."
  [schema definitions]
  (let [result (json-schema/transform schema {::json-schema/definitions-path ref-root})]
    (swap! definitions merge (:definitions result))
    (walk/postwalk fix-node (dissoc result :definitions))))

(defn- components-schemas
  [definitions]
  (let [by-short-name (group-by (comp short-name key) definitions)]
    (doseq [[component-name entries] by-short-name
            :when (< 1 (count entries))]
      (throw (ex-info (str "Two schemas are both named " component-name "; rename one")
                      {:schemas (map key entries)})))
    (into (sorted-map)
          (map (fn [[full-name schema]]
                 [(short-name full-name) (walk/postwalk fix-node schema)]))
          definitions)))

;; ---------------------------------------------------------------------------
;; Operations

(defn- openapi-path
  "/api/notes/:note-id -> /api/notes/{noteId}"
  [path]
  (str/replace path #":([^/]+)" (fn [[_ param]] (str "{" (csk/->camelCaseString param) "}"))))

(defn- parameter-objects
  "One parameter object per entry of a [:map ...] schema (none for nil)."
  [location schema definitions]
  (for [[k properties child] (some-> schema m/schema m/children)]
    {:name     (web/wire-key k)
     :in       (name location)
     :required (or (= :path location) (not (:optional properties)))
     :schema   (json-schema child definitions)}))

(defn- problem
  [description]
  {:description description :body web/Problem})

(defn- standard-responses
  "Error responses every route of a kind can return."
  [{:keys [auth parameters]}]
  (cond-> {}
    (seq parameters) (assoc 400 (problem "The request is invalid"))
    (not= :public auth) (assoc 401 (problem "Not signed in, or the session has ended"))
    (or (= :verified auth)
        (map? auth)) (assoc 403 (problem "Not allowed"))))

(defn- response-object
  [{:keys [description body content-type]} definitions]
  (let [media-type (cond
                     (= web/Problem body) "application/problem+json"
                     body "application/json"
                     :else content-type)]
    (cond-> {:description description}
      media-type (assoc :content {media-type (if body
                                               {:schema (json-schema body definitions)}
                                               {})}))))

(defn- operation-id
  [route-name]
  (csk/->camelCaseString (str (namespace route-name) "-" (name route-name))))

(def ^:private security
  [{"bearerAuth" []} {"cookieAuth" []}])

(defn- operation
  [{:keys [name summary description tags auth parameters responses] :as route} definitions]
  (let [{:keys [path query body]} parameters]
    (cond-> {:operationId (operation-id name)
             :summary     summary
             :tags        (vec tags)
             :responses   (into (sorted-map)
                                (map (fn [[status response]]
                                       [(str status) (response-object response definitions)]))
                                (merge (standard-responses route) responses))}
      description (assoc :description description)
      (or path query) (assoc :parameters (vec (concat (parameter-objects :path path definitions)
                                                      (parameter-objects :query query definitions))))
      body (assoc :requestBody {:required true
                                :content  {"application/json"
                                           {:schema (json-schema body definitions)}}})
      (not= :public auth) (assoc :security security))))

;; ---------------------------------------------------------------------------
;; Document

(defn generate
  [routes {:keys [title version description servers cookie-name]}]
  (let [definitions (atom {})
        documented  (remove :openapi/exclude? routes)
        paths       (reduce (fn [paths route]
                              (assoc-in paths
                                        [(openapi-path (:path route)) (name (:method route))]
                                        (operation route definitions)))
                            (sorted-map)
                            documented)]
    {:openapi    "3.1.0"
     :info       (cond-> {:title title :version version}
                   description (assoc :description description))
     :servers    (vec servers)
     :tags       (->> documented (mapcat :tags) distinct (mapv (fn [tag] {:name tag})))
     :paths      paths
     :components {:schemas         (components-schemas @definitions)
                  :securitySchemes {"bearerAuth" {:type        "http"
                                                  :scheme      "bearer"
                                                  :description "A session token from POST /api/auth/login with tokenDelivery \"body\"."}
                                    "cookieAuth" {:type        "apiKey"
                                                  :in          "cookie"
                                                  :name        cookie-name
                                                  :description "The session cookie set by POST /api/auth/login."}}}}))
