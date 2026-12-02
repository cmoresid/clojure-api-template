(ns com.example.rest-api.main
  "Entry point for the uberjar: `java -jar api.jar`. The profile comes from APP_ENV."
  (:gen-class)
  (:require [com.example.config.interface :as config]
            [com.example.rest-api.system :as system]))

(defn -main
  [& _args]
  (let [running (system/start! (config/profile-from-env))]
    (.addShutdownHook (Runtime/getRuntime)
                      (Thread. ^Runnable #(system/stop! running)))))
