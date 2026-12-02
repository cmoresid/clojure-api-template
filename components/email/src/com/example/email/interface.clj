(ns com.example.email.interface
  "Sending email. The template ships two senders:

   :log    - logs each message (with its body only when :log-bodies? is true,
             because bodies contain secret links). Replace with a real provider
             (SMTP, Resend, Postmark...) by implementing EmailSender.
   :memory - keeps messages in memory, for tests (see `sent-messages`)."
  (:require [com.example.email.core :as core]))

(defn create-sender
  "Creates a sender from config: {:type :log|:memory, :from, :log-bodies?, :async?}.
  With :async? (the default) messages are sent on a small background pool so
  requests don't wait on (or reveal timing through) the provider."
  [config]
  (core/create-sender config))

(defn stop!
  "Stops the background pool, letting queued messages finish."
  [sender]
  (core/stop! sender))

(defn send!
  "Sends `message`: {:to, :subject, :text}."
  [sender message]
  (core/send! sender message))

(defn sent-messages
  "Messages a :memory sender has sent, oldest first."
  [sender]
  (core/sent-messages sender))

(defn clear!
  "Forgets the messages a :memory sender has sent (between tests)."
  [sender]
  (core/clear! sender))
