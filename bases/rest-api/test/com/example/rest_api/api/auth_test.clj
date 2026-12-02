(ns com.example.rest-api.api.auth-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [com.example.rest-api.test-system :as ts :refer [password request!]]
            [com.example.test-support.interface :as support])
  (:import (java.time Duration)))

(use-fixtures :once ts/with-system)
(use-fixtures :each ts/reset-state)

(def browser {"origin" "https://app.example.com"})

(deftest register-and-verify-test
  (testing "registration answers the same for new and existing emails"
    (let [first-try  (request! :post "/api/auth/register" {:body {:email "ada@example.com" :password password}})
          second-try (request! :post "/api/auth/register" {:body {:email "ada@example.com" :password password}})]
      (is (= 202 (:status first-try) (:status second-try)))
      (is (= (:body first-try) (:body second-try)))
      (is (= ["Confirm your email address" "You already have an account"] (map :subject (ts/sent-emails))))))

  (testing "the verification link works once"
    (let [token (second (re-find #"#token=(\S+)" (:text (first (ts/sent-emails)))))]
      (is (= 200 (:status (request! :post "/api/auth/verify-email" {:body {:token token}}))))
      (is (= "invalid-token" (get-in (request! :post "/api/auth/verify-email" {:body {:token token}}) [:body :code]))))))

(deftest validation-test
  (testing "bad input gets field-level errors"
    (let [{:keys [status body]} (request! :post "/api/auth/register" {:body {:email "nope" :password ""}})]
      (is (= 400 status))
      (is (= {:email "should be a valid email address" :password "should be at least 1 character"} (:errors body)))))
  (testing "weak passwords get a 422 that says why"
    (let [{:keys [status body]} (request! :post "/api/auth/register" {:body {:email "a@example.com" :password "password"}})]
      (is (= 422 status))
      (is (= {:password "must be at least 15 characters"} (:errors body))))))

(deftest bearer-login-test
  (ts/register! "ada@example.com")
  (let [{:keys [status body headers]} (request! :post "/api/auth/login"
                                                {:body {:email "ada@example.com" :password password :token-delivery "body"}})
        token (:token body)]
    (is (= 200 status))
    (is (nil? (get headers "Set-Cookie")) "body delivery sets no cookie")
    (is (re-matches #"ses_.+" token))

    (testing "the user in responses never includes the password hash"
      (is (= #{:id :email :role :email-verified-at :created-at} (set (keys (:user body))))))

    (testing "the token authenticates"
      (let [me (request! :get "/api/auth/me" {:token token})]
        (is (= 200 (:status me)))
        (is (= "ada@example.com" (get-in me [:body :email])))
        (is (= "user" (get-in me [:body :role])))))

    (testing "logout ends the session"
      (is (= 204 (:status (request! :post "/api/auth/logout" {:token token}))))
      (is (= 401 (:status (request! :get "/api/auth/me" {:token token})))))))

(deftest cookie-login-test
  (ts/register! "bob@example.com")
  (let [response (request! :post "/api/auth/login" {:headers browser
                                                    :body    {:email "bob@example.com" :password password}})
        cookie   (ts/session-cookie response)
        header   (get-in response [:headers "Set-Cookie"])]
    (testing "browsers get a hardened session cookie and no token in the body"
      (is (= 200 (:status response)))
      (is (nil? (get-in response [:body :token])))
      (is (re-find #"^__Host-session=ses_" header))
      (doseq [attribute ["Path=/" "HttpOnly" "Secure" "SameSite=Lax" "Max-Age=2592000"]]
        (is (re-find (re-pattern attribute) header))))

    (testing "the cookie authenticates"
      (is (= 200 (:status (request! :get "/api/auth/me" {:cookie cookie})))))

    (testing "cross-site requests with the cookie are refused (CSRF)"
      (let [{:keys [status body]} (request! :post "/api/notes" {:cookie  cookie
                                                                :headers {"origin" "https://evil.example"}
                                                                :body    {:title "csrf"}})]
        (is (= 403 status))
        (is (= "cross-site-request" (:code body))))
      (is (= 201 (:status (request! :post "/api/notes" {:cookie cookie :headers browser :body {:title "ok"}})))))

    (testing "same-origin requests (e.g. from the docs page) work too"
      (is (= 201 (:status (request! :post "/api/notes" {:cookie  cookie
                                                        :headers {"origin" "http://localhost:8080"}
                                                        :body    {:title "from the docs"}})))))

    (testing "logout clears the cookie"
      (let [response (request! :post "/api/auth/logout" {:cookie cookie :headers browser})]
        (is (= 204 (:status response)))
        (is (re-find #"Max-Age=0" (get-in response [:headers "Set-Cookie"])))
        (is (= 401 (:status (request! :get "/api/auth/me" {:cookie cookie}))))))))

(deftest login-failures-test
  (ts/register! "eve@example.com")
  (testing "wrong passwords and unknown emails get the same answer"
    (let [wrong   (request! :post "/api/auth/login" {:body {:email "eve@example.com" :password "wrong password"}})
          unknown (request! :post "/api/auth/login" {:body {:email "nobody@example.com" :password password}})]
      (is (= 401 (:status wrong) (:status unknown)))
      (is (= (:body wrong) (:body unknown)))))

  (testing "repeated failures are throttled with Retry-After"
    (dotimes [_ 9]
      (request! :post "/api/auth/login" {:body {:email "eve@example.com" :password "wrong password"}}))
    (let [{:keys [status headers body]} (request! :post "/api/auth/login" {:body {:email "eve@example.com" :password password}})]
      (is (= 429 status))
      (is (= "too-many-attempts" (:code body)))
      (is (some? (get headers "Retry-After"))))))

(deftest session-expiry-test
  (let [token (ts/sign-in! "old@example.com")]
    (support/advance! (ts/component :app/clock) (Duration/ofDays 15))
    (is (= 401 (:status (request! :get "/api/auth/me" {:token token}))))))

(deftest passwords-test
  (let [token  (ts/sign-in! "pw@example.com")
        other  (ts/sign-in! "pw@example.com")
        new-pw "another long passphrase here"]
    (testing "changing the password signs out other sessions"
      (is (= 403 (:status (request! :post "/api/auth/change-password"
                                    {:token token :body {:current-password "wrong" :new-password new-pw}}))))
      (is (= 204 (:status (request! :post "/api/auth/change-password"
                                    {:token token :body {:current-password password :new-password new-pw}}))))
      (is (= 200 (:status (request! :get "/api/auth/me" {:token token}))))
      (is (= 401 (:status (request! :get "/api/auth/me" {:token other})))))

    (testing "reset by email signs out everything"
      (is (= 202 (:status (request! :post "/api/auth/password-reset" {:body {:email "pw@example.com"}}))))
      (is (= 202 (:status (request! :post "/api/auth/password-reset" {:body {:email "ghost@example.com"}}))))
      (is (= "Reset your password" (:subject (last (ts/sent-emails)))))
      (is (= 204 (:status (request! :post "/api/auth/password-reset/complete"
                                    {:body {:token (ts/link-token) :password "yet another long passphrase"}}))))
      (is (= 401 (:status (request! :get "/api/auth/me" {:token token})))))))

(deftest logout-everywhere-test
  (let [a (ts/sign-in! "all@example.com")
        b (ts/sign-in! "all@example.com")]
    (is (= 204 (:status (request! :post "/api/auth/logout-everywhere" {:token a}))))
    (is (= 401 (:status (request! :get "/api/auth/me" {:token a}))))
    (is (= 401 (:status (request! :get "/api/auth/me" {:token b}))))))

(deftest resend-verification-test
  (request! :post "/api/auth/register" {:body {:email "late@example.com" :password password}})
  (let [token (get-in (request! :post "/api/auth/login" {:body {:email "late@example.com" :password password :token-delivery "body"}})
                      [:body :token])]
    (is (= 202 (:status (request! :post "/api/auth/verify-email/resend" {:token token}))))
    (is (= 2 (count (filter #(= "Confirm your email address" (:subject %)) (ts/sent-emails)))))
    (is (= 200 (:status (request! :post "/api/auth/verify-email" {:body {:token (ts/link-token)}}))))))
