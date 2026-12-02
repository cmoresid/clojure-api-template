(ns com.example.auth.emails
  "The emails auth sends. Links point at the web app (`app-url`) and carry the
  token in the URL fragment, which browsers never send to servers or put in
  Referer headers.")

(defn verify-email
  [app-url to token]
  {:to      to
   :subject "Confirm your email address"
   :text    (str "Confirm your email address by opening this link:\n\n"
                 app-url "/verify-email#token=" token "\n\n"
                 "The link expires in 24 hours. If you didn't sign up, you can ignore this email.\n")})

(defn already-registered
  [app-url to]
  {:to      to
   :subject "You already have an account"
   :text    (str "Someone tried to sign up with this email address, but you already have an account.\n\n"
                 "If it was you, sign in, or reset your password here:\n\n"
                 app-url "/reset-password\n\n"
                 "If it wasn't you, you can ignore this email.\n")})

(defn reset-password
  [app-url to token]
  {:to      to
   :subject "Reset your password"
   :text    (str "Reset your password by opening this link:\n\n"
                 app-url "/reset-password#token=" token "\n\n"
                 "The link expires in 1 hour. If you didn't ask for this, you can ignore this email.\n")})

(defn password-changed
  [app-url to]
  {:to      to
   :subject "Your password was changed"
   :text    (str "The password for your account was just changed, and other sessions were signed out.\n\n"
                 "If this wasn't you, reset your password now:\n\n"
                 app-url "/reset-password\n")})
