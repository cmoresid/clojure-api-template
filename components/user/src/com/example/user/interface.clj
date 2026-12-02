(ns com.example.user.interface
  "Users: accounts with an email, a password hash and a role (:user or :admin).
  User maps include :password-hash; never return them to clients as they are
  (response schemas strip undeclared keys)."
  (:require [com.example.user.core :as core]))

(defn normalize-email
  "Trims and lower-cases an email address. Emails are stored this way."
  [email]
  (core/normalize-email email))

(defn create-user!
  "Creates a user: {:email :password-hash, :role (default :user)}. Returns the
  user, or nil if the email is already taken."
  [db user]
  (core/create-user! db user))

(defn find-by-id
  [db user-id]
  (core/find-by-id db user-id))

(defn find-by-email
  [db email]
  (core/find-by-email db email))

(defn set-password-hash!
  [db user-id password-hash]
  (core/set-password-hash! db user-id password-hash))

(defn mark-email-verified!
  "Records that the user proved they own their email (keeps the first time)."
  [db user-id now]
  (core/mark-email-verified! db user-id now))

(defn set-role!
  "Sets a user's role (:user or :admin). Returns the user, or nil if not found."
  [db user-id role]
  (core/set-role! db user-id role))

(defn list-users
  "A page of users, oldest first: {:limit, :after (a user id)}. Returns
  {:items [...] :next-cursor id-or-nil}."
  [db page]
  (core/list-users db page))
