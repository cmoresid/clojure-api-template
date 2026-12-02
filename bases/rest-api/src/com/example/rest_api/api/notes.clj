(ns com.example.rest-api.api.notes
  "The example resource. A good template for new endpoints: schemas, then
  small handlers that call a component's interface, then route data."
  (:require [com.example.note.interface :as note]
            [com.example.rest-api.schemas :as schemas]
            [com.example.web.interface :as web]))

;; --- Schemas ----------------------------------------------------------------------

(def ^:private Title [:string {:min 1 :max 200}])
(def ^:private Body [:string {:max 10000}])

(def Note
  [:map {:description "A note."}
   [:id :uuid]
   [:title :string]
   [:body :string]
   [:created-at web/Timestamp]
   [:updated-at web/Timestamp]])

(def NewNote
  [:map
   [:title Title]
   [:body {:optional true} Body]])

(def NoteChanges
  [:map
   [:title {:optional true} Title]
   [:body {:optional true} Body]])

(def NotePage
  [:map
   [:items [:vector #'Note]]
   [:next-cursor (web/describe [:maybe :uuid] "Pass as `before` to get the next page; null on the last page.")]])

;; --- Handlers ---------------------------------------------------------------------

(defn- not-found
  []
  (ex-info "Note not found." {:type :error/not-found :code :note-not-found}))

(defn- list-notes
  [{:keys [deps identity parameters]}]
  (let [{:keys [limit before]} (:query parameters)]
    {:status 200
     :body   (note/list-notes (:db deps) (:user-id identity) {:limit  (or limit schemas/default-limit)
                                                              :before before})}))

(defn- create-note
  [{:keys [deps identity parameters]}]
  (let [created (note/create-note! (:db deps) (:user-id identity) (:body parameters))]
    {:status  201
     :headers {"Location" (str "/api/notes/" (:id created))}
     :body    created}))

(defn- get-note
  [{:keys [deps identity parameters]}]
  {:status 200
   :body   (or (note/find-note (:db deps) (:user-id identity) (get-in parameters [:path :id]))
               (throw (not-found)))})

(defn- update-note
  [{:keys [deps identity parameters]}]
  {:status 200
   :body   (or (note/update-note! (:db deps) (:user-id identity) (get-in parameters [:path :id]) (:body parameters))
               (throw (not-found)))})

(defn- delete-note
  [{:keys [deps identity parameters]}]
  (if (note/delete-note! (:db deps) (:user-id identity) (get-in parameters [:path :id]))
    {:status 204}
    (throw (not-found))))

;; --- Routes -----------------------------------------------------------------------

(def ^:private note-not-found {:description "No such note (or it isn't yours)" :body web/Problem})

(def routes
  [{:path       "/api/notes"
    :method     :get
    :name       :notes/list
    :summary    "List your notes, newest first"
    :tags       ["Notes"]
    :auth       :user
    :parameters {:query [:map
                         [:limit {:optional true} schemas/Limit]
                         [:before {:optional true} :uuid]]}
    :responses  {200 {:description "A page of notes" :body #'NotePage}}
    :handler    list-notes}
   {:path       "/api/notes"
    :method     :post
    :name       :notes/create
    :summary    "Create a note"
    :tags       ["Notes"]
    :auth       :user
    :parameters {:body #'NewNote}
    :responses  {201 {:description "Created" :body #'Note}}
    :handler    create-note}
   {:path       "/api/notes/:id"
    :method     :get
    :name       :notes/get
    :summary    "Get a note"
    :tags       ["Notes"]
    :auth       :user
    :parameters {:path [:map [:id :uuid]]}
    :responses  {200 {:description "The note" :body #'Note}
                 404 note-not-found}
    :handler    get-note}
   {:path       "/api/notes/:id"
    :method     :patch
    :name       :notes/update
    :summary    "Update a note"
    :tags       ["Notes"]
    :auth       :user
    :parameters {:path [:map [:id :uuid]]
                 :body #'NoteChanges}
    :responses  {200 {:description "The updated note" :body #'Note}
                 404 note-not-found}
    :handler    update-note}
   {:path       "/api/notes/:id"
    :method     :delete
    :name       :notes/delete
    :summary    "Delete a note"
    :tags       ["Notes"]
    :auth       :user
    :parameters {:path [:map [:id :uuid]]}
    :responses  {204 {:description "Deleted"}
                 404 note-not-found}
    :handler    delete-note}])
