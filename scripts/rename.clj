#!/usr/bin/env bb
;; Turns the template into a new project: bb rename com.acme.thing
;;
;; Replaces the com.example namespace everywhere and moves the source folders
;; to match. Run it once, on a fresh copy, then `bb check`.
(require '[babashka.fs :as fs]
         '[clojure.string :as str])

(def old-ns "com.example")
(def old-path "com/example")

(def new-ns
  (let [arg (first *command-line-args*)]
    (when-not (and arg (re-matches #"[a-z][a-z0-9-]*(\.[a-z][a-z0-9-]*)+" arg))
      (println "Usage: bb rename <top-namespace>   e.g. bb rename com.acme.thing")
      (System/exit 1))
    arg))

(def new-path (-> new-ns (str/replace "-" "_") (str/replace "." "/")))

(def skip-dirs #{".git" ".cpcache" "target" "node_modules" ".clj-kondo/.cache" ".lsp"})

(defn- skipped?
  [path]
  (let [relative (str (fs/relativize (fs/cwd) (fs/absolutize path)))]
    (some #(or (= relative %) (str/starts-with? relative (str % "/"))) skip-dirs)))

(def text-extensions #{"clj" "cljc" "edn" "md" "xml" "yml" "yaml" "sql" "toml"})

(doseq [file  (fs/glob "." "**" {:hidden true})
        :when (and (fs/regular-file? file)
                   (not (skipped? file))
                   (text-extensions (fs/extension file)))]
  (let [content (slurp (str file))
        updated (-> content
                    (str/replace (re-pattern (str "\\b" (str/replace old-ns "." "\\.") "\\b")) new-ns)
                    (str/replace old-path new-path))]
    (when (not= content updated)
      (spit (str file) updated)
      (println "updated" (str file)))))

(doseq [dir (->> (fs/glob "." "**/com/example" {:hidden false})
                 (filter fs/directory?)
                 (remove skipped?))]
  (let [root   (-> dir fs/parent fs/parent)
        target (fs/path root new-path)]
    (fs/create-dirs (fs/parent target))
    (fs/move dir target)
    (when (empty? (fs/list-dir (fs/path root "com")))
      (fs/delete (fs/path root "com")))
    (println "moved" (str dir) "->" (str target))))

(println "\nDone. Now update the app name in docs.clj, README.md and CLAUDE.md, then run `bb check`.")
