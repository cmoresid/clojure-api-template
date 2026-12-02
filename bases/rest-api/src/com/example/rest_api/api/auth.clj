(ns com.example.rest-api.api.auth
  "Registration, email verification, login/logout and passwords."
  (:require [com.example.auth.interface :as auth]
            [com.example.rest-api.schemas :refer [Message Password User]]
            [com.example.rest-api.session :as session]
            [com.example.user.interface :as user]
            [com.example.web.interface :as web]))

;; --- Schemas ----------------------------------------------------------------------

(def Registration
  [:map
   [:email web/Email]
   [:password Password]])

(def Credentials
  [:map
   [:email web/Email]
   [:password Password]
   [:token-delivery {:optional true}
    (web/describe [:enum :cookie :body]
                  "cookie (default, for browsers) sets an HttpOnly session cookie; body returns the token for API clients to send as a Bearer token.")]])

(def Session
  [:map
   [:user #'User]
   [:expires-at (web/describe web/Timestamp "When the session ends if unused. Each use extends it, up to 30 days after login.")]
   [:token {:optional true} :string]])

(def TokenRequest
  [:map [:token [:string {:min 1 :max 200}]]])

(def PasswordChange
  [:map
   [:current-password Password]
   [:new-password Password]])

(def PasswordResetRequest
  [:map [:email web/Email]])

(def PasswordReset
  [:map
   [:token [:string {:min 1 :max 200}]]
   [:password Password]])

;; --- Handlers ---------------------------------------------------------------------

(defn- client
  [{:keys [deps] :as request}]
  {:ip         (web/client-ip request (get-in deps [:http-config :trust-proxy?]))
   :user-agent (get-in request [:headers "user-agent"])})

(defn- register
  [{:keys [deps parameters] :as request}]
  (auth/register! deps (merge (:body parameters) (select-keys (client request) [:ip])))
  {:status 202 :body {:message "Check your email to finish signing up."}})

(defn- verify-email
  [{:keys [deps parameters]}]
  (auth/verify-email! deps (get-in parameters [:body :token]))
  {:status 200 :body {:message "Your email address is verified."}})

(defn- resend-verification
  [{:keys [deps identity]}]
  (auth/resend-verification! deps identity)
  {:status 202 :body {:message "If your email isn't verified yet, we've sent a new link."}})

(defn- login
  [{:keys [deps parameters] :as request}]
  (let [{:keys [token-delivery] :as credentials}        (:body parameters)
        {:keys [user token expires-at max-age-seconds]} (auth/login! deps (merge credentials (client request)))]
    (if (= :body token-delivery)
      {:status 200 :body {:user user :expires-at expires-at :token token}}
      {:status  200
       :headers {"Set-Cookie" (session/set-cookie deps token max-age-seconds)}
       :body    {:user user :expires-at expires-at}})))

(defn- logout
  [{:keys [deps identity]}]
  (auth/logout! deps identity)
  {:status 204 :headers {"Set-Cookie" (session/clear-cookie deps)}})

(defn- logout-everywhere
  [{:keys [deps identity]}]
  (auth/logout-everywhere! deps identity)
  {:status 204 :headers {"Set-Cookie" (session/clear-cookie deps)}})

(defn- me
  [{:keys [deps identity]}]
  {:status 200 :body (user/find-by-id (:db deps) (:user-id identity))})

(defn- change-password
  [{:keys [deps identity parameters]}]
  (auth/change-password! deps identity (:body parameters))
  {:status 204})

(defn- request-password-reset
  [{:keys [deps parameters] :as request}]
  (auth/request-password-reset! deps {:email (get-in parameters [:body :email])
                                      :ip    (:ip (client request))})
  {:status 202 :body {:message "If an account uses that email, we've sent a link to reset the password."}})

(defn- reset-password
  [{:keys [deps parameters]}]
  (auth/reset-password! deps (:body parameters))
  {:status 204})

;; --- Routes -----------------------------------------------------------------------

(defn- problem
  [description]
  {:description description :body web/Problem})

(def ^:private throttled (problem "Too many attempts; see the Retry-After header"))
(def ^:private weak-password (problem "The password doesn't meet the policy"))

(def routes
  [{:path        "/api/auth/register"
    :method      :post
    :name        :auth/register
    :summary     "Sign up"
    :description "Always answers 202, whether or not the email is already registered, so the
endpoint can't reveal who has an account. New users get a verification link;
existing ones get an email saying they already have an account."
    :tags        ["Auth"]
    :auth        :public
    :parameters  {:body #'Registration}
    :responses   {202 {:description "Accepted" :body #'Message}
                  422 weak-password
                  429 throttled}
    :handler     register}
   {:path       "/api/auth/verify-email"
    :method     :post
    :name       :auth/verify-email
    :summary    "Verify an email address with the token from the email"
    :tags       ["Auth"]
    :auth       :public
    :parameters {:body #'TokenRequest}
    :responses  {200 {:description "Verified" :body #'Message}}
    :handler    verify-email}
   {:path      "/api/auth/verify-email/resend"
    :method    :post
    :name      :auth/resend-verification
    :summary   "Send a new verification email"
    :tags      ["Auth"]
    :auth      :user
    :responses {202 {:description "Accepted" :body #'Message}
                429 throttled}
    :handler   resend-verification}
   {:path        "/api/auth/login"
    :method      :post
    :name        :auth/login
    :summary     "Sign in"
    :description "Starts a session. Browsers get an HttpOnly `__Host-session` cookie; API clients
can ask for the token in the body (`tokenDelivery: \"body\"`) and send it as
`Authorization: Bearer <token>`. Failed attempts are limited per email and per IP."
    :tags        ["Auth"]
    :auth        :public
    :parameters  {:body #'Credentials}
    :responses   {200 {:description "Signed in" :body #'Session}
                  401 (problem "The email or password is incorrect")
                  429 throttled}
    :handler     login}
   {:path      "/api/auth/logout"
    :method    :post
    :name      :auth/logout
    :summary   "Sign out of this session"
    :tags      ["Auth"]
    :auth      :user
    :responses {204 {:description "Signed out"}}
    :handler   logout}
   {:path      "/api/auth/logout-everywhere"
    :method    :post
    :name      :auth/logout-everywhere
    :summary   "Sign out of every session"
    :tags      ["Auth"]
    :auth      :user
    :responses {204 {:description "Signed out everywhere"}}
    :handler   logout-everywhere}
   {:path      "/api/auth/me"
    :method    :get
    :name      :auth/me
    :summary   "The signed-in user"
    :tags      ["Auth"]
    :auth      :user
    :responses {200 {:description "The user" :body #'User}}
    :handler   me}
   {:path        "/api/auth/change-password"
    :method      :post
    :name        :auth/change-password
    :summary     "Change the password"
    :description "Signs out every other session."
    :tags        ["Auth"]
    :auth        :user
    :parameters  {:body #'PasswordChange}
    :responses   {204 {:description "Changed"}
                  403 (problem "The current password is incorrect")
                  422 weak-password}
    :handler     change-password}
   {:path        "/api/auth/password-reset"
    :method      :post
    :name        :auth/request-password-reset
    :summary     "Email a password reset link"
    :description "Always answers 202, so it can't reveal who has an account."
    :tags        ["Auth"]
    :auth        :public
    :parameters  {:body #'PasswordResetRequest}
    :responses   {202 {:description "Accepted" :body #'Message}
                  429 throttled}
    :handler     request-password-reset}
   {:path        "/api/auth/password-reset/complete"
    :method      :post
    :name        :auth/reset-password
    :summary     "Set a new password with the token from the reset email"
    :description "Signs out every session."
    :tags        ["Auth"]
    :auth        :public
    :parameters  {:body #'PasswordReset}
    :responses   {204 {:description "Password reset"}
                  422 weak-password}
    :handler     reset-password}])
