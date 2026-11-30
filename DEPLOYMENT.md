# Deployment Guide

This document provides step-by-step instructions for deploying the SecureBank Passwordless Authentication application to cloud environments.

---

## 1. Architecture Deployment Overview

- **Frontend**: Deployed as a static React single-page application (SPA) on **Vercel** or **Netlify**.
- **Backend**: Deployed as a containerized or JAR-based service on **Railway**, **Render**, or **Fly.io**.
- **Database**: Managed **PostgreSQL** instance on **Railway**, **Neon**, or **Supabase**.

```mermaid
graph TD
    User([User Browser])
    Vercel[Vercel Frontend - HTTPS]
    Railway[Railway Backend - HTTPS]
    PostgreSQL[(PostgreSQL Database)]

    User -->|HTTPS Requests| Vercel
    User -->|API / Auth Requests| Railway
    Railway -->|JPA/JDBC| PostgreSQL
```

---

## 2. Database Provisioning & Schema Migration (Supabase)

1. Provisioned on **Supabase** (`securebank` project on AWS Asia-Pacific infrastructure):
   - **Host**: `aws-0-ap-northeast-1.pooler.supabase.com`
   - **Port**: `5432`
   - **Database**: `postgres` (with `sslmode=require`)
   - **User**: `postgres.jicybacsvchsngbnlcpe`
2. Flyway migrations (`V1` through `V4`) run automatically upon backend startup, creating all core tables (`users`, `passkeys`, `recovery_codes`, `sessions`, `email_verifications`, `audit_logs`).
3. Spring Boot JPA entity validation (`spring.jpa.hibernate.ddl-auto=validate`) confirms schema alignment against Flyway migrations.

---

## 3. Backend Deployment

### Step 1: Package the Application
The backend builds into a runnable fat JAR. Run the Maven packaging command:
```bash
./mvnw clean package -DskipTests
```
The resulting JAR will be under `auth-service/target/auth-service-0.0.1-SNAPSHOT.jar`.

### Step 2: Configure Environment Variables
Configure the following environment variables in your deployment target:

| Variable Name | Description | Active Configuration |
| :--- | :--- | :--- |
| `SERVER_PORT` | Port for the Spring Boot server. | `8080` |
| `DB_HOST` | PostgreSQL server hostname. | `aws-0-ap-northeast-1.pooler.supabase.com` |
| `DB_PORT` | PostgreSQL port. | `5432` |
| `DB_NAME` | Database name with SSL query. | `postgres?sslmode=require` |
| `DB_USERNAME` | Database connection username. | `postgres.jicybacsvchsngbnlcpe` |
| `DB_PASSWORD` | Database connection password. | Configured in `.env` |
| `JWT_SECRET` | **Required, no default.** HMAC-SHA256 signing key, at least 32 bytes (generate 32 random bytes, see below). The service refuses to start if it is missing, blank, or shorter than 32 bytes. | Set in the host's secret settings, e.g. `<64-hex-characters>` |
| `JWT_ACCESS_TTL_MINUTES` | Access token lifetime in minutes. | `15` (default) |
| `JWT_REFRESH_TTL_MINUTES` | Refresh token and `refresh_token` cookie lifetime in minutes. | `15` (default) |
| `JWT_ISSUER` | Configured issuer claim for JWT tokens. | `securebank-auth-service` |
| `JWT_AUDIENCE` | Configured audience claim for JWT tokens. | `securebank-app` |
| `WEBAUTHN_RP_ID` | WebAuthn Relying Party ID (domain of frontend). | `securebank-frontend.vercel.app` |
| `WEBAUTHN_RP_NAME` | Relying Party display name. | `SecureBank` |
| `WEBAUTHN_ORIGIN` | WebAuthn allowed origin URL (with HTTPS scheme). | `https://securebank-frontend.vercel.app` |
| `SMTP_HOST` | Outbound SMTP email host. | `smtp.sendgrid.net` |
| `SMTP_PORT` | Outbound SMTP port. | `587` |
| `SMTP_USERNAME` | Outbound SMTP server username. | `apikey` |
| `SMTP_PASSWORD` | Outbound SMTP server password/api-key. | `sendgrid-api-key` |
| `MAIL_FROM` | Sender address for system emails. | `no-reply@securebank.local` |
| `MAIL_VERIFICATION_URL_BASE` | Frontend verification route. | `https://securebank-frontend.vercel.app/verify-email` |

> [!IMPORTANT]
> **WebAuthn HTTPS Requirement**: The browser requires HTTPS to register or verify WebAuthn credentials (passkeys). The `WEBAUTHN_ORIGIN` must begin with `https://` (except for `http://localhost`) and the `WEBAUTHN_RP_ID` must match the host name of that origin exactly.

### Step 3: Configure `JWT_SECRET` Safely
`JWT_SECRET` has no default in `application.yml`. At startup, `JwtTokenProvider` rejects a missing or blank value, an unresolved `${...}` placeholder, and any key shorter than 32 bytes (UTF-8), so the backend will not start until a valid secret is set.

1. Generate 32 random bytes on your own machine:
   ```bash
   openssl rand -hex 32
   ```
   PowerShell equivalent:
   ```powershell
   $b = [byte[]]::new(32); [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); -join ($b | ForEach-Object { $_.ToString('x2') })
   ```
   Both print 64 hex characters (32 bytes).
2. Paste the value into the deployment host's secret/environment settings (for Railway: the service's **Variables** tab). Do not put it in a file that is committed.
3. Never commit the secret, and never reuse a value that has appeared anywhere in this repository's history.
4. Changing `JWT_SECRET` invalidates all outstanding access tokens. Refresh tokens are random values stored as SHA-256 hashes in the database and do not depend on this key, so clients get new access tokens on their next `/session/refresh`.
5. `docker-compose.yml` requires it too (`${JWT_SECRET:?...}`) and stops with an error if it is unset. Export it in the shell session that runs `docker compose up`, or put it in a `.env` file next to `docker-compose.yml`. The repository root has no `.gitignore`, so if you use a root-level `.env` file, make sure it is never staged or committed. For running the backend outside Docker, `auth-service/.env` is git-ignored.

Example entry for the host's variables or the git-ignored `auth-service/.env` (placeholder, not a real value):

```env
JWT_SECRET=<64-hex-characters>
```

---

## 4. Frontend Deployment (Vercel)

### Step 1: Install Vercel CLI or Import Repo
Connect your GitHub repository to Vercel.

### Step 2: Configure Environment Variables
Vite projects read build-time environment variables prefixed with `VITE_`. Set this in Vercel:

```env
VITE_API_BASE_URL=https://securebank-auth-service.up.railway.app
```
(Replace with your deployed backend's public HTTPS URL).

### Step 3: Build Settings
- **Framework Preset**: Vite
- **Build Command**: `npm run build`
- **Output Directory**: `dist`

### Step 4: Routing (vercel.json)
Vite utilizes client-side routing (`react-router-dom`). To prevent Vercel from returning `404 Not Found` errors when reloading routes like `/dashboard` or `/recover`, create a `vercel.json` file in the root of the `frontend` directory:

```json
{
  "rewrites": [
    { "source": "/(.*)", "destination": "/" }
  ]
}
```
