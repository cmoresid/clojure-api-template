(ns com.example.auth.interface-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [com.example.auth.interface :as auth]
            [com.example.auth.test-deps :as td]
            [com.example.database.interface :as database]
            [com.example.email.interface :as email]
            [com.example.test-support.interface :as ts]
            [com.example.user.interface :as user])
  (:import (java.time Duration)))

(use-fixtures :once ts/with-test-db)
(use-fixtures :each ts/truncate!)

(def password "correct horse battery staple")

(defn- error-code
  [f]
  (try
    (f)
    nil
    (catch clojure.lang.ExceptionInfo e
      (:code (ex-data e)))))

(defn- registered!
  "Registers and verifies a user; returns deps."
  [deps email]
  (auth/register! deps {:email email :password password :ip "1.1.1.1"})
  (auth/verify-email! deps (td/link-token deps))
  deps)

(deftest register-test
  (let [deps (td/fresh-deps)]
    (testing "a new account gets a verification link"
      (is (nil? (auth/register! deps {:email "New@Example.com" :password password :ip "1.1.1.1"})))
      (is (= "Confirm your email address" (:subject (td/last-email deps))))
      (is (nil? (:email-verified-at (user/find-by-email (:db deps) "new@example.com")))))

    (testing "verifying works once"
      (let [token (td/link-token deps)]
        (is (some? (:email-verified-at (auth/verify-email! deps token))))
        (is (= :invalid-token (error-code #(auth/verify-email! deps token))))))

    (testing "registering a taken email looks the same to the caller but emails the owner"
      (is (nil? (auth/register! deps {:email "new@example.com" :password password :ip "1.1.1.2"})))
      (is (= "You already have an account" (:subject (td/last-email deps)))))

    (testing "weak passwords are rejected"
      (is (= :weak-password (error-code #(auth/register! deps {:email "w@example.com" :password "short" :ip "1.1.1.3"})))))))

(deftest login-and-sessions-test
  (let [deps (registered! (td/fresh-deps) "ada@example.com")]
    (testing "wrong password and unknown email look the same"
      (is (= :invalid-credentials (error-code #(auth/login! deps {:email "ada@example.com" :password "nope" :ip "2.2.2.2"}))))
      (is (= :invalid-credentials (error-code #(auth/login! deps {:email "who@example.com" :password password :ip "2.2.2.3"})))))

    (let [{:keys [token user]} (auth/login! deps {:email "ADA@example.com" :password password :ip "2.2.2.2"})
          identity             (auth/authenticate deps token)]
      (testing "a session token authenticates"
        (is (= "ada@example.com" (:email user)))
        (is (= {:user-id (:id user) :email "ada@example.com" :role :user :email-verified? true}
               (dissoc identity :session-id))))

      (testing "garbage tokens don't"
        (is (nil? (auth/authenticate deps "ses_nope")))
        (is (nil? (auth/authenticate deps nil)))
        (is (nil? (auth/authenticate deps "rst_whatever"))))

      (testing "logout revokes the session immediately"
        (auth/logout! deps identity)
        (is (nil? (auth/authenticate deps token)))))))

(deftest session-expiry-test
  (let [deps   (registered! (td/fresh-deps) "exp@example.com")
        clock  (:clock deps)
        login! #(:token (auth/login! deps {:email "exp@example.com" :password password :ip "3.3.3.3"}))]
    (testing "an idle session expires after the idle timeout"
      (let [token (login!)]
        (ts/advance! clock (Duration/ofDays 13))
        (is (some? (auth/authenticate deps token)) "still alive, and its idle timeout slides")
        (ts/advance! clock (Duration/ofDays 13))
        (is (some? (auth/authenticate deps token)))
        (ts/advance! clock (Duration/ofDays 15))
        (is (nil? (auth/authenticate deps token)))))

    (testing "an active session still ends at the absolute timeout"
      (let [token (login!)]
        (dotimes [_ 3]
          (ts/advance! clock (Duration/ofDays 9))
          (is (some? (auth/authenticate deps token))))
        (ts/advance! clock (Duration/ofDays 4))
        (is (nil? (auth/authenticate deps token)))))))

(deftest throttle-test
  (let [deps (registered! (td/fresh-deps) "t@example.com")
        bad! #(error-code (fn [] (auth/login! deps {:email "t@example.com" :password "wrong" :ip %})))]
    (testing "after max failures, even the right password is refused for a while"
      (is (= [:invalid-credentials :invalid-credentials :invalid-credentials]
             [(bad! "4.4.4.1") (bad! "4.4.4.2") (bad! "4.4.4.3")]))
      (is (= :too-many-attempts
             (error-code #(auth/login! deps {:email "t@example.com" :password password :ip "4.4.4.4"})))))

    (testing "with a Retry-After hint"
      (let [e (try (auth/login! deps {:email "t@example.com" :password password :ip "4.4.4.4"})
                   (catch clojure.lang.ExceptionInfo e e))]
        (is (= (* 15 60) (:retry-after-seconds (ex-data e))))))

    (testing "the window slides"
      (ts/advance! (:clock deps) (Duration/ofMinutes 16))
      (is (some? (:token (auth/login! deps {:email "t@example.com" :password password :ip "4.4.4.4"})))))))

(deftest change-password-test
  (let [deps     (registered! (td/fresh-deps) "c@example.com")
        login!   #(auth/login! deps {:email "c@example.com" :password % :ip "5.5.5.5"})
        current  (:token (login! password))
        other    (:token (login! password))
        identity (auth/authenticate deps current)
        new-pw   "a completely different passphrase"]
    (is (= :wrong-password (error-code #(auth/change-password! deps identity {:current-password "nope" :new-password new-pw}))))
    (is (= :weak-password (error-code #(auth/change-password! deps identity {:current-password password :new-password "short"}))))
    (auth/change-password! deps identity {:current-password password :new-password new-pw})
    (testing "other sessions are signed out; this one stays"
      (is (some? (auth/authenticate deps current)))
      (is (nil? (auth/authenticate deps other))))
    (is (= "Your password was changed" (:subject (td/last-email deps))))
    (is (some? (login! new-pw)))))

(deftest password-reset-test
  (let [deps    (registered! (td/fresh-deps) "r@example.com")
        session (:token (auth/login! deps {:email "r@example.com" :password password :ip "6.6.6.6"}))
        new-pw  "my brand new reset passphrase"]
    (testing "unknown emails get no email (and no error)"
      (let [before (count (email/sent-messages (:email deps)))]
        (is (nil? (auth/request-password-reset! deps {:email "ghost@example.com" :ip "6.6.6.6"})))
        (is (= before (count (email/sent-messages (:email deps)))))))

    (auth/request-password-reset! deps {:email "r@example.com" :ip "6.6.6.6"})
    (let [token (td/link-token deps)]
      (testing "a weak password doesn't use up the token"
        (is (= :weak-password (error-code #(auth/reset-password! deps {:token token :password "short"})))))
      (auth/reset-password! deps {:token token :password new-pw})
      (testing "every session is signed out and the token is spent"
        (is (nil? (auth/authenticate deps session)))
        (is (= :invalid-token (error-code #(auth/reset-password! deps {:token token :password new-pw}))))))

    (testing "only the newest reset link works, and links expire"
      (auth/request-password-reset! deps {:email "r@example.com" :ip "6.6.6.7"})
      (let [older (td/link-token deps)]
        (auth/request-password-reset! deps {:email "r@example.com" :ip "6.6.6.8"})
        (is (= :invalid-token (error-code #(auth/reset-password! deps {:token older :password new-pw}))))
        (let [newest (td/link-token deps)]
          (ts/advance! (:clock deps) (Duration/ofMinutes 61))
          (is (= :invalid-token (error-code #(auth/reset-password! deps {:token newest :password new-pw})))))))))

(deftest delete-expired-test
  (let [deps       (registered! (td/fresh-deps) "d@example.com")
        token      (:token (auth/login! deps {:email "d@example.com" :password password :ip "7.7.7.7"}))
        count-rows #(:n (database/execute-one! (:db deps) [(str "select count(*) as n from " %)]))]
    (auth/logout! deps (auth/authenticate deps token))
    (auth/delete-expired! deps)
    (is (= 0 (count-rows "sessions")))
    (is (= 0 (count-rows "one_time_tokens")) "the used verification token is gone")))
