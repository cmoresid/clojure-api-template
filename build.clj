(ns build
  "Builds the uberjar for projects/api: `bb uberjar` (or `clojure -T:build uberjar`)."
  (:require [clojure.tools.build.api :as b]))

(def ^:private project-dir "projects/api")
(def ^:private class-dir "target/classes")
(def ^:private uber-file "target/api.jar")
(def ^:private main 'com.example.rest-api.main)

(defn clean
  [_]
  (b/with-project-root project-dir
    (b/delete {:path "target"})))

(defn uberjar
  [_]
  (b/with-project-root project-dir
    (let [basis (b/create-basis {:project "deps.edn"})]
      (b/delete {:path "target"})
      (println "Compiling" main "...")
      (b/compile-clj {:basis      basis
                      :ns-compile [main]
                      :class-dir  class-dir})
      (println "Building" (str project-dir "/" uber-file) "...")
      (b/uber {:basis     basis
               :class-dir class-dir
               :uber-file uber-file
               :main      main}))))
