# System Architecture

The SecureBank Passwordless Authentication application is designed as a secure, stateless, and single-node service optimized for standard passwordless login flows.

---

## 1. Architectural Component Overview

```mermaid
graph TD
    subgraph Client Tier [Client Tier]
        Browser[User Browser]
        ReactSPA[React Frontend SPA - Vite/TS]
    end

    subgraph Service Tier [Backend Service - Spring Boot 3.x]
        Controllers[API Layer - Controllers / DTOs]
        Services[Application Layer - Use Case Services]
        Security[Security Layer - Spring Security / JWT Filter]
        Domain[Domain Layer - Entities / Domain Rules]
        Infrastructure[Infrastructure Layer - Persistence, Email, WebAuthn]
    end

    subgraph External & Storage Tier [External & Storage Tier]
        PostgreSQL[(PostgreSQL 17 Database)]
        SMTP[SMTP Server / Mailpit Catcher]
    end

    Browser -->|Serves Static Assets| ReactSPA
    Browser -->|HTTPS API Requests| Controllers
    Controllers -->|Authentication & Handshakes| Security
    Security -->|JWT Verification / Context| Services
    Services -->|Domain Models| Domain
    Services -->|Contracts & Repository Interfaces| Infrastructure
    Infrastructure -->|JPA/JDBC| PostgreSQL
    Infrastructure -->|SMTP Protocol| SMTP
```

---

## 2. Package Structure (Clean Architecture Pattern)

The backend code is organized under `auth-service/src/main/java/com/securebank/auth/` according to DDD / Clean Architecture principles:

- **`api/`**: REST Controllers. They map routes, parse input validation constraints, extract IP/User-Agent metadata, and return DTO responses. Business logic is strictly delegated to services.
  - `dto/`: Request/Response payload records.
- **`application/`**: Use-case orchestrators. Services like `RegistrationService`, `LoginService`, and `RecoveryService` coordinate multi-step transactions.
- **`domain/`**: Entities (e.g. `User`, `Session`, `Passkey`, `EmailVerification`, `AuditLog`) and core invariant logic.
- **`infrastructure/`**: Details and integrations. Includes JPA implementations of repository contracts, the JWT generator (`JwtTokenProvider`), SMTP email client (`SmtpEmailSender`), and WebAuthn authenticators.
- **`security/`**: Integration with Spring Security, such as filters (`JwtAuthenticationFilter`) and principal representations (`UserPrincipal`).
- **`config/`**: System setup beans. Configures CORs, CSRF cookie/attribute mapping, WebAuthn RelyingParty settings, and Swagger UI.

---

## 3. WebAuthn Integration Architecture

- **Library**: Yubico WebAuthn Core (`com.yubico:webauthn-server-core`).
- **RelyingParty Bean**: Instantiated from configuration values (`WEBAUTHN_RP_ID`, `WEBAUTHN_RP_NAME`, `WEBAUTHN_ORIGIN`). Supports multiple comma-separated origins.
- **Ceremony Challenge Store**: To avoid storing stateful challenges in the HTTP session (allowing stateless backend replication), challenges are managed via a `ChallengeStore<T>` contract. 
  - `InMemoryChallengeStore` enforces a 5-minute TTL and single-use validation. In a horizontally scaled cluster, this can be swapped with a Redis-backed implementation.
- **Opaque User Handle**: To protect against user enumeration or PII leakage inside WebAuthn assertion/attestation payloads, a stable random UUID (`webauthn_user_handle`) is generated for each user and sent to the browser instead of their numeric primary key or email.

---

## 4. Session & JWT Architecture

SecureBank implements a stateless access/stateful refresh token pattern:
- **Access Token**: Short-lived (15 min by default, set by `JWT_ACCESS_TTL_MINUTES`) JWT access token containing subject (email), name, and user ID. Sent in the `Authorization: Bearer <token>` header, verified state-free by `JwtAuthenticationFilter`, and stored **strictly in-memory** on the frontend (no `localStorage`).
- **Refresh Token**: Short-lived (15 min by default, set by `JWT_REFRESH_TTL_MINUTES`) cryptographically secure random token, hashed using SHA-256 before database storage (`sessions` table). Returned as an HTTP-only, Secure, SameSite=None cookie (`refresh_token`) with `Max-Age` equal to the refresh lifetime. Rotating refresh tokens are issued upon every `/session/refresh` request: the old session row is deleted and a new one is created, so the old token stops working. There is no refresh-token reuse detection and no limit on concurrent sessions per user.

---

## 5. Deployment & Containerization Architecture

SecureBank is containerized using a multi-stage Docker build process to ensure slim, secure, and production-ready images:

- **Backend Service Container**: Built using `eclipse-temurin:21-jdk-alpine` to compile and package the Spring Boot JAR, and run via `eclipse-temurin:21-jre-alpine` to minimize image size and attack surface.
- **Frontend Service Container**: Built using `node:20-alpine` to bundle the Vite/React static assets, and served via `nginx:stable-alpine` using a custom routing profile to support client-side React Router navigation.
- **Local Sandbox (Docker Compose)**: Multi-container sandbox orchestrating `database` (PostgreSQL 17), `mailpit` (SMTP catcher), `backend` service, and `frontend` SPA, replicating production settings locally.
- **SPA Routing Support**: Custom configurations (`vercel.json` and `nginx.conf`) rewrite all non-file client requests to `index.html` to prevent `404` routing errors on page refresh.