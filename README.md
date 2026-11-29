# SecureBank: Passwordless Authentication Service

SecureBank is a passwordless sign-in service built on WebAuthn passkeys. It has a Spring Boot API (`auth-service/`) and a React client (`frontend/`). It is a personal engineering project. It has not been independently audited or certified, so do not treat it as a production banking product.

This repository is named `TallyBrewers`.

Live demo (frontend): https://securebank-pink.vercel.app

---

## 1. Documentation

- [SYSTEM_ARCHITECTURE.md](SYSTEM_ARCHITECTURE.md): class layout, package boundaries, components.
- [DATA_FLOW.md](DATA_FLOW.md): sequence diagrams for registration, sign-in, session refresh and recovery.
- [API.md](API.md): request and response formats, headers, status codes.
- [DATABASE.md](DATABASE.md): schema, constraints, indexes, cleanup rules.
- [SECURITY.md](SECURITY.md): threat model and the controls the code implements.
- [DEPLOYMENT.md](DEPLOYMENT.md): Railway, Vercel and Neon setup.
- [CHANGELOG.md](CHANGELOG.md): change history.

---

## 2. What it implements

- **Passkey registration and sign-in** with the Yubico `webauthn-server-core` library (attestation and assertion verification).
- **Sessions**: JWT access tokens (15 minutes by default) plus a refresh token. The refresh token is stored as a hash in PostgreSQL, replaced on each refresh, and sent in a `refresh_token` cookie that is `HttpOnly`, `Secure` and `SameSite=None`. Its lifetime and the cookie's `Max-Age` both come from `JWT_REFRESH_TTL_MINUTES` (default 15 minutes).
- **CSRF protection**: Spring Security's cookie token (`XSRF-TOKEN`), which the client echoes in the `X-XSRF-TOKEN` header.
- **Account recovery**: email verification plus one of 10 one-time recovery codes, stored as BCrypt hashes.
- **QR sign-in from another device** (`QrLoginController`).
- **Rate limiting**: fixed window, keyed by endpoint and client IP. The default is 10 requests per 60 seconds per key, set in `SecureBankProperties` (`securebank.rate-limit`). It covers registration, email verification and resend, login (start, verify, step-up), session refresh, passkey registration and recovery. The QR sign-in endpoints (`/login/qr/*`) are not rate-limited.
- **Housekeeping**: an hourly scheduled job removes expired sessions and verification tokens.
- **Email delivery**: SMTP by default, or the Brevo HTTP API (`SECUREBANK_MAIL_PROVIDER=brevo-http`) where SMTP ports are blocked.
- **API docs**: Swagger UI at `/swagger-ui/index.html` when the backend is running.
- **Schema migrations** with Flyway (`V1` to `V4`).

Stack: Java 21, Spring Boot 3.5, Spring Security, PostgreSQL, Flyway, React 19, TypeScript, Vite, Tailwind CSS.

---

## 3. Local development

### Prerequisites
- Java 21 and the Maven Wrapper (`auth-service/mvnw`)
- Node.js 20+ and npm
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

---

## 4. Tests

```bash
cd auth-service
./mvnw test
```

- Unit tests (`TokenAndRecoveryCodeCryptoTest`, `JwtTokenProviderSecretTest`) need no database.
- Integration tests start PostgreSQL through Testcontainers when Docker is available. Otherwise they fall back to a local `securebank_test` database (see `AbstractIntegrationTest`), using `TEST_DB_USERNAME` and `TEST_DB_PASSWORD`. They truncate every table before each test, so never point them at a database you care about.
- The integration tests run Flyway migrations, use an in-process GreenMail SMTP server, and drive the registration, passkey, login and recovery flows with a software WebAuthn authenticator. The test profile supplies its own JWT secret.

---

## 5. Deployment configuration

The reference deployment uses a Vercel frontend, a Railway backend and a Neon PostgreSQL database. Set these variables on the backend host:

| Variable | Purpose |
| --- | --- |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD` | Database connection. Neon needs `sslmode=require` in `DB_NAME`. |
| `JWT_SECRET` | **Required.** Access-token signing key, at least 32 random bytes. The service will not start without it. |
| `JWT_ACCESS_TTL_MINUTES` | Optional. Access-token lifetime. Default 15. |
| `JWT_REFRESH_TTL_MINUTES` | Optional. Refresh-token and refresh-cookie lifetime. Default 15. |
| `JWT_ISSUER`, `JWT_AUDIENCE` | Optional. Defaults are `securebank-auth-service` and `securebank-app`. |
| `SECUREBANK_MAIL_PROVIDER` | `smtp` (default) or `brevo-http`. |
| `BREVO_API_KEY`, `MAIL_FROM` | Brevo key and a verified sender address. |
| `WEBAUTHN_RP_ID` | Frontend domain used as the passkey relying-party ID. |
| `WEBAUTHN_RP_NAME` | Display name shown in passkey prompts. |
| `WEBAUTHN_ORIGIN` | Allowed frontend origin, for example `https://your-frontend-domain`. |
| `MAIL_VERIFICATION_URL_BASE` | Frontend URL for email verification, for example `https://your-frontend-domain/verify-email`. |

See [DEPLOYMENT.md](DEPLOYMENT.md) for the full list.

**Upgrading an existing deployment:** earlier versions of `application.yml` contained a default `JWT_SECRET` value, which is public in this repository's history. If any deployment ever ran without its own `JWT_SECRET`, set a new random value there. Changing the key invalidates existing access tokens.

---

## 6. Known limitations

- `API.md` and `SYSTEM_ARCHITECTURE.md` still describe `SameSite=Lax` and a 30-day refresh token. The code uses `SameSite=None` and a refresh lifetime set by `JWT_REFRESH_TTL_MINUTES` (default 15 minutes). [SECURITY.md](SECURITY.md) has been corrected.
- `logging.level.com.securebank.auth` defaults to `DEBUG` in `application.yml`.
- No external security review has been done.
