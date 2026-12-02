# Example API

A template for Clojure HTTP APIs. It runs out of the box, with authentication, an example resource, generated OpenAPI docs and enforced conventions. The only infrastructure it needs is Postgres.

| Concern | Choice |
| --- | --- |
| HTTP and routing | [Pedestal](http://pedestal.io) 0.8 (Jetty 12) |
| Wiring and lifecycle | [Integrant](https://github.com/weavejester/integrant) |
| Configuration | [aero](https://github.com/juxt/aero) |
| Validation at the boundary | [Malli](https://github.com/metosin/malli) |
| Database | Postgres 18, [next.jdbc](https://github.com/seancorfield/next-jdbc), [HoneySQL](https://github.com/seancorfield/honeysql), HikariCP, [Migratus](https://github.com/yogthos/migratus) |
| API docs | OpenAPI 3.1 generated from the routes, rendered by [Stoplight Elements](https://github.com/stoplightio/elements) |
| Auth | Email + password (argon2id), opaque server-side sessions via cookie or Bearer token |
| Structure | [Polylith](https://polylith.gitbook.io/polylith) |
| Tooling | babashka tasks, cljfmt, clj-kondo, `poly check`, GitHub Actions |

## Getting started

You need Java 25, the Clojure CLI and babashka. `mise install` installs the versions pinned in `mise.toml`. You also need Docker for the local Postgres.

```sh
bb db:up     # Postgres on localhost:5433 with app_dev and app_test databases
bb run       # the API on http://localhost:8080; docs at http://localhost:8080/docs
bb check     # format check, lint, Polylith check and every test (what CI runs)
```

For REPL-driven work, run `bb dev`, connect your editor to the nREPL, then:

```clojure
(go)      ; start the system
(reset)   ; reload changed code and restart
(halt)
(promote-to-admin! "you@example.com")
```

In development, emails (verification and reset links) are written to the log.

### Starting a new project from this template

```sh
cp -r reportyy-api-template my-api && cd my-api
rm -rf .git && git init
bb rename com.acme.myapi    # replaces com.example and moves the source folders
bb check
```

Then change the title in `bases/rest-api/src/com/acme/myapi/rest_api/api/docs.clj`, update this README, and delete the `note` component if you don't want the example.

## How it's organised

This is a [Polylith](https://polylith.gitbook.io/polylith) workspace. Code lives in small *bricks*, and a brick can only use another brick's `interface` namespace. `poly check` enforces this, so the layering can't erode.

```
bases/rest-api/            the HTTP API: config, Integrant system, routes and handlers
  resources/rest-api/config.edn    all configuration, per profile
  src/.../rest_api/
    system.clj             Integrant components (the only place things are wired together)
    http.clj               the interceptor chain
    routes.clj             every route module
    session.clj            reading the session token, setting the cookie
    api/*.clj              route modules: schemas, handlers, route data
components/
  web/                     route data -> Pedestal, coercion, problem+json errors, JSON, headers, CSRF
  openapi/                 route data -> OpenAPI 3.1, the docs page
  auth/                    passwords, sessions, one-time tokens, throttling, authorization
  user/  note/             domain components (note is the example)
  database/                connection pool, query helpers, migrations (resources/database/migrations)
  email/                   the EmailSender (logs in dev; memory in tests)
  config/                  reads aero config
  test-support/            test database and clock helpers (test-only)
projects/api/              the deployable: which bricks go into the uberjar
development/src/user.clj   REPL helpers
```

Every component has the same shape: `interface.clj` (the public functions, with docstrings) → `core.clj` (logic) → `store.clj` (HoneySQL queries). Components don't know about HTTP or Integrant. Their functions take their dependencies, such as `db` or a `deps` map, as the first argument.

### One route definition drives everything

A route is plain data. The same map drives routing, authorization, request validation and coercion, response filtering, and the OpenAPI docs, so the docs can't drift from the behaviour:

```clojure
{:path       "/api/notes/:id"
 :method     :get
 :name       :notes/get
 :summary    "Get a note"
 :tags       ["Notes"]
 :auth       :user                        ; :public | :user | :verified | {:roles #{:admin}}
 :parameters {:path [:map [:id :uuid]]}  ; also :query and :body
 :responses  {200 {:description "The note" :body #'Note}
              404 {:description "Not found" :body web/Problem}}
 :handler    get-note}
```

- **Schemas** are [Malli](https://github.com/metosin/malli) data. Constraints like `[:string {:min 1 :max 200}]` both validate and appear in the docs. Refer to a named schema through its var (`#'Note`), and the docs show it as a reusable component.
- **Requests** are validated against `:parameters`. Bodies must match exactly (unknown keys get a 400), and unknown query parameters are ignored. Handlers get coerced values in `(:parameters request)`.
- **Responses** go through the schema for their status. Keys the schema doesn't declare are **stripped**, so internal fields such as `password_hash` can't leak. An undocumented status is a bug and becomes a 500.
- **Errors**: throw `(ex-info "Note not found." {:type :error/not-found :code :note-not-found})` from anywhere. The client gets an [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) `application/problem+json` response with `detail`, a stable `code` and, for validation, per-field `errors`. Anything unexpected is a 500 with a generic message, and the details are only logged.
- **JSON** is camelCase on the wire and kebab-case in Clojure.

### Adding an endpoint

1. **Migration**: run `bb db:create-migration add-widgets`, then write the `up` and `down` SQL. Separate statements with `--;;`.
2. **Component**: run `clojure -M:poly create component name:widget`, then add `interface.clj`, `core.clj` and `store.clj`, modelled on `components/note`. Add it to `deps.edn` (`:dev`), `projects/api/deps.edn` and the root `:test` paths.
3. **Routes**: add `bases/rest-api/src/.../api/widgets.clj` with schemas, handlers and a `routes` vector, modelled on `api/notes.clj`, and add it to `routes.clj`.
4. **Tests**: component tests against the test database (see `note/interface_test.clj`) and HTTP tests through the whole stack (see `rest_api/api/notes_test.clj`).

## Authentication and security

**Sessions.** Login creates a server-side session and returns an opaque 256-bit token. Only its SHA-256 hash is stored. Browsers receive it as a `__Host-session` cookie (HttpOnly, Secure, SameSite=Lax). API clients send `"tokenDelivery": "body"` and use `Authorization: Bearer <token>`. Every request looks the session up, so logout, logout-everywhere, password changes and resets take effect immediately. Sessions expire after 14 days idle (sliding) and 30 days at most.

**Passwords.** Passwords are hashed with argon2id (64 MiB, t=2) and rehashed on login if the parameters change. The policy follows NIST SP 800-63B-4: at least 15 characters, at most 128, no composition rules, and a blocklist of common passwords.

**No account enumeration.** Registration and password-reset requests always answer 202. If an email is already registered, its owner gets an "you already have an account" email instead. Login failures look identical, and the server runs a dummy argon2 check when the email is unknown so the timing matches too.

**Throttling.** Login failures, registrations and reset requests are limited per email and per IP over a 15-minute window, with a 429 and a `Retry-After` header. This is stored in Postgres; no Redis. Keys are hashed. An edge or WAF rate limit is still recommended.

**Email links.** Verification (24h) and reset (1h) tokens are single-use and hashed at rest, and issuing a new one invalidates the old ones. They travel in the URL fragment, which never reaches servers or `Referer` headers. A reset signs out every session.

**CSRF.** Unsafe requests that don't use a Bearer token must come from an allowed origin. The check uses `Origin`, falling back to `Sec-Fetch-Site`, and backs up the SameSite cookie. CORS (with credentials) is only enabled for the configured app origins.

**Headers.** Every response gets HSTS, `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, COOP/CORP, `Cache-Control: no-store` and `Content-Security-Policy: default-src 'none'`. The docs page gets its own CSP that allows only the pinned Elements assets, which are also checked with Subresource Integrity.

**Other limits.** Request bodies are capped at 1 MiB. Production config comes from environment variables, and the app refuses to start if a required one is missing.

**Authorization.** Each route declares `:auth`. A missing or unknown value fails closed with a 500. Record ownership is enforced in queries: another user's note returns 404, not 403.

## Configuration

Everything is in `bases/rest-api/resources/rest-api/config.edn`. `APP_ENV` picks the profile (`dev`, `test` or `prod`).

| Variable | Needed in prod | Default |
| --- | --- | --- |
| `DATABASE_URL` | yes | JDBC URL, e.g. `jdbc:postgresql://host:5432/db?user=..&password=..` |
| `PUBLIC_URL` | yes | Where the API is served, e.g. `https://api.example.com` |
| `APP_URL` | yes | The web app (links in emails point here; its origin may call the API) |
| `PORT` | | `8080` |
| `ALLOWED_ORIGINS` | | Extra browser origins, comma-separated |
| `TRUST_PROXY` | | `false`; set `true` only behind one reverse proxy that sets `X-Forwarded-For` |
| `DOCS_ENABLED` | | `true` |
| `DB_POOL_SIZE` | | `10` |
| `MIGRATE_ON_START` | | `true` |
| `EMAIL_FROM` | | `Example <no-reply@example.com>` |

**Email in production.** The template ships a log-only sender. Before launch, implement `EmailSender` in `components/email` for your provider (SMTP, Resend, Postmark, …) and select it in the config.

## Deploying

`bb uberjar` builds `projects/api/target/api.jar`. Run it with `APP_ENV=prod java -jar api.jar` and the variables above. Migrations run on start unless `MIGRATE_ON_START=false`. Health checks are `GET /health` (liveness) and `GET /health/ready` (database reachable).

## Tasks

Run `bb tasks` to list them all. The main ones:

| Task | |
| --- | --- |
| `bb dev` / `bb run` | REPL / run the API |
| `bb db:up` / `bb db:down` | Local Postgres |
| `bb db:create-migration <name>` | New migration files |
| `bb test` | All tests (`poly test :all`) |
| `bb fmt` / `bb fmt-check` | cljfmt |
| `bb lint` | clj-kondo, zero warnings allowed |
| `bb poly:check` / `bb poly:info` | Polylith rules / workspace overview |
| `bb check` | Everything CI runs |
| `bb hooks:install` | Pre-commit hook (fmt-check + lint) |
| `bb lint:init` | Import clj-kondo configs after adding a library |
| `bb outdated` | Outdated dependencies |
| `bb uberjar` | Build the jar |

Polylith needs at least one git commit, so `bb poly:check` and `bb test` work once the repository has one.
