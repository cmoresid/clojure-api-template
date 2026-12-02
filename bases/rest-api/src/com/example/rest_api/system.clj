(ns com.example.rest-api.system
  "The Integrant system: one init-key (and halt-key!) per component in
  resources/rest-api/config.edn. This is the only place components are
  wired together; components themselves don't know about Integrant."
  (:require [com.example.auth.interface :as auth]
            [com.example.config.interface :as config]
            [com.example.database.interface :as database]
            [com.example.email.interface :as email]
            [com.example.rest-api.http :as http]
            [com.example.web.interface :as web]
            [integrant.core :as ig]
            [io.pedestal.log :as log]
            [malli.core :as m]
            [malli.error :as me])
  (:import (java.time Clock)
           (java.util.concurrent ScheduledExecutorService ScheduledThreadPoolExecutor TimeUnit)))

;; --- Config ---------------------------------------------------------------------

(def RequiredConfig
  "What must be present for the app to start. In production these come from
  environment variables, so a missing value usually means one isn't set."
  [:map
   [:app/db [:map [:jdbc-url :string]]]
   [:app/auth-config [:map [:app-url :string]]]
   [:app/http-config [:map [:public-url :string]]]])

(defn config
  "The Integrant system map for `profile`, validated."
  [profile]
  (let [system-config (:system (config/read-config "rest-api/config.edn" profile))]
    (when-let [explanation (m/explain RequiredConfig system-config)]
      (throw (ex-info (str "Invalid configuration (is an environment variable missing?): "
                           (pr-str (me/humanize explanation)))
                      {:profile profile})))
    system-config))

(defn start!
  "Starts the whole system (or just `keys` and their dependencies)."
  ([profile]
   (ig/init (config profile)))
  ([profile component-keys]
   (ig/init (config profile) component-keys)))

(defn stop!
  [system]
  (ig/halt! system))

;; --- Components -----------------------------------------------------------------

(defmethod ig/init-key :app/clock
  [_ {:keys [instance]}]
  ;; Tests pass a controllable clock as :instance.
  (or instance (Clock/systemUTC)))

(defmethod ig/init-key :app/db
  [_ opts]
  (database/create-datasource opts))

(defmethod ig/halt-key! :app/db
  [_ datasource]
  (database/close-datasource! datasource))

(defmethod ig/init-key :app/migrations
  [_ {:keys [db migrate-on-start?]}]
  (when migrate-on-start?
    (database/migrate! db))
  {:migrated? (boolean migrate-on-start?)})

(defmethod ig/init-key :app/email
  [_ opts]
  (when (and (= :log (:type opts)) (not (:log-bodies? opts)))
    (log/warn :msg "Emails are only logged, without their bodies: nobody will receive them. Configure a real sender."))
  (email/create-sender opts))

(defmethod ig/halt-key! :app/email
  [_ sender]
  (email/stop! sender))

(defmethod ig/init-key :app/auth-config
  [_ auth-config]
  auth-config)

(defmethod ig/init-key :app/http-config
  [_ http-config]
  http-config)

(defmethod ig/init-key :app/cleanup
  [_ {:keys [interval-minutes] :as deps}]
  (let [thread-factory (-> (Thread/ofPlatform) (.name "auth-cleanup") (.daemon true) (.factory))]
    (doto (ScheduledThreadPoolExecutor. 1 thread-factory)
      (.scheduleWithFixedDelay (fn []
                                 (try
                                   (auth/delete-expired! deps)
                                   (catch Exception e
                                     (log/error :msg "Auth cleanup failed" :exception e))))
                               1 interval-minutes TimeUnit/MINUTES))))

(defmethod ig/halt-key! :app/cleanup
  [_ ^ScheduledExecutorService executor]
  (.shutdownNow executor))

(defmethod ig/init-key :app/connector
  [_ deps]
  (http/create-connector deps))

(defmethod ig/init-key :app/server
  [_ {:keys [connector]}]
  (log/info :msg "Starting HTTP server")
  (web/start! connector))

(defmethod ig/halt-key! :app/server
  [_ connector]
  (web/stop! connector))
