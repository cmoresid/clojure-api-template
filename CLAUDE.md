# CLAUDE.md

Guidance for AI agents (and humans) working in this repository. README.md explains the architecture, auth model and configuration. Read it first.

## Commands

Everything goes through babashka (`bb tasks` lists them). Tool versions are pinned in `mise.toml`.

| Command | What it does |
| --- | --- |
| `bb db:up` | Start Postgres in Docker (localhost:5433; `app_dev`, `app_test`). Tests need it. |
| `bb dev` | Start an nREPL (writes `.nrepl-port`). Run it in the background as an agent. |
| `bb run` | Run the API on :8080 (docs at `/docs`). |
| `bb test` | All tests (`poly test :all`). Needs Postgres and at least one git commit. |
| `bb fmt` / `bb fmt-check` | Format with cljfmt / fail on drift. |
| `bb lint` | clj-kondo. **Zero warnings**: the build fails on any. |
| `bb poly:check` | Polylith rules (bricks only use other bricks' `interface`). |
| `bb check` | fmt-check + lint + poly:check + test. Run before finishing. |
| `bb db:create-migration <name>` | New up/down migration files. |
| `bb lint:init` | Re-import clj-kondo configs after adding a library. |

Point tests at another database with `TEST_DATABASE_URL`, and dev at one with `DATABASE_URL` (JDBC URLs).

## Working with the REPL

In the `user` namespace (`development/src/user.clj`): `(go)`, `(reset)`, `(halt)`, `(migrate)`, `(rollback)`, `(create-migration "x")`, `(promote-to-admin! "email")`. The running components are in `integrant.repl.state/system`, e.g. `(:app/db integrant.repl.state/system)`. After editing a file, reload it (`(require 'the.ns :reload)`) or `(reset)`.

**Rule: anything you checked in the REPL must also be covered by a test before the work is done.**

## Architecture rules

- **Polylith.** Code lives in `components/*` and `bases/rest-api`. A brick may require only another brick's `com.example.<brick>.interface` namespace (a brick's own tests may require its internal namespaces). Expose new functions by adding a delegating `defn` with a docstring to `interface.clj`. `poly check` fails otherwise.
- **Component shape:** `interface.clj` → `core.clj` (logic) → `store.clj` (HoneySQL maps only, no execution). Components know nothing about HTTP or Integrant. Pass dependencies explicitly as the first argument: `db`, or `deps` (`{:db :clock :email :auth-config :http-config}`). No global state.
- **Integrant** components are defined only in `bases/rest-api/src/.../system.clj`, and configured in `bases/rest-api/resources/rest-api/config.edn` for every profile. Production values come from `#env`; add required ones to `RequiredConfig` in `system.clj`.
- **Routes are data** (see `api/notes.clj`). Every route must have `:name`, `:summary`, `:tags`, `:auth` and `:responses`; `docs_test.clj` checks this. Every status a handler returns must be in `:responses`, or it becomes a 500. Wire schemas are Malli data defined with `def`, and live with the routes (or in `rest_api/schemas.clj` if shared). Use kebab-case keys; the wire is camelCase. Reference named schemas through their var (`#'Note`) so the docs show them as components; `web/Email`, `web/Timestamp`, `web/Problem` and `web/describe` cover the common cases. Path and query parameters are `[:map ...]` schemas.
- **Errors:** throw `(ex-info "Human message." {:type :error/not-found :code :thing-not-found})`. The `:type` values and their statuses are in `components/web/src/.../errors.clj`. Codes are kebab-case keywords, stable once released. Never put secrets or submitted values in messages.
- **Authorization:** declare `:auth` on the route (`:public`, `:user`, `:verified`, `{:roles #{:admin}}`). Scope queries by `user-id` for ownership, and return 404 rather than 403 for other users' records.
- **Time:** use `(Instant/now (:clock deps))`, never `Instant/now` with no clock, so tests can control time. Store `timestamptz`; it reads back as `java.time.Instant`.
- **Transactions:** `(database/with-transaction [tx db] ...)`, and pass `tx` (or `(assoc deps :db tx)`) down. Send emails after the transaction commits.
- **Migrations:** in `components/database/resources/database/migrations/`. Always write a working `down`, separate statements with `--;;`, and never edit a merged migration. Ids are UUIDv7 (`DEFAULT uuidv7()`).
- **No new infrastructure** (Redis, queues, etc.) without asking. Postgres can do it.

## Security rules

- Never log or return secrets: passwords, tokens, password hashes. Response schemas strip undeclared keys; keep it that way by declaring only what clients need.
- Store only SHA-256 hashes of tokens (see `auth/tokens.clj`).
- Auth endpoints must not reveal whether an account exists (same status, body and timing).
- New unsafe endpoints get CSRF protection automatically (`web/origin-check`). Don't bypass it.
- Don't loosen `Content-Security-Policy` or other default headers without asking.

## Testing

- Tests mirror the source: `components/x/test/com/example/x/..._test.clj`, `bases/rest-api/test/...`.
- **Unit tests** cover pure functions. Prefer pulling logic out of IO so it can be tested this way.
- **Component integration tests** use a real Postgres: `(use-fixtures :once ts/with-test-db)` and `(use-fixtures :each ts/truncate!)` from `com.example.test-support.interface`. Use `ts/mutable-clock` + `ts/advance!` for anything time-based.
- **HTTP tests** go through the whole interceptor chain with no network: `com.example.rest-api.test-system` (`with-system`, `reset-state`, `request!`, `sign-in!`, `register!`, `make-admin!`, `sent-emails`, `link-token`).

## Style

- `bb fmt` decides formatting. Maps and `let` bindings are aligned.
- kebab-case names, `!` for side effects, `?` for predicates. Small functions with docstrings on public ones.
- Use the aliases clj-kondo enforces: `m` (malli.core), `me`, `mt`, `mu`, `json-schema`, `sql`, `jdbc`, `ig`, `log`, `str`, `io`.
- Don't add dependencies without asking. Check what's already on the classpath.
- Conventional commits: `feat:`, `fix:`, `chore:`, `refactor:`, `test:`, `docs:`.
