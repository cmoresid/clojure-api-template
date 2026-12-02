(ns com.example.web.interface-test
  (:require [clojure.test :refer [deftest is testing]]
            [com.example.web.interceptors :as interceptors]
            [com.example.web.interface :as web]))

(def Widget
  [:map
   [:id :uuid]
   [:name [:string {:min 1 :max 10}]]])

(def CreateWidget
  [:map
   [:name [:string {:min 1 :max 10}]]
   [:size {:optional true} [:enum :small :large]]
   [:made-by {:optional true} web/Email]])

(def widget-id #uuid "0193a0b4-0000-7000-8000-000000000001")

(def routes
  [{:path       "/widgets/:id"
    :method     :get
    :name       :widgets/get
    :auth       :public
    :parameters {:path  [:map [:id :uuid]]
                 :query [:map [:verbose {:optional true} :boolean]]}
    :responses  {200 {:description "A widget" :body #'Widget}}
    :handler    (fn [{:keys [parameters]}]
                  {:status 200
                   :body   {:id     (get-in parameters [:path :id])
                            :name   (if (get-in parameters [:query :verbose]) "verbose" "w")
                            :secret "internal only"}})}
   {:path       "/widgets"
    :method     :post
    :name       :widgets/create
    :auth       :user
    :parameters {:body #'CreateWidget}
    :responses  {201 {:description "Created" :body #'CreateWidget}}
    :handler    (fn [{:keys [parameters]}]
                  {:status 201 :body (:body parameters)})}
   {:path      "/broken"
    :method    :get
    :name      :broken
    :auth      :public
    :responses {200 {:description "OK"}}
    :handler   (fn [_] {:status 418 :body {}})}
   {:path      "/boom"
    :method    :get
    :name      :boom
    :auth      :public
    :responses {200 {:description "OK"}}
    :handler   (fn [_] (throw (RuntimeException. "secret database detail")))}])

(defn- authorize
  [requirement request]
  (when (and (= :user requirement)
             (not= "Bearer good" (get-in request [:headers "authorization"])))
    (throw (ex-info "Sign in first." {:type :error/unauthorized :code :unauthenticated}))))

(def connector
  (web/create-connector
   {:host         "localhost"
    :port         0
    :interceptors (concat [web/request-log
                           web/security-headers
                           web/json-response
                           web/error-handler
                           web/not-found
                           web/query-params
                           (web/origin-check #{"https://app.example.com"})
                           (web/json-body 200)
                           (web/inject-deps {})]
                          (web/router-interceptors routes {:authorize authorize}))}))

(defn- request
  [method url & {:as opts}]
  (let [response (web/response-for connector method url opts)]
    (cond-> response
      (seq (:body response)) (update :body web/decode-json))))

(def ^:private authed {"authorization" "Bearer good" "content-type" "application/json"})

(deftest routing-and-coercion-test
  (testing "path and query parameters are coerced; undeclared response keys are stripped"
    (let [{:keys [status body headers]} (request :get (str "/widgets/" widget-id "?verbose=true"))]
      (is (= 200 status))
      (is (= {:id (str widget-id) :name "verbose"} body))
      (is (= "application/json" (get headers "Content-Type")))))

  (testing "invalid path parameters are a 400 with field errors"
    (let [{:keys [status body]} (request :get "/widgets/not-a-uuid")]
      (is (= 400 status))
      (is (= {:id "should be a uuid"} (:errors body)))))

  (testing "unknown routes are a problem+json 404"
    (let [{:keys [status headers body]} (request :get "/nope")]
      (is (= 404 status))
      (is (= "application/problem+json" (get headers "Content-Type")))
      (is (= "no-such-endpoint" (:code body))))))

(deftest body-test
  (testing "bodies are camelCase on the wire and kebab-case inside"
    (let [{:keys [status body]} (request :post "/widgets"
                                         :headers authed
                                         :body "{\"name\":\"bolt\",\"size\":\"small\",\"madeBy\":\"a@b.co\"}")]
      (is (= 201 status))
      (is (= {:name "bolt" :size "small" :made-by "a@b.co"} body))))

  (testing "validation errors name each field, never echoing values"
    (let [{:keys [status body]} (request :post "/widgets"
                                         :headers authed
                                         :body "{\"name\":\"far too long\",\"size\":\"huge\",\"madeBy\":\"x\",\"extra\":1}")]
      (is (= 400 status))
      (is (= {:extra   "is not allowed"
              :made-by "should be a valid email address"
              :name    "should be at most 10 characters"
              :size    "should be one of: small, large"}
             (:errors body)))))

  (testing "error field names are camelCase on the wire"
    (is (re-find #"\"madeBy\":\"should be a valid email address\""
                 (:body (web/response-for connector :post "/widgets"
                                          {:headers authed :body "{\"name\":\"x\",\"madeBy\":\"x\"}"})))))

  (testing "missing, malformed, oversized and non-JSON bodies"
    (is (= {:body "is required"} (:errors (:body (request :post "/widgets" :headers authed)))))
    (is (= "malformed-json" (:code (:body (request :post "/widgets" :headers authed :body "{nope"))))))
  (is (= 413 (:status (request :post "/widgets" :headers authed :body (str "{\"name\":\"" (apply str (repeat 300 "x")) "\"}")))))
  (is (= 415 (:status (request :post "/widgets"
                               :headers {"authorization" "Bearer good" "content-type" "text/plain"}
                               :body "name=bolt")))))

(deftest authorization-test
  (testing "the authorize function runs before coercion"
    (let [{:keys [status body]} (request :post "/widgets" :headers {"content-type" "application/json"} :body "{}")]
      (is (= 401 status))
      (is (= "unauthenticated" (:code body))))))

(deftest csrf-test
  (testing "cross-site unsafe requests are rejected unless they use a Bearer token"
    (is (= 403 (:status (request :post "/widgets"
                                 :headers {"content-type" "application/json" "origin" "https://evil.example"}
                                 :body "{\"name\":\"x\"}"))))
    (is (= 403 (:status (request :post "/widgets"
                                 :headers {"content-type" "application/json" "sec-fetch-site" "cross-site"}
                                 :body "{\"name\":\"x\"}"))))
    (is (= 201 (:status (request :post "/widgets"
                                 :headers (assoc authed "origin" "https://evil.example")
                                 :body "{\"name\":\"x\"}")))))
  (testing "allowed origins and safe methods pass"
    (is (not (interceptors/cross-site-request?
              {:request-method :post :headers {"origin" "https://app.example.com"}}
              #{"https://app.example.com"})))
    (is (not (interceptors/cross-site-request?
              {:request-method :get :headers {"origin" "https://evil.example"}}
              #{"https://app.example.com"})))))

(deftest errors-and-headers-test
  (testing "undocumented statuses are bugs (500), and 500s don't leak details"
    (let [{:keys [status body]} (request :get "/broken")]
      (is (= 500 status))
      (is (= "An unexpected error occurred." (:detail body))))
    (is (= "An unexpected error occurred." (:detail (:body (request :get "/boom"))))))

  (testing "security headers and a request id on every response"
    (let [{:keys [headers]} (request :get "/nope" :headers {"x-request-id" "abc-123"})]
      (is (= "nosniff" (get headers "X-Content-Type-Options")))
      (is (= "default-src 'none'; frame-ancestors 'none'" (get headers "Content-Security-Policy")))
      (is (= "no-store" (get headers "Cache-Control")))
      (is (= "abc-123" (get headers "X-Request-Id"))))
    (is (not= "bad id!" (get-in (request :get "/nope" :headers {"x-request-id" "bad id!"})
                                [:headers "X-Request-Id"])))))

(deftest cors-test
  (let [cors    (web/cors #{"https://app.example.com"})
        run     (fn [req]
                  (let [entered ((:enter cors) {:request req})]
                    (:response ((:leave cors) (update entered :response #(or % {:status 200 :headers {}}))))))
        allowed {"origin" "https://app.example.com"}]
    (testing "allowed origins get CORS headers, with credentials"
      (let [{:keys [headers]} (run {:request-method :get :headers allowed})]
        (is (= "https://app.example.com" (get headers "Access-Control-Allow-Origin")))
        (is (= "true" (get headers "Access-Control-Allow-Credentials")))
        (is (= "Origin" (get headers "Vary")))))
    (testing "preflights from allowed origins are answered"
      (let [{:keys [status headers]} (run {:request-method :options
                                           :headers        (assoc allowed "access-control-request-method" "POST")})]
        (is (= 204 status))
        (is (some? (get headers "Access-Control-Allow-Methods")))))
    (testing "other origins get no CORS headers (and aren't blocked here)"
      (let [{:keys [status headers]} (run {:request-method :get :headers {"origin" "https://evil.example"}})]
        (is (= 200 status))
        (is (nil? (get headers "Access-Control-Allow-Origin")))))
    (is (nil? (web/cors #{})))))

(deftest helpers-test
  (is (= "abc" (web/cookie {:headers {"cookie" "a=1; session=abc; b=2"}} "session")))
  (is (nil? (web/cookie {:headers {}} "session")))
  (is (= "s=v; Path=/; Max-Age=60; HttpOnly; SameSite=Lax; Secure"
         (web/set-cookie-header {:name "s" :value "v" :max-age-seconds 60 :secure? true})))
  (is (= "10.0.0.1" (web/client-ip {:remote-addr "10.0.0.1" :headers {"x-forwarded-for" "1.1.1.1"}} false)))
  (is (= "2.2.2.2" (web/client-ip {:remote-addr "10.0.0.1" :headers {"x-forwarded-for" "1.1.1.1, 2.2.2.2"}} true))))
