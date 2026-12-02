(ns com.example.openapi.docs-page
  "An HTML page that renders the OpenAPI document with Stoplight Elements.
  The assets are pinned to an exact version and checked with Subresource
  Integrity. To upgrade, change the version and recompute both hashes:
    curl -sL <url> | openssl dgst -sha384 -binary | openssl base64 -A"
  (:require [clojure.string :as str]))

(def ^:private elements-version "9.0.29")
(def ^:private cdn (str "https://cdn.jsdelivr.net/npm/@stoplight/elements@" elements-version))
(def ^:private script-integrity "sha384-enyjBaVmV00WFIo0D7AIVgtZ/4x0idVNWHotG8WUpvQo9HXgMSGAAW2YEOpiJTpP")
(def ^:private styles-integrity "sha384-iVQBHadsD+eV0M5+ubRCEVXrXEBj+BqcuwjUwPoVJc0Pb1fmrhYSAhL+BFProHdV")

(def content-security-policy
  "Only the pinned Elements assets may load; API calls (\"Try it\") go to this origin."
  (str/join "; " ["default-src 'none'"
                  "script-src https://cdn.jsdelivr.net"
                  "style-src https://cdn.jsdelivr.net 'unsafe-inline'"
                  "font-src https://cdn.jsdelivr.net data:"
                  "img-src 'self' data:"
                  "connect-src 'self'"
                  "worker-src blob:"
                  "base-uri 'none'"
                  "form-action 'none'"
                  "frame-ancestors 'none'"]))

(defn- escape-html
  [s]
  (str/escape (str s) {\& "&amp;" \< "&lt;" \> "&gt;" \" "&quot;" \' "&#39;"}))

(defn html
  [{:keys [title spec-url]}]
  (str "<!doctype html>
<html lang=\"en\">
<head>
  <meta charset=\"utf-8\">
  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">
  <title>" (escape-html title) "</title>
  <script src=\"" cdn "/web-components.min.js\" integrity=\"" script-integrity "\" crossorigin=\"anonymous\"></script>
  <link rel=\"stylesheet\" href=\"" cdn "/styles.min.css\" integrity=\"" styles-integrity "\" crossorigin=\"anonymous\">
  <style>html, body { height: 100%; margin: 0; }</style>
</head>
<body>
  <elements-api apiDescriptionUrl=\"" (escape-html spec-url) "\" router=\"hash\" layout=\"sidebar\" tryItCredentialsPolicy=\"same-origin\"></elements-api>
</body>
</html>
"))
