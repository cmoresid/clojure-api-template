(ns com.example.web.server
  (:require [io.pedestal.connector :as connector]
            [io.pedestal.connector.test :as connector-test]
            [io.pedestal.http.jetty :as jetty])
  (:import (org.eclipse.jetty.server Server)))

(defn create-connector
  [{:keys [host port interceptors stop-timeout-ms]}]
  (-> (connector/default-connector-map host port)
      (connector/with-interceptors interceptors)
      (jetty/create-connector
       {:container-options
        {:configurator (fn [^Server server]
                         ;; Let in-flight requests finish on shutdown.
                         (.setStopTimeout server (long (or stop-timeout-ms 10000)))
                         server)}})))

(defn start!
  [connector]
  (connector/start! connector))

(defn stop!
  [connector]
  (connector/stop! connector))

(defn response-for
  [connector method url opts]
  (connector-test/response-for connector method url opts))
