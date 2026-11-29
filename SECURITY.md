# Security Architecture & Threat Model

This document outlines the security controls, cryptographic safeguards, threat mitigation strategies, and design decisions implemented to protect the SecureBank passwordless authentication service.

---

## 1. Cryptographic Safeguards & Data Storage

| Data Asset | Transit Protocol | Storage Strategy | Cryptographic Algorithm |
| :--- | :--- | :--- | :--- |
| **Passkey Private Keys** | Never leaves device | Never transmitted / stored | ECDSA / RSA (Device-owned) |
| **Passkey Public Keys** | HTTPS API Payload | Plaintext Database Field | COSE Key Structure (Yubico verified) |
| **Recovery Codes** | HTTPS API Payload (Once) | BCrypt Hash in Database | BCrypt (Cost: 10) |
| **Email Verification Tokens** | Email Link Url Parameter | SHA-256 Hash in Database | SHA-256 |
| **Access Tokens** | Authorization Header | In-Memory (Client) | HMAC-SHA256 Signed JWT (key from `JWT_SECRET`, at least 32 bytes) |
| **Refresh Tokens** | HTTP-Only Cookie | SHA-256 Hash in Database | SHA-256 |

### Passkey Secrets (WebAuthn)
SecureBank uses the WebAuthn standard for authentication. The client device generates an asymmetric key pair. The private key remains within the device's hardware security module (Secure Enclave / TPM), while the public key is stored in the PostgreSQL database. The backend validates challenges signed by the private key, ensuring no credentials or passwords can be leaked or stolen from the server.

### Recovery Code Hashing
To prevent compromised database backups from yielding access to accounts, the 10 random recovery codes are shown to the user exactly once in plaintext. The database only stores their **BCrypt hashes** (via Spring Security's `BCryptPasswordEncoder`).

### Email Verification Token Hashing
Verification tokens delivered via email links are high-entropy UUIDs. They are hashed using SHA-256 before being saved to the database. Even if the database is read-compromised, an attacker cannot extract active tokens from the records to activate accounts.

---

## 2. Session Lifecycle & Token Hardening

### Stateful Refresh Token Rotation (RTR)
- **Rotation**: Every time `/session/refresh` is called, the old refresh token is deleted, a new refresh token is generated, and a new HTTP-Only cookie is sent to the browser.
- **Session Tracking**: Refresh tokens are mapped to session rows that record the client's `ipAddress` and `userAgent`. This enables listing active sessions (`GET /sessions`) and remote logout (`DELETE /sessions/{id}`). There is no limit on the number of concurrent sessions.
- **Replay Handling**: An already-used refresh token no longer matches any session, so replaying it returns 401. There is no reuse detection: a replay does not revoke the session that replaced it.
- **Lifetime**: The refresh token and the cookie's `Max-Age` both use `JWT_REFRESH_TTL_MINUTES` (default 15 minutes, `application.yml`).

### Access Token (JWT) Hardening
- **Strict Scope Validation**: Configured `JwtTokenProvider` to sign tokens and require the `Issuer` and `Audience` claims during verification, preventing token substitution attacks.
- **Signing Key**: The HMAC key comes only from the `JWT_SECRET` environment variable. `application.yml` has no default value, and `JwtTokenProvider` refuses to start if the key is missing, shorter than 32 bytes (UTF-8), or an unresolved `${...}` placeholder. Earlier versions shipped a default key in `application.yml`; that value is public in the git history and must never be used.
- **Client Storage**: The JWT access token is stored **strictly in application memory** (React state). It is never saved to `localStorage` or `sessionStorage`, so a script cannot read it from browser storage. This reduces, but does not remove, XSS risk: script injected into the page can still act with the user's session while the page is open.

### Cookie Configuration
The `refresh_token` cookie is locked down with strict browser attributes:
- `HttpOnly`: Prevents JavaScript execution scripts from reading the cookie, mitigating XSS theft.
- `Secure`: The browser sends the cookie only over HTTPS. Browsers treat `http://localhost` as a secure context, which is why local development still works.
- `SameSite=None`: Required because the frontend and API are served from different sites (for example Vercel and Railway). The browser therefore sends this cookie on cross-site requests, so CSRF protection relies on the `XSRF-TOKEN` check described below, not on `SameSite`.

---

## 3. Defense-in-Depth Mitigations

### CSRF Protection (Spring Security Raw Cookie Flow)
Spring Security's cookie-based CSRF protection is active for every state-changing request except the endpoints listed in `PUBLIC_ENDPOINTS` in `SecurityConfig` (registration, login, passkey registration, recovery, `/login/qr/start` and `/login/qr/status`). It covers the cookie-authenticated `POST /logout` and `POST /session/refresh`:
1. The backend issues a raw `XSRF-TOKEN` cookie.
2. The React client reads the cookie value via JavaScript and attaches it to the custom header `X-XSRF-TOKEN` on all mutating requests.
3. Spring Security validates the header matches the cookie token before routing to endpoints.

### Rate Limiting
Authentication endpoints are rate-limited by the `FixedWindowRateLimiter`:
- **Window**: by default 10 requests per 60 seconds, counted separately for each endpoint and client IP (`securebank.rate-limit.max-requests` and `window-seconds` in `SecureBankProperties`).
- **Endpoints Covered**: `/register`, `/verify-email`, `/verify-email/resend`, `/passkey/register/start`, `/passkey/register`, `/login/start`, `/login/verify`, `/login/step-up`, `/session/refresh`, `/recover/start`, `/recover/verify`, `/recover/passkey`.
- **Not Covered**: the QR sign-in endpoints (`/login/qr/start`, `/login/qr/approve/start`, `/login/qr/approve`, `/login/qr/status`).
- **Scope**: counters are held in memory, so they reset on restart and are not shared between instances.

### Account Enumeration Protection
All user-facing bootstrap endpoints (`/register`, `/verify-email/resend`, `/recover/start`) return **generic, identical success responses** regardless of whether the email address exists in the system or is already verified.