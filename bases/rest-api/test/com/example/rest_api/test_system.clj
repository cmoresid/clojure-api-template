(ns com.example.rest-api.test-system
  "Runs the real system (minus the network) for HTTP tests:

    (use-fixtures :once ts/with-system)
    (use-fixtures :each ts/reset-state)

    (ts/request! :get \"/api/notes\" {:token (ts/sign-in! \"ada@example.com\")})"
  (:require [com.example.email.interface :as email]
            [com.example.rest-api.system :as system]
            [com.example.test-support.interface :as support]
            [com.example.user.interface :as user]
            [com.example.web.interface :as web]
            [integrant.core :as ig])
  (:import (java.time Instant)))

(def start-instant (Instant/parse "2026-06-01T12:00:00Z"))

(def password "correct horse battery staple")

(def ^:dynamic *system* nil)

(defn with-system
  "A :once fixture: starts the :test system up to the connector (no server port)."
  [f]
  (let [config  (-> (system/config :test)
                    (assoc-in [:app/clock :instance] (support/mutable-clock start-instant))
                    (assoc-in [:app/db :jdbc-url] (support/test-database-url)))
        running (ig/init config [:app/connector])]
    (try
      (binding [*system* running]
        (f))
      (finally
        (ig/halt! running)))))

(defn component
  [k]
  (get *system* k))

(defn reset-state
  "An :each fixture: empty database, no sent emails, clock back at the start."
  [f]
  (support/truncate! (component :app/db) nil)
  (email/clear! (component :app/email))
  (support/set-instant! (component :app/clock) start-instant)
  (f))

(defn- decode
  [body]
  (when (seq body)
    (try
      (web/decode-json body)
      (catch Exception _
        body))))

(defn request!
  "Sends a request through the full interceptor chain. Options:
  :body (data, sent as JSON), :token (Bearer), :cookie, :headers."
  ([method url]
   (request! method url {}))
  ([method url {:keys [body token cookie headers]}]
   (let [headers  (cond-> (or headers {})
                    body (assoc "content-type" "application/json")
                    token (assoc "authorization" (str "Bearer " token))
                    cookie (assoc "cookie" cookie))
         response (web/response-for (component :app/connector) method url
                                    {:headers headers
                                     :body    (some-> body web/encode-json)})]
     (update response :body decode))))

(defn sent-emails
  []
  (email/sent-messages (component :app/email)))

(defn link-token
  "The token in the last email's link."
  []
  (second (re-find #"#token=(\S+)" (:text (last (sent-emails))))))

(defn register!
  "Registers and verifies `email` through the API."
  [email]
  (request! :post "/api/auth/register" {:body {:email email :password password}})
  (request! :post "/api/auth/verify-email" {:body {:token (link-token)}})
  email)

(defn sign-in!
  "Registers `email` if needed, signs in and returns a Bearer token."
  [email]
  (when-not (user/find-by-email (component :app/db) email)
    (register! email))
  (get-in (request! :post "/api/auth/login" {:body {:email email :password password :token-delivery "body"}})
          [:body :token]))

(defn make-admin!
  [email]
  (let [db (component :app/db)]
    (user/set-role! db (:id (user/find-by-email db email)) :admin)))

(defn session-cookie
  "The `name=value` part of a response's Set-Cookie header."
  [response]
  (some->> (get-in response [:headers "Set-Cookie"]) (re-find #"^[^;]+")))
