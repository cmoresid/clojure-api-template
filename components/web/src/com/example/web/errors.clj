(ns com.example.web.errors
  "Maps exceptions to RFC 9457 problem responses (application/problem+json).

  Anywhere in the app, signal a client error with
  `(throw (ex-info \"Note not found\" {:type :error/not-found :code :note-not-found}))`.
  The message becomes `detail`, `:code` a stable machine-readable string, and
  `:errors` (a map of field -> message) is passed through. Anything else is a 500
  with a generic message; the details are only logged."
  (:refer-clojure :exclude [error-handler])
  (:require [io.pedestal.interceptor :refer [interceptor]]
            [io.pedestal.log :as log]))

(def statuses
  "Error :type -> HTTP status."
  {:error/bad-request            400
   :error/validation             400
   :error/unauthorized           401
   :error/forbidden              403
   :error/not-found              404
   :error/conflict               409
   :error/payload-too-large      413
   :error/unsupported-media-type 415
   :error/unprocessable          422
   :error/too-many-requests      429
   :error/service-unavailable    503})

(def ^:private titles
  {400 "Bad Request"
   401 "Unauthorized"
   403 "Forbidden"
   404 "Not Found"
   409 "Conflict"
   413 "Content Too Large"
   415 "Unsupported Media Type"
   422 "Unprocessable Content"
   429 "Too Many Requests"
   500 "Internal Server Error"
   503 "Service Unavailable"})

(defn problem-response
  "Builds a problem+json response."
  [status {:keys [detail code errors headers]}]
  {:status  status
   :headers (merge {"Content-Type" "application/problem+json"} headers)
   :body    (cond-> {:type   "about:blank"
                     :title  (get titles status "Error")
                     :status status}
              detail (assoc :detail detail)
              code (assoc :code (name code))
              errors (assoc :errors errors))})

(defn exception->response
  "Turns an exception into a problem response, logging unexpected ones."
  [^Throwable ex request]
  (let [{:keys [type code errors retry-after-seconds]} (ex-data ex)]
    (if-let [status (statuses type)]
      (problem-response status
                        {:detail  (ex-message ex)
                         :code    code
                         :errors  errors
                         :headers (when retry-after-seconds
                                    {"Retry-After" (str retry-after-seconds)})})
      (do
        (log/error :msg "Unhandled exception"
                   :method (:request-method request)
                   :uri (:uri request)
                   :exception ex)
        (problem-response 500 {:detail "An unexpected error occurred."})))))

(def error-handler
  "Catches anything thrown later in the chain and responds with a problem."
  (interceptor
   {:name  ::error-handler
    :error (fn [context ex]
             ;; Pedestal wraps exceptions; the original is the cause.
             (let [cause (or (:exception (ex-data ex)) ex)]
               (assoc context :response (exception->response cause (:request context)))))}))
