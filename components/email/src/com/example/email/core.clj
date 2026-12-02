(ns com.example.email.core
  (:require [io.pedestal.log :as log])
  (:import (java.util.concurrent ArrayBlockingQueue ExecutorService ThreadPoolExecutor
                                 ThreadPoolExecutor$DiscardOldestPolicy TimeUnit)))

(defprotocol EmailSender
  (deliver! [this message] "Delivers one message: {:from :to :subject :text}."))

(defrecord LogSender [log-bodies?]
  EmailSender
  (deliver! [_ {:keys [to subject text]}]
    (if log-bodies?
      (log/info :msg "Email (log sender)" :to to :subject subject :text text)
      (log/info :msg "Email (log sender, body hidden)" :to to :subject subject))))

(defrecord MemorySender [messages]
  EmailSender
  (deliver! [_ message]
    (swap! messages conj message)))

(defn- bounded-executor
  ^ExecutorService []
  ;; Two threads, a bounded queue; if the queue fills, the oldest message is dropped
  ;; rather than letting requests pile up.
  (ThreadPoolExecutor. 2 2 0 TimeUnit/MILLISECONDS (ArrayBlockingQueue. 1000)
                       (ThreadPoolExecutor$DiscardOldestPolicy.)))

(defn create-sender
  [{:keys [type from log-bodies? async?] :or {async? true}}]
  {:from     from
   :delivery (case type
               :log (->LogSender (boolean log-bodies?))
               :memory (->MemorySender (atom [])))
   :executor (when async? (bounded-executor))})

(defn stop!
  [{:keys [^ExecutorService executor]}]
  (when executor
    (.shutdown executor)
    (.awaitTermination executor 10 TimeUnit/SECONDS)))

(defn- deliver-safely!
  [delivery message]
  (try
    (deliver! delivery message)
    (catch Exception e
      (log/error :msg "Failed to send email" :to (:to message) :subject (:subject message) :exception e))))

(defn send!
  [{:keys [from delivery ^ExecutorService executor]} message]
  (let [message (assoc message :from from)]
    (if executor
      (.execute executor ^Runnable #(deliver-safely! delivery message))
      (deliver-safely! delivery message))
    nil))

(defn sent-messages
  [{:keys [delivery]}]
  @(:messages delivery))

(defn clear!
  [{:keys [delivery]}]
  (reset! (:messages delivery) []))
