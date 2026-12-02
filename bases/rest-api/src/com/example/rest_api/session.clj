(ns com.example.rest-api.session
  "The HTTP side of sessions: finding the token on a request (Bearer header or
  cookie) and setting/clearing the session cookie."
  (:require [com.example.auth.interface :as auth]
            [com.example.web.interface :as web]
            [io.pedestal.interceptor :refer [interceptor]]))

(defn- bearer-token
  [request]
  (some->> (get-in request [:headers "authorization"])
           (re-matches #"(?i)Bearer\s+(\S+)")
           second))

(defn- cookie-name
  [deps]
  (get-in deps [:auth-config :cookie :name]))

(def authenticate
  "Adds :identity (nil when signed out) and :auth-method (:bearer or :cookie)
  to the request. A Bearer header wins over a cookie. Routes decide whether
  they need an identity (see their :auth)."
  (interceptor
   {:name  ::authenticate
    :enter (fn [context]
             (let [{:keys [deps] :as request} (:request context)
                   [token method]             (if-let [token (bearer-token request)]
                                                [token :bearer]
                                                [(web/cookie request (cookie-name deps)) :cookie])]
               (if-let [identity (when token (auth/authenticate deps token))]
                 (update context :request assoc :identity identity :auth-method method)
                 context)))}))

(defn set-cookie
  "The Set-Cookie header value for a new session."
  [deps token max-age-seconds]
  (web/set-cookie-header {:name            (cookie-name deps)
                          :value           token
                          :max-age-seconds max-age-seconds
                          :secure?         (get-in deps [:auth-config :cookie :secure?])}))

(defn clear-cookie
  "The Set-Cookie header value that deletes the session cookie."
  [deps]
  (set-cookie deps "" 0))
