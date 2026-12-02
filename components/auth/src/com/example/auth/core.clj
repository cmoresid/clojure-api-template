(ns com.example.auth.core
  "The auth flows. Every function takes `deps`: {:db :clock :email :auth-config}."
  (:require [com.example.auth.emails :as emails]
            [com.example.auth.one-time-tokens :as one-time-tokens]
            [com.example.auth.passwords :as passwords]
            [com.example.auth.sessions :as sessions]
            [com.example.auth.store :as store]
            [com.example.auth.throttle :as throttle]
            [com.example.database.interface :as database]
            [com.example.email.interface :as email]
            [com.example.user.interface :as user])
  (:import (java.time Duration Instant)))

(def ^:private verification-ttl (Duration/ofHours 24))
(def ^:private reset-ttl (Duration/ofHours 1))

(defn- app-url
  [deps]
  (get-in deps [:auth-config :app-url]))

(defn- check-policy!
  "Throws a 422 naming `field` if the password breaks the policy."
  [deps field password email]
  (when-let [problem (passwords/policy-error (get-in deps [:auth-config :password]) password email)]
    (throw (ex-info (str "The password " problem ".")
                    {:type   :error/unprocessable
                     :code   :weak-password
                     :errors {field problem}}))))

(defn- hash-password
  [deps password]
  (passwords/hash-password (get-in deps [:auth-config :argon2]) password))

(defn- in-transaction
  "Calls (f deps) with deps whose :db is a transaction."
  [{:keys [db] :as deps} f]
  (database/with-transaction [tx db]
    (f (assoc deps :db tx))))

;; --- Registration and email verification -------------------------------------

(defn register!
  "Creates an account and emails a verification link. If the email is already
  registered, emails the owner instead. Either way the caller sees the same
  result, so registration can't be used to find out who has an account."
  [deps {:keys [email password ip]}]
  (let [email (user/normalize-email email)]
    (throttle/check! deps [(throttle/attempt-key "register" "ip" ip)
                           (throttle/attempt-key "register" "email" email)])
    (throttle/record! deps [(throttle/attempt-key "register" "ip" ip)
                            (throttle/attempt-key "register" "email" email)])
    (check-policy! deps "password" password email)
    (let [password-hash (hash-password deps password)
          message       (in-transaction
                         deps
                         (fn [deps]
                           (if-let [created (user/create-user! (:db deps) {:email email :password-hash password-hash})]
                             (emails/verify-email (app-url deps) email
                                                  (one-time-tokens/issue! deps (:id created) "email-verification" verification-ttl))
                             (emails/already-registered (app-url deps) email))))]
      (email/send! (:email deps) message)
      nil)))

(defn verify-email!
  "Marks the email of the token's user as verified."
  [deps token]
  (if-let [user-id (one-time-tokens/consume! deps token "email-verification")]
    (user/mark-email-verified! (:db deps) user-id (Instant/now (:clock deps)))
    (throw (ex-info "This link is invalid or has expired." {:type :error/bad-request :code :invalid-token}))))

(defn resend-verification!
  "Sends a new verification link to a signed-in, unverified user."
  [deps identity]
  (when-not (:email-verified? identity)
    (let [attempt-keys [(throttle/attempt-key "verify" "user" (:user-id identity))]]
      (throttle/check! deps attempt-keys)
      (throttle/record! deps attempt-keys)
      (let [token (one-time-tokens/issue! deps (:user-id identity) "email-verification" verification-ttl)]
        (email/send! (:email deps) (emails/verify-email (app-url deps) (:email identity) token)))))
  nil)

;; --- Sessions ------------------------------------------------------------------

(defn- invalid-credentials
  []
  (ex-info "The email or password is incorrect." {:type :error/unauthorized :code :invalid-credentials}))

(defn login!
  "Checks the credentials and starts a session. Returns {:user :token
  :expires-at :max-age-seconds}. Failures are throttled per email and per IP,
  and take the same time whether or not the email exists."
  [deps {:keys [email password ip user-agent]}]
  (let [email        (user/normalize-email email)
        argon2       (get-in deps [:auth-config :argon2])
        email-key    (throttle/attempt-key "login" "email" email)
        attempt-keys [email-key (throttle/attempt-key "login" "ip" ip)]]
    (throttle/check! deps attempt-keys)
    (let [found  (user/find-by-email (:db deps) email)
          result (if found
                   (passwords/check-password argon2 password (:password-hash found))
                   (passwords/burn-time! argon2 password))]
      (when-not (:valid result)
        (throttle/record! deps attempt-keys)
        (throw (invalid-credentials)))
      (when (:update result)
        (user/set-password-hash! (:db deps) (:id found) (hash-password deps password)))
      (throttle/clear! deps [email-key])
      (assoc (sessions/create! deps (:id found) {:ip ip :user-agent user-agent})
             :user found))))

(defn authenticate
  [deps token]
  (sessions/authenticate deps token))

(defn logout!
  "Ends the current session."
  [deps identity]
  (sessions/revoke! deps (:session-id identity)))

(defn logout-everywhere!
  "Ends every session of the user, including this one."
  [deps identity]
  (sessions/revoke-all! deps (:user-id identity) nil))

;; --- Passwords -----------------------------------------------------------------

(defn change-password!
  "Changes the password after checking the current one, and signs out the
  user's other sessions."
  [deps identity {:keys [current-password new-password]}]
  (let [found (user/find-by-id (:db deps) (:user-id identity))]
    (when-not (:valid (passwords/check-password (get-in deps [:auth-config :argon2])
                                                current-password
                                                (:password-hash found)))
      (throw (ex-info "The current password is incorrect."
                      {:type :error/forbidden :code :wrong-password})))
    (check-policy! deps "newPassword" new-password (:email found))
    (in-transaction deps
                    (fn [deps]
                      (user/set-password-hash! (:db deps) (:id found) (hash-password deps new-password))
                      (sessions/revoke-all! deps (:id found) (:session-id identity))))
    (email/send! (:email deps) (emails/password-changed (app-url deps) (:email found)))
    nil))

(defn request-password-reset!
  "Emails a reset link if the account exists. The caller can't tell whether it does."
  [deps {:keys [email ip]}]
  (let [email        (user/normalize-email email)
        attempt-keys [(throttle/attempt-key "reset" "email" email)
                      (throttle/attempt-key "reset" "ip" ip)]]
    (throttle/check! deps attempt-keys)
    (throttle/record! deps attempt-keys)
    (when-let [found (user/find-by-email (:db deps) email)]
      (let [token (one-time-tokens/issue! deps (:id found) "password-reset" reset-ttl)]
        (email/send! (:email deps) (emails/reset-password (app-url deps) email token))))
    nil))

(defn reset-password!
  "Sets a new password using a reset token, signs out every session, and marks
  the email verified (opening the link proved ownership). A password that fails
  the policy doesn't use up the token."
  [deps {:keys [token password]}]
  (let [found (in-transaction
               deps
               (fn [deps]
                 (let [user-id (or (one-time-tokens/consume! deps token "password-reset")
                                   (throw (ex-info "This link is invalid or has expired."
                                                   {:type :error/bad-request :code :invalid-token})))
                       found   (user/find-by-id (:db deps) user-id)]
                   (check-policy! deps "password" password (:email found))
                   (user/set-password-hash! (:db deps) user-id (hash-password deps password))
                   (user/mark-email-verified! (:db deps) user-id (Instant/now (:clock deps)))
                   (sessions/revoke-all! deps user-id nil)
                   found)))]
    (email/send! (:email deps) (emails/password-changed (app-url deps) (:email found)))
    nil))

;; --- Housekeeping ----------------------------------------------------------------

(defn delete-expired!
  "Deletes dead sessions, used or expired tokens and old attempts."
  [{:keys [db clock auth-config]}]
  (let [now    (Instant/now clock)
        window (Duration/ofMinutes (get-in auth-config [:throttle :window-minutes]))]
    (database/execute-one! db (store/delete-dead-sessions now))
    (database/execute-one! db (store/delete-dead-tokens now))
    (database/execute-one! db (store/delete-attempts-before (.minus now window)))
    nil))
