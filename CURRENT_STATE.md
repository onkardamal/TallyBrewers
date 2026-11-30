# Current State

## Backend: 100% Complete
- Passwordless onboarding (registration, email verification, email verification resend).
- Passwordless credentials registration and biometric login ceremonies via WebAuthn/Passkeys (Yubico WebAuthn library).
- Stateful rotating refresh sessions mapped to database session tracking (IP, User-Agent, expires_at), combined with short-lived memory-resident JWT access tokens.
- Account recovery via email token and BCrypt-hashed one-time recovery codes, with dynamic credentials rotation.
- IP-based rate limiting (in-memory, default 10 requests per 60 seconds per endpoint and IP) on the registration, email verification, passkey registration, login, step-up, session refresh, and recovery endpoints. Verification resend is limited per email address. The QR login endpoints (`/login/qr/*`) and `/logout` are not rate limited.
- Auto-cleaning hourly scheduler to purge expired sessions and email verification tokens.
- Flyway migrations for schema creation, WebAuthn handle adjustments, and performance indexes.
- Self-documenting Swagger UI with Springdoc OpenAPI configurations.
- All integration tests migrated from local PostgreSQL dependency to PostgreSQL Testcontainers, achieving 100% reproducibility.

## Frontend: 100% Complete
- Complete user registration and email verification flow.
- Biometric passkey setup and login wired to native browser WebAuthn credentials APIs.
- Cookie-based CSRF protection (raw cookie token echo header).
- In-memory JWT storage with automatic silent token refresh interceptors.
- Clipboard copy and local file downloads for plaintext recovery codes.
- Minimal responsive banking dashboard UI.
- Premium design system featuring custom typography (Outfit + Plus Jakarta Sans), mesh gradients, micro-animations, and glassmorphic card layouts.

## Database: 100% Complete
- Database schemas fully managed via Flyway migrations `V1` through `V4`.
- Indexes optimized on frequently searched expiry fields.

## Test Coverage: 100% Successful
- All 13 unit and integration tests run and pass successfully against dynamic PostgreSQL Testcontainers and in-process GreenMail SMTP test servers.

## Deployment & Containerization: 100% Complete
- Multi-stage Dockerfiles configured for both backend (`auth-service/Dockerfile`) and frontend (`frontend/Dockerfile`).
- Root level `docker-compose.yml` configures a complete local production-like environment (PostgreSQL 17 database, Mailpit SMTP sandbox, backend service, and frontend Nginx container).
- SPA routing redirect configs implemented for Vercel (`vercel.json`) and Nginx (`nginx.conf`).

