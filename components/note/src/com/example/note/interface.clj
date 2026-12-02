(ns com.example.note.interface
  "The example domain: notes that belong to a user. Every function is scoped
  to `user-id`, so one user can never see or change another's notes (they get
  nil, which the API turns into a 404). Copy this component's shape for new
  features: interface (public API) -> core (logic) -> store (SQL)."
  (:require [com.example.note.core :as core]))

(defn create-note!
  "{:title :body} -> the new note."
  [db user-id note]
  (core/create-note! db user-id note))

(defn find-note
  "The note, or nil if it doesn't exist or isn't the user's."
  [db user-id note-id]
  (core/find-note db user-id note-id))

(defn list-notes
  "Newest first. `page`: {:limit, :before (a note id cursor)}.
  Returns {:items [...] :next-cursor id-or-nil}."
  [db user-id page]
  (core/list-notes db user-id page))

(defn update-note!
  "Applies `changes` ({:title :body}, both optional). Returns the note, or nil."
  [db user-id note-id changes]
  (core/update-note! db user-id note-id changes))

(defn delete-note!
  "True if a note was deleted."
  [db user-id note-id]
  (core/delete-note! db user-id note-id))
