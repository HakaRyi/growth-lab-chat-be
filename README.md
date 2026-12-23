# Growth Lab Chat Backend (`growth-lab-chat-be`)

Standalone Real-Time Chat backend extracted from **Project Go (Growth Lab)** — contains only the Chat module (`com.go.go.chat`) and lightweight in-memory adapters for accounts and project memberships so it runs independently without PostgreSQL or other core modules (Issue, Sprint, Epic, Report, Auth DB).

## Tech Stack
- Java 21 LTS, Spring Boot 4.1.1, Spring Security 7, WebSocket (STOMP/SockJS)
- MongoDB (Chat rooms, messages, read states, reactions, channel posts, attachments, outbox)
- Optional: Redis (presence, typing, cache, rate limiting), RabbitMQ (async events), AWS S3 (media), GIPHY

## Demo Accounts (Pre-seeded In-Memory)
- `alice@growthlab.local` (`OWNER` of demo workspace `Growth Lab Chat Workspace`)
- `bob@growthlab.local` (`ADMIN`)
- `charlie@growthlab.local` (`MEMBER`)

## Quick Start
1. Start a local MongoDB instance (default: `mongodb://localhost:27017/growth_lab_chat`, override with `MONGODB_URI`).
2. Run the backend:
   ```powershell
   .\mvnw.cmd spring-boot:run
   ```
3. Sign in with any demo account via `POST /api/v1/auth/login` (`{"email": "alice@growthlab.local"}`) to receive a JWT token, or open Swagger UI at `http://localhost:8080/swagger-ui.html`.

## Run Unit Tests
```powershell
.\mvnw.cmd test
```
