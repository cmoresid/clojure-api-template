(ns com.example.test-support.clock
  (:import (java.time Clock Duration Instant ZoneOffset)))

(defn mutable-clock
  ^Clock [^Instant instant]
  (let [now (atom instant)]
    (proxy [Clock clojure.lang.IDeref] []
      (getZone [] ZoneOffset/UTC)
      (withZone [_zone] this)
      (instant [] @now)
      (deref [] now))))

(defn advance!
  [clock ^Duration duration]
  (swap! @clock #(.plus ^Instant % duration)))

(defn set-instant!
  [clock ^Instant instant]
  (reset! @clock instant))
