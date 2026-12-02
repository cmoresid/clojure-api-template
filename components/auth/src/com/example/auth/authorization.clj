(ns com.example.auth.authorization
  "Route-level authorization. Every route declares :auth as one of:

    :public            anyone
    :user              any signed-in user
    :verified          a signed-in user with a verified email
    {:roles #{:admin}} a signed-in user with one of these roles

  Anything else (including a missing :auth) is a bug, so it fails closed with
  a 500. Ownership of individual records is checked in queries, not here.")

(defn- requirement-kind
  [requirement]
  (cond
    (#{:public :user :verified} requirement) requirement
    (and (map? requirement) (set? (:roles requirement))) :roles
    :else :invalid))

(defn- unauthenticated
  []
  (ex-info "Sign in to continue." {:type :error/unauthorized :code :unauthenticated}))

(defn- forbidden
  [message code]
  (ex-info message {:type :error/forbidden :code code}))

(defn authorize
  "Returns nil if `identity` (nil when signed out) meets `requirement`, or throws."
  [requirement identity]
  (let [kind (requirement-kind requirement)]
    (cond
      (= :invalid kind)
      (throw (ex-info "Route has an invalid :auth requirement" {:requirement requirement}))

      (= :public kind)
      nil

      (nil? identity)
      (throw (unauthenticated))

      (and (= :verified kind) (not (:email-verified? identity)))
      (throw (forbidden "Verify your email address first." :email-not-verified))

      (and (= :roles kind) (not (contains? (:roles requirement) (:role identity))))
      (throw (forbidden "You don't have permission to do that." :forbidden)))))
