# Growth Lab Chat Backend (`growth-lab-chat-be`)

Standalone Real-Time Chat backend extracted from **Project Go (Growth Lab)** — includes the full original **Auth module** (`com.go.go.auth` with PostgreSQL + Flyway `V1`–`V27`, JWT, refresh sessions, email verification/reset, Google OAuth2, and TOTP MFA) and the full **Chat module** (`com.go.go.chat` with MongoDB and WebSocket/STOMP). Core project management modules (Issue, Sprint, Epic, Report, Comment, Activity) are excluded.

## Tech Stack
- Java 21 LTS, Spring Boot 4.1.1, Spring Security 7, WebSocket (STOMP/SockJS)
- PostgreSQL 16 + Flyway (`accounts`, `refresh_sessions`, `mfa_recovery_codes`, `projects`, `project_memberships`)
- MongoDB (Chat rooms, messages, read states, reactions, channel posts, attachments, outbox)
- Optional: Redis (presence, typing, cache, rate limiting), RabbitMQ (async events), AWS S3 (media), GIPHY, SMTP, Google OAuth2

## Quick Start
1. Ensure PostgreSQL (`jdbc:postgresql://localhost:5432/growth_lab_chat`) and MongoDB (`mongodb://localhost:27017/growth_lab_chat`) are running (override with `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `MONGODB_URI`).
2. Run the backend (Flyway applies migrations automatically on startup):
   ```powershell
   .\mvnw.cmd spring-boot:run
   ```
3. Open Swagger UI at `http://localhost:8080/swagger-ui.html`.

## Run Unit Tests
```powershell
.\mvnw.cmd test
```
