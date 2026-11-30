<p align="center"><img src="./assets/readme-banner.svg" alt="SecureBank: passwordless authentication. Passkey (WebAuthn) sign-in service with rotating, hashed sessions" width="100%"></p>

<p align="center"><a href="https://securebank-pink.vercel.app"><img alt="Live demo: securebank-pink.vercel.app" src="https://img.shields.io/badge/Live%20demo-securebank--pink.vercel.app-111A2E?style=flat-square&labelColor=0B1220"></a></p>

SecureBank is a passwordless sign-in service built on WebAuthn passkeys. It has a Spring Boot API (`auth-service/`) and a React client (`frontend/`).

> **Status:** personal engineering project. It has not been independently audited or certified, so do not treat it as a production banking product. This repository is named `TallyBrewers`; the project inside it is SecureBank.

[Problem](#problem) · [Features](#features) · [Architecture](#architecture) · [Tech stack](#tech-stack) · [Demo](#demo) · [Getting started](#getting-started) · [Testing](#testing) · [Known limitations](#known-limitations) · [Security](#security) · [Contributing](#contributing) · [License](#license) · [Contributors](#contributors)

## Problem

Password sign-in is exposed to phishing, reuse and database leaks. SecureBank explores a sign-in flow that uses only passkeys, keeps access tokens short-lived, rotates refresh tokens, and offers an account recovery path that does not fall back to a password.

## Features

**Sign-in**
- Passkey registration and sign-in with the Yubico `webauthn-server-core` library (attestation and assertion verification).
- QR sign-in from another device (`QrLoginController`).
- Step-up sign-in on a new device: if the account has no audit history for the browser's user agent, `/login/verify` issues no session and emails a 6-digit code instead. `/login/step-up` checks the code and then issues the session. Pending challenges are kept in memory (`StepUpChallengeStore`), expire after 10 minutes and allow 5 attempts.
- Account recovery: email verification plus one of 10 one-time recovery codes, stored as BCrypt hashes.

**Sessions**
- JWT access tokens, 15 minutes by default.
- A refresh token stored as a hash in PostgreSQL and replaced on each refresh. It is sent in a `refresh_token` cookie that is `HttpOnly`, `Secure` and `SameSite=None`. Its lifetime and the cookie's `Max-Age` both come from `JWT_REFRESH_TTL_MINUTES` (default 15 minutes).
- Signed-in users can list and revoke their sessions (`SessionController`).

**Protection**
- CSRF protection with Spring Security's cookie token (`XSRF-TOKEN`), which the client echoes in the `X-XSRF-TOKEN` header. The public bootstrap endpoints listed in `PUBLIC_ENDPOINTS` (`SecurityConfig`) are exempt.
- Rate limiting: in-memory fixed window, by default 10 requests per 60 seconds per endpoint and client IP (`securebank.rate-limit`). Resending the verification email is keyed by email address instead of IP.

**Operations**
- Housekeeping: an hourly scheduled job removes expired sessions and verification tokens (`DatabaseCleanupScheduler`).
- Email delivery: SMTP by default, or the Brevo HTTP API (`SECUREBANK_MAIL_PROVIDER=brevo-http`) where SMTP ports are blocked.
- API docs: Swagger UI at `/swagger-ui/index.html` when the backend is running.
- Schema migrations with Flyway (`V1` to `V4`).

## Architecture

```mermaid
flowchart TD
    Browser["Browser<br/>React SPA"]
    Filters["Spring Security filter chain<br/>CSRF, JwtAuthenticationFilter"]
    Controllers["Controllers<br/>Registration, PasskeyRegistration, Login,<br/>QrLogin, Recovery, Session"]
    Limiter["FixedWindowRateLimiter<br/>in memory"]
    Services["Application services"]
    WebAuthn["WebAuthn verification<br/>Yubico RelyingParty"]
    Repos["JPA repositories"]
    DB["PostgreSQL<br/>Flyway V1 to V4"]
    Mail["Mail sender<br/>SMTP or Brevo HTTP"]
    Cleanup["Hourly cleanup job"]
    Swagger["Swagger UI"]

    Browser -->|"REST + cookies"| Filters
    Browser --> Swagger
    Filters --> Controllers
    Controllers --> Limiter
    Controllers --> Services
    Services -->|"resend check"| Limiter
    Services --> WebAuthn
    Services --> Repos
    Services --> Mail
    WebAuthn --> Repos
    Cleanup --> Repos
    Repos --> DB
```

### Project structure

All backend code lives under `auth-service/src/main/java/com/securebank/auth/`:

- `config/SecurityConfig.java` builds the filter chain (CSRF cookie repository, CORS, security headers) and registers `security/JwtAuthenticationFilter.java`.
- `api/` holds the REST controllers. Rate-limited endpoints call the `application/RateLimiter` interface, implemented by `infrastructure/ratelimit/FixedWindowRateLimiter.java`. The verification-email resend check runs in `RegistrationService`.
- `application/` holds the services (`RegistrationService`, `PasskeyRegistrationService`, `LoginService`, `RecoveryService`, `RecoveryCodeService`, `EmailVerificationService`), `StepUpChallengeStore` and `DatabaseCleanupScheduler`.
- `infrastructure/` holds the Yubico `RelyingParty` setup (`webauthn/WebAuthnConfig.java`), JWT signing (`jwt/JwtTokenProvider.java`), JPA repositories (`persistence/`) and the two mail senders (`email/SmtpEmailSender.java`, `email/BrevoHttpEmailSender.java`).
- Migrations are in `auth-service/src/main/resources/db/migration/`. The React client is in `frontend/`.

Further documentation:

- [SYSTEM_ARCHITECTURE.md](SYSTEM_ARCHITECTURE.md): class layout, package boundaries, components.
- [DATA_FLOW.md](DATA_FLOW.md): sequence diagrams for registration, sign-in, session refresh and recovery.
- [API.md](API.md): request and response formats, headers, status codes.
- [DATABASE.md](DATABASE.md): schema, constraints, indexes, cleanup rules.
- [SECURITY.md](SECURITY.md): threat model and the controls the code implements.
- [DEPLOYMENT.md](DEPLOYMENT.md): Railway, Vercel and Neon setup.
- [CHANGELOG.md](CHANGELOG.md): change history.

## Tech stack

| Layer | Technology |
| --- | --- |
| Backend | Java 21, Spring Boot 3.5, Spring Security, Spring Data JPA |
| Passkeys | Yubico `webauthn-server-core` 2.9 |
| Tokens | Auth0 `java-jwt` 4.4 |
| Database | PostgreSQL, Flyway |
| API docs | springdoc-openapi 2.8 (Swagger UI) |
| Frontend | React 19, TypeScript, Vite, Tailwind CSS |
| Backend tests | JUnit 5, Testcontainers, GreenMail |

Versions come from `auth-service/pom.xml` and `frontend/package.json`.

## Demo

Live demo (frontend): https://securebank-pink.vercel.app

No screenshots are included yet.

## Getting started

### Prerequisites

- Java 21 and the Maven Wrapper (`auth-service/mvnw`)
- Node.js `^20.19.0 || >=22.12.0` and npm. Vite 8 and oxlint 1, as pinned in `frontend/package-lock.json`, require this range.
- PostgreSQL 17 with a database `securebank` owned by role `securebank_app`. For the integration tests without Docker, also a database `securebank_test`.
- An SMTP catcher such as [Mailpit](https://mailpit.axllent.org) to capture verification emails

### Configure

1. Copy `auth-service/.env.example` to `auth-service/.env`.
2. Fill in the database credentials and SMTP settings.
3. Set `JWT_SECRET` to a random value of at least 32 bytes, for example the output of `openssl rand -hex 32`. The service refuses to start if it is missing or shorter than 32 bytes. Do not reuse a value that appears anywhere in this repository's history.

### Run

Each service keeps running in the foreground, so use three terminals, each starting at the repository root.

Terminal 1, SMTP catcher (UI at http://localhost:8025):

```bash
mailpit
```

Terminal 2, backend (http://localhost:8080), with the variables from `.env` exported in this shell:

```bash
cd auth-service
./mvnw spring-boot:run
```

Terminal 3, frontend (http://localhost:5173):

```bash
cd frontend
npm install
npm run dev
```

The backend reads its settings from environment variables, not from the `.env` file directly. On Windows, `auth-service/run-app.ps1` loads `.env` into the process and starts the backend. On macOS or Linux, export the variables first, for example `set -a; . ./.env; set +a`.

With Docker Compose, set `JWT_SECRET` in your shell or in a `.env` file next to `docker-compose.yml` before running `docker compose up`. Compose stops with an error if it is not set.

### Deployment configuration

The reference deployment uses a Vercel frontend, a Railway backend and a Neon PostgreSQL database. Set the variables below on the backend host.

**Required:** `JWT_SECRET`, the access-token signing key, at least 32 random bytes. The service refuses to start if it is missing or shorter than 32 bytes.

If you upgrade an existing deployment, read the note on the old default `JWT_SECRET` under [Security](#security). Whoever operates that deployment is responsible for setting a new value there.

<details>
<summary>Database, mail, WebAuthn and token variables</summary>

| Variable | Purpose |
| --- | --- |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD` | Database connection. Neon needs `sslmode=require` in `DB_NAME`. |
| `JWT_ACCESS_TTL_MINUTES` | Optional. Access-token lifetime. Default 15. |
| `JWT_REFRESH_TTL_MINUTES` | Optional. Refresh-token and refresh-cookie lifetime. Default 15. |
| `JWT_ISSUER`, `JWT_AUDIENCE` | Optional. Defaults are `securebank-auth-service` and `securebank-app`. |
| `SECUREBANK_MAIL_PROVIDER` | `smtp` (default) or `brevo-http`. |
| `BREVO_API_KEY`, `MAIL_FROM` | Brevo key and a verified sender address. |
| `WEBAUTHN_RP_ID` | Frontend domain used as the passkey relying-party ID. |
| `WEBAUTHN_RP_NAME` | Display name shown in passkey prompts. |
| `WEBAUTHN_ORIGIN` | Allowed frontend origin, for example `https://your-frontend-domain`. |
| `MAIL_VERIFICATION_URL_BASE` | Frontend URL for email verification, for example `https://your-frontend-domain/verify-email`. |

</details>

See [DEPLOYMENT.md](DEPLOYMENT.md) for the full list.

## Testing

All backend tests:

```bash
cd auth-service
./mvnw test
```

Only the unit tests, which need no database (on Windows use `.\mvnw.cmd`):

```bash
cd auth-service
./mvnw -B "-Dtest=JwtTokenProviderSecretTest,TokenAndRecoveryCodeCryptoTest" test
```

- Unit tests (`TokenAndRecoveryCodeCryptoTest`, `JwtTokenProviderSecretTest`) need no database.
- Integration tests start PostgreSQL through Testcontainers when Docker is available. Otherwise they fall back to a local `securebank_test` database (see `AbstractIntegrationTest`), using `TEST_DB_USERNAME` and `TEST_DB_PASSWORD`. They truncate every table before each test, so never point them at a database you care about.
- The integration tests run Flyway migrations, use an in-process GreenMail SMTP server, and drive the registration, passkey, login and recovery flows with a software WebAuthn authenticator. The test profile supplies its own JWT secret.
- The frontend has no automated tests. `frontend/package.json` defines `npm run lint` (oxlint) and `npm run build` (type check and production build).

## Known limitations

- `logging.level.com.securebank.auth` defaults to `DEBUG` in `application.yml`.
- No external security review has been done.
- The rate limiter keeps its counters in memory, so limits reset on restart and are not shared between instances.
- The QR sign-in endpoints (`/login/qr/*`) are not rate-limited.

## Security

[SECURITY.md](SECURITY.md) describes the threat model and the controls the code implements. In short:

- Sign-in uses passkeys only. There is no password login form; `SecurityConfig` disables form login and HTTP Basic.
- Refresh tokens and email verification tokens are stored as SHA-256 hashes. Recovery codes are stored as BCrypt hashes.
- State-changing requests outside `PUBLIC_ENDPOINTS` need the CSRF token from the `XSRF-TOKEN` cookie in the `X-XSRF-TOKEN` header.
- API responses carry defensive headers set in `SecurityConfig`: `X-Frame-Options: DENY`, `X-Content-Type-Options`, HSTS, a strict referrer policy, a Content Security Policy and a Permissions Policy.

Secret handling:

- `JWT_SECRET` has no default. Set it outside the repository (environment variable or the host's secret store), make it at least 32 random bytes, and never commit a `.env` file.
- **Upgrading an existing deployment:** earlier versions of `application.yml` contained a default `JWT_SECRET` value, which is public in this repository's history. If any deployment ever ran without its own `JWT_SECRET`, set a new random value there. Changing the key invalidates existing access tokens.

This is a personal project that has not been audited. Do not use it to protect real accounts or money.

## Contributing

There is no contributing guide yet. Issues and pull requests are welcome; for larger changes, open an issue first.

## License

No license has been chosen yet, so default copyright applies.

## Contributors

- Onkar Damale ([@onkardamal](https://github.com/onkardamal))
- Rahul, who contributed the UI redesign, cross-device (QR) and step-up sign-in, and security hardening in commit `18c290e`
