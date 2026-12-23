# Đặc Tả WebSocket Realtime, Thu Hồi Quyền Tức Thì & Vận Hành (`F07`, `F10`)

> **Phụ trách:** Luân (TV2) · **Reviewer:** Gia (`F07`), Khang (`F10`)  
> **Quyết định liên quan:** `D07, D08, D09, D12, D14`  
> **Đồng bộ hợp đồng:** [chat-module-boundary-contract.md](./chat-module-boundary-contract.md) · [chat-mongodb-schema.md](./chat-mongodb-schema.md) · [chat-rest-api-and-dto-contract.md](./chat-rest-api-and-dto-contract.md)

---

## 1. Kiến Trúc WebSocket STOMP & Phân Vai REST (`D09`, `D14`)

* **REST API (`/api/v1/...`):** Thực hiện toàn bộ thao tác ghi/đọc (gửi, sửa, thu hồi tin nhắn, quản lý thành viên, cập nhật `read-state`) để tận dụng JWT filter, Bean Validation và `ApiResponse`/`ErrorResponse` chuẩn.
* **WebSocket (STOMP over SockJS):** Chỉ dùng để đẩy sự kiện realtime một chiều từ server về client.
* **Endpoint kết nối:** `/ws/chat` (hỗ trợ SockJS fallback, dùng chung cấu hình `app.cors.allowed-origin-patterns`, mở `permitAll()` ở HTTP filter trong `SecurityConfig` để `ChatStompAuthInterceptor` tự xác thực ở bước STOMP `CONNECT`).
* **Kiến trúc triển khai v1 (`D14`):** 1 instance Spring Boot sử dụng in-memory STOMP simple broker (`/topic`, `/queue`) và `ChatSessionRegistry` quản lý phiên kết nối nội bộ.

---

## 2. Xác Thực Handshake, Đăng Ký Socket & Phân Quyền Subscribe

### 2.1. STOMP `CONNECT` (Xác thực qua `AccessTokenAuthenticator`)
Client gửi JWT Access Token qua native header `Authorization` trong khung tin `CONNECT`:
```stomp
CONNECT
accept-version:1.2,1.1,1.0
heart-beat:10000,10000
Authorization:Bearer <JWT_ACCESS_TOKEN>
```
* `WebSocketChatConfig` gắn `ChatStompAuthInterceptor` và đăng ký **`WebSocketHandlerDecoratorFactory`** để `ChatSessionRegistry` giữ map `sessionId <-> WebSocketSession` (dùng để đóng cứng TCP socket khi `AccountDisabledEvent`).
* **Không** cho module Chat gọi trực tiếp `JwtTokenService`. Interceptor gọi qua `com.go.go.auth.contract.AccessTokenAuthenticator.authenticateAccessToken(token)` — kiểm tra đầy đủ **8 điều kiện** giống `JwtAuthenticationFilter` (chữ ký JWT + type `"access"`, `Account` tồn tại, `isEnable() == true`, `isEmailVerified() == true`, khớp `tokenVersion`, `RefreshSession` tồn tại, đúng `accountId`, chưa `revokedAt` và chưa hết hạn).
* Hợp lệ → gán `Principal` có `name = accountId (UUID)`. Token thiếu/sai/hết hạn hoặc bị khóa → từ chối ngay (`401 UNAUTHENTICATED`). **Tuyệt đối không log token (`BR-CHAT-14`).**

### 2.2. STOMP `SUBSCRIBE` (Kiểm tra quyền qua `ChatAccessPolicy`)
* **Kênh phòng theo Project (`Project GROUP` / `Project CHANNEL`, `projectId != null`):** `/topic/projects.{projectId}.rooms.{roomId}`
* **Kênh phòng toàn hệ thống (`DM` / `Global GROUP` / `Global CHANNEL`, `projectId = null`):** `/topic/rooms.{roomId}`
* **Kênh cá nhân (thông báo & thu hồi quyền):** `/user/queue/chat.notifications`
* Khi client gửi khung `SUBSCRIBE` vào kênh phòng, `ChatStompAuthInterceptor` gọi `ChatAccessPolicy.requireRoomReadAccess(roomId, accountId)` để xác nhận user đang `ACTIVE` trong `chat_room_members` (và là `ACTIVE` member của `projectId` đối với Group/Project Channel). Nếu không hợp lệ → từ chối subscribe và ghi nhận đăng ký không thành công.

---

## 3. Hợp Đồng 14 WebSocket Events Chuẩn Hóa

Mọi sự kiện phát qua `ChatRealtimePublisher` (`publishToRoom` / `publishToUser`) đều dùng chung phong bì JSON `ChatEventPayload`:

```json
{
  "eventType": "<EVENT_NAME>",
  "roomId": "7f4e9a10-2b88-4c11-9d2a-111111111111",
  "projectId": "8507b3af-ded2-4e95-91a5-ebff980279e4",
  "timestamp": "2026-11-30T14:00:00Z",
  "data": {}
}
```
*(Với `DM`, `Global GROUP` và `Global CHANNEL`: `"projectId": null` — `ChatRealtimePublisher` tự route tới `/topic/rooms.{roomId}`.)*

### 3.1. Bảng tổng hợp 17 sự kiện & Đích phát

| # | `eventType` | Đích phát | Payload chính trong `data` |
|---|---|---|---|
| 1 | `MESSAGE_CREATED` | Topic phòng *(DM/Group)* | `messageId`, `seq`, `senderAccountId`, `senderDisplayName`, `senderAvatarUrl`, `content`, `sharedPostId`, `clientMessageId`, `createdAt` |
| 2 | `MESSAGE_UPDATED` | Topic phòng *(DM/Group)* | `messageId`, `seq`, `content`, `editedAt` |
| 3 | `MESSAGE_REVOKED` | Topic phòng *(DM/Group)* | `messageId`, `seq`, `revoked: true`, `content: null`, `revokedBy`, `revokedAt` |
| 4 | `MEMBER_ADDED` | Topic phòng | `accountId`, `displayName`, `avatarUrl`, `roomRole`, `status: "ACTIVE"`, `addedBy`, `joinedAt` |
| 5 | `MEMBER_JOIN_REQUESTED` | `/user/queue/chat.notifications` *(Admin Group)* | `requestId`, `accountId`, `displayName`, `addedBy`, `requestedAt` |
| 6 | `MEMBER_REMOVED` | Topic phòng | `accountId`, `removedBy`, `reason` |
| 7 | `GROUP_ADMIN_TRANSFERRED` | Topic phòng | `previousAdminAccountId`, `newAdminAccountId`, `transferredAt` |
| 8 | `CHANNEL_ARCHIVED` | Topic phòng | `archivedBy`, `archivedAt` |
| 9 | `CHANNEL_UNARCHIVED` | Topic phòng *(Channel)* | `unarchivedBy`, `unarchivedAt` |
| 10 | `ACCESS_REVOKED` | `/user/queue/chat.notifications` *(User bị tước quyền)* | `roomId`, `projectId`, `reason`, `message` |
| 11 | `POST_CREATED` | Topic phòng *(Channel)* | `postId`, `channelId`, `authorAccountId`, `authorDisplayName`, `authorAvatarUrl`, `title`, `postCategory`, `content`, `sharedPostId`, `clientPostId`, `createdAt` |
| 12 | `POST_UPDATED` | Topic phòng *(Channel)* | `postId`, `title`, `postCategory`, `content`, `editedAt` |
| 13 | `POST_DELETED` | Topic phòng *(Channel)* | `postId`, `deleted: true`, `deletedBy`, `deletedAt` |
| 14 | `POST_REACTION_CHANGED` | Topic phòng *(Channel)* | `postId`, `accountId`, `reactionType` *(null khi gỡ)*, `reactionCounts` |
| 15 | `READ_STATE_UPDATED` | Topic phòng *(DM trừ Self-Chat, và Project/Global GROUP)* | `roomId`, `accountId`, `lastReadSeq` |
| 16 | `MESSAGE_REACTION_CHANGED` | Topic phòng *(DM/Group)* | `messageId`, `roomId`, `actorAccountId`, `reactionType` *(null khi gỡ)*, `reactionCounts` |
| 17 | `MESSAGE_HIDDEN_FOR_ME` | `/user/queue/chat.notifications` *(Chỉ người gọi)* | `roomId`, `messageId`, `hiddenAt` |

> **Đồng bộ `READ_STATE_UPDATED` cho Group Chat:** Khi thành viên trong phòng `DM` *(trừ Self-Chat)* hoặc `GROUP` *(cả Project Group phát tới `/topic/projects.{projectId}.rooms.{roomId}` lẫn Global Group phát tới `/topic/rooms.{roomId}`)* tăng `lastReadSeq`, `ChatReadStateService` phát `READ_STATE_UPDATED` để UI cập nhật trạng thái **Đã xem / Ai đã xem** theo thời gian thực.

### 3.2. Payload Mẫu Chi Tiết Cho Các Sự Kiện Chính

* **`MESSAGE_CREATED`** *(chỉ `DM` và `GROUP`; `sharedPostId` chỉ có khi là tin chia sẻ bài Channel — **tuyệt đối không** nhúng sẵn `sharedPost` preview qua WebSocket để tránh lộ tiêu đề/nội dung bài viết Channel riêng tư tới thành viên không có quyền; FE tự resolve bản xem trước theo từng người xem qua REST khi `sharedPostId != null`)*:
```json
{
  "eventType": "MESSAGE_CREATED",
  "roomId": "7f4e9a10-2b88-4c11-9d2a-111111111111",
  "projectId": "8507b3af-ded2-4e95-91a5-ebff980279e4",
  "timestamp": "2026-11-30T14:00:00Z",
  "data": {
    "messageId": "a1b2c3d4-e5f6-4789-9012-444444444444",
    "seq": 42,
    "senderAccountId": "984f1171-0a47-4f48-8867-8b0eb6514d47",
    "senderDisplayName": "Gia Nguyen",
    "senderAvatarUrl": "https://example.com/avatars/gia.png",
    "content": "Đã hoàn thành đặc tả Module Chat 🚀",
    "sharedPostId": null,
    "clientMessageId": "99999999-aaaa-4bbb-8ccc-555555555555",
    "createdAt": "2026-11-30T14:00:00Z"
  }
}
```
* **`MESSAGE_REVOKED`** *(che `content` về `null`, giữ nguyên `seq`)*:
```json
{
  "eventType": "MESSAGE_REVOKED",
  "roomId": "7f4e9a10-2b88-4c11-9d2a-111111111111",
  "projectId": null,
  "timestamp": "2026-11-30T14:05:00Z",
  "data": {
    "messageId": "a1b2c3d4-e5f6-4789-9012-444444444444",
    "seq": 42,
    "revoked": true,
    "content": null,
    "revokedBy": "984f1171-0a47-4f48-8867-8b0eb6514d47",
    "revokedAt": "2026-11-30T14:05:00Z"
  }
}
```
* **`CHANNEL_UNARCHIVED`** *(đẩy tới Topic phòng Channel để UI mở khóa tương tác)*:
```json
{
  "eventType": "CHANNEL_UNARCHIVED",
  "roomId": "7f4e9a10-2b88-4c11-9d2a-111111111111",
  "projectId": "8507b3af-ded2-4e95-91a5-ebff980279e4",
  "timestamp": "2026-11-30T14:06:00Z",
  "data": {
    "unarchivedBy": "984f1171-0a47-4f48-8867-8b0eb6514d47",
    "unarchivedAt": "2026-11-30T14:06:00Z"
  }
}
```
* **`POST_CREATED`** *(bài đăng mới trên Channel; tương tự cho `POST_UPDATED`, `POST_DELETED`, `POST_REACTION_CHANGED`)*:
```json
{
  "eventType": "POST_CREATED",
  "roomId": "7f4e9a10-2b88-4c11-9d2a-111111111111",
  "projectId": "8507b3af-ded2-4e95-91a5-ebff980279e4",
  "timestamp": "2026-11-30T14:08:00Z",
  "data": {
    "postId": "b2c3d4e5-f6a7-4890-9123-666666666666",
    "channelId": "7f4e9a10-2b88-4c11-9d2a-111111111111",
    "authorAccountId": "984f1171-0a47-4f48-8867-8b0eb6514d47",
    "authorDisplayName": "Gia Nguyen",
    "authorAvatarUrl": "https://example.com/avatars/gia.png",
    "title": "Chốt phạm vi Sprint 3",
    "postCategory": "ANNOUNCEMENT",
    "content": "Sprint 3 đã sẵn sàng để review ✅",
    "sharedPostId": null,
    "clientPostId": "99999999-aaaa-4bbb-8ccc-555555555555",
    "createdAt": "2026-11-30T14:08:00Z"
  }
}
```
* **`POST_REACTION_CHANGED`** *(đẩy tới Topic phòng Channel khi có người thả, đổi hoặc gỡ react)*:
```json
{
  "eventType": "POST_REACTION_CHANGED",
  "roomId": "7f4e9a10-2b88-4c11-9d2a-111111111111",
  "projectId": "8507b3af-ded2-4e95-91a5-ebff980279e4",
  "timestamp": "2026-11-30T14:09:00Z",
  "data": {
    "postId": "b2c3d4e5-f6a7-4890-9123-666666666666",
    "accountId": "3b922f69-b07a-432a-9693-d9eb427a3fa2",
    "reactionType": "HEART",
    "reactionCounts": { "LIKE": 2, "HEART": 1 }
  }
}
```
* **`ACCESS_REVOKED`** *(đẩy tới `/user/queue/chat.notifications`)*:
```json
{
  "eventType": "ACCESS_REVOKED",
  "roomId": "7f4e9a10-2b88-4c11-9d2a-111111111111",
  "projectId": "8507b3af-ded2-4e95-91a5-ebff980279e4",
  "timestamp": "2026-11-26T14:10:00Z",
  "data": {
    "roomId": "7f4e9a10-2b88-4c11-9d2a-111111111111",
    "projectId": "8507b3af-ded2-4e95-91a5-ebff980279e4",
    "reason": "PROJECT_MEMBERSHIP_REVOKED",
    "message": "Your access to this chat room has been revoked"
  }
}
```

---

## 4. Cơ Chế Thu Hồi Quyền Tức Thì (`D12`, `BR-CHAT-10`) & Sequence Diagrams

### 4.1. Luồng Kết Nối STOMP & Gửi Tin Nhắn Realtime
```mermaid
sequenceDiagram
    autonumber
    actor UserB as Client User B (FE)
    participant WS as WebSocketChatConfig / ChatStompAuthInterceptor
    participant Auth as AccessTokenAuthenticator (Core)
    participant Policy as ChatAccessPolicy
    participant MsgSvc as ChatMessageService (REST)
    participant Pub as ChatRealtimePublisher

    UserB->>WS: STOMP CONNECT (Authorization: Bearer JWT)
    WS->>Auth: authenticateAccessToken(token)
    Auth-->>WS: Optional.of(userBId) (check 8 điều kiện)
    WS-->>UserB: CONNECTED (Principal = userBId)

    UserB->>WS: STOMP SUBSCRIBE /topic/projects.{pId}.rooms.{rId}
    WS->>Policy: requireRoomReadAccess(roomId, userBId)
    Policy-->>WS: AuthorizedRoomContext (ACTIVE)
    WS-->>UserB: Subscription active

    Note over MsgSvc,Pub: User A gửi tin nhắn qua REST POST /api/v1/chat/rooms/{roomId}/messages
    MsgSvc->>Pub: publishToRoom(roomId, projectId, MESSAGE_CREATED)
    Pub-->>UserB: STOMP MESSAGE (eventType: MESSAGE_CREATED, seq: 42)
```

### 4.2. Luồng Thu Hồi Quyền Tức Thì (`D12`) & Cắt Socket Khi Khóa Tài Khoản
```mermaid
sequenceDiagram
    autonumber
    participant Core as ProjectService / AccountServiceImpl (PostgreSQL)
    participant Listener as ChatCoreEventListener (AFTER_COMMIT + @Async)
    participant Mongo as chat_room_members (MongoDB)
    participant Reg as ChatSessionRegistry (WebSocketSession Map)
    participant Pub as ChatRealtimePublisher
    actor UserB as Client User B (FE)

    alt User B bị xóa khỏi Project (ProjectMembershipRevokedEvent)
        Core->>Listener: publish ProjectMembershipRevokedEvent
        Listener->>Mongo: Update status IN (ACTIVE, PENDING_APPROVAL) -> REMOVED
        Listener->>Pub: publishToRoom(..., MEMBER_REMOVED)
        Note over Listener,Pub: Nếu là sole Group ADMIN -> chuyển ADMIN & bắn GROUP_ADMIN_TRANSFERRED (hoặc auto-archive)
        Listener->>Reg: revokeRoomAccess(userBId, roomId, projectId, "PROJECT_MEMBERSHIP_REVOKED")
        Reg->>Pub: publishToUser(userBId, ACCESS_REVOKED)
        Pub-->>UserB: /user/queue/chat.notifications (ACCESS_REVOKED)
        Note over UserB: FE hủy unsubscribe topic phòng; mọi REST gửi tin bị chặn 404/403
    else Tài khoản User B bị vô hiệu hóa (AccountDisabledEvent)
        Core->>Listener: publish AccountDisabledEvent
        Listener->>Reg: revokeAllSessions(userBId, "ACCOUNT_DISABLED")
        Reg->>Pub: publishToUser(userBId, ACCESS_REVOKED)
        Pub-->>UserB: /user/queue/chat.notifications (ACCESS_REVOKED)
        Reg->>UserB: WebSocketSession.close(POLICY_VIOLATION) — đóng cứng TCP socket
    end
```

### 4.3. Luồng Mất Mạng, Kết Nối Lại & Tải Bù `afterSeq` (`D10`)
```mermaid
sequenceDiagram
    autonumber
    actor FE as Client FE (lastKnownSeq = 40)
    participant WS as WebSocketChatConfig (/ws/chat)
    participant Metrics as Micrometer (chat.ws.reconnect.count)
    participant REST as GET /api/v1/chat/rooms/{roomId}/messages

    Note over FE,WS: Mạng bị đứt tạm thời (trong lúc đó có tin seq 41..45)
    FE->>WS: STOMP CONNECT (Authorization + header x-reconnect: true)
    WS->>Metrics: increment chat.ws.reconnect.count
    WS-->>FE: CONNECTED
    FE->>WS: STOMP SUBSCRIBE lại topic phòng & /user/queue/chat.notifications

    loop while hasMore == true
        FE->>REST: GET ?afterSeq=40&limit=50
        Note over REST: Nếu member.visibleFromSeq != null -> server kẹp effectiveAfterSeq = max(afterSeq, visibleFromSeq)
        REST-->>FE: items [seq 41..45], lastSeqInPage=45, hasMore=false
        Note over FE: Gộp vào state theo seq (khử trùng nếu WS vừa đẩy trùng seq 45)
    end
```

---

## 5. Thông Số Vận Hành, Logging, Metrics & Kịch Bản Staging (`D14`, `F10`)

### 5.1. Ngưỡng tải mục tiêu v1 (1 Instance Backend)
* **Tải mục tiêu (Target CCU):** `50 – 200` kết nối WebSocket đồng thời.
* **Ngưỡng tối đa (Max CCU):** `500` kết nối đồng thời trên 1 instance Spring Boot.

### 5.2. Structured Logging & 3 Chỉ Số Metrics Bắt Buộc (Micrometer)
* Mọi log lỗi ghi DB, lỗi phát WS và sự kiện reconnect phải ghi kèm `roomId`, `projectId`, `accountId` (tuyệt đối không log JWT/secret/email/nội dung tin nhắn — `BR-CHAT-14`).
* **3 Micrometer Counters bắt buộc:**
  1. `chat.db.write.errors` — Số lỗi ghi vào MongoDB (`chat_rooms`, `chat_room_members`, `chat_messages`, `chat_channel_posts`, `chat_channel_post_reactions`).
  2. `chat.ws.broadcast.errors` — Số lỗi khi phát sự kiện STOMP qua `ChatRealtimePublisher`.
  3. `chat.ws.reconnect.count` — Số lần client kết nối lại WS sau khi rớt mạng (header `x-reconnect: true`).

### 5.3. Kịch bản kiểm thử & Demo Staging (`F10`)

| Mã | Kịch bản | Hành động | Kết quả kỳ vọng |
|---|---|---|---|
| **STG-01** | Realtime 2 trình duyệt | User A và B cùng mở 1 phòng chat; A gửi tin nhắn | B nhận `MESSAGE_CREATED` ngay lập tức; `seq` tăng đúng 1 đơn vị. |
| **STG-02** | Thu hồi quyền tức thì (`D12`) | Admin xóa B khỏi Group (hoặc `OWNER` xóa B khỏi Channel) | B nhận `ACCESS_REVOKED`, không còn nhận tin mới từ phòng; cố gửi REST bị chặn `404`/`403`. |
| **STG-03** | Admin transfer & Auto-archive `< 3` người | Admin duy nhất rời Group (còn `>= 3` người) khi chưa transfer → sau đó transfer và rời; kick/rời làm nhóm thường còn `< 3` người | Lần 1 bị `400 ADMIN_TRANSFER_REQUIRED`; sau transfer rời thành công `204`; nhóm thường còn `< 3` người thì Group auto-archive (`409 GROUP_ARCHIVED` khi gửi tin) và FE chuyển 2 người còn lại sang DM 1:1. |
| **STG-04** | Retry trùng `clientMessageId` | Gửi 2 lần cùng `clientMessageId` | Trả lại đúng 1 tin nhắn (`200 OK`), MongoDB không có bản ghi trùng. |
| **STG-05** | Kiểm tra log & 3 metrics | Giả lập rớt mạng reconnect / lỗi phát | Log ghi đúng cấu trúc an toàn và 3 chỉ số Micrometer tăng chính xác trên `/actuator/metrics`. |

---

## 6. Vận Hành MongoDB Retention TTL & Backup/Restore (Phiên 2 — `D24`)

### 6.1. Retention TTL Index (`_0008__ConfigureRetentionTtlChange`)
* **Biến môi trường cấu hình:**
  * `GO_CHAT_RETENTION_TTL_ENABLED` (mặc định `false` — tắt ở dev/test để không xóa nhầm dữ liệu kiểm thử).
  * `GO_CHAT_RETENTION_DAYS` (mặc định `365`, tối thiểu `1`).
* Khi `GO_CHAT_RETENTION_TTL_ENABLED=true` và `FLAMINGOCK_ENABLED=true`, changeset `chat-008-configure-retention-ttl` tạo (hoặc cập nhật qua `collMod` tránh lỗi `IndexOptionsConflict` khi thay đổi số ngày) 2 TTL index trên trường `createdAt`:
  * `chat_messages`: `ix_chat_messages_retention_ttl`
  * `chat_channel_posts`: `ix_chat_channel_posts_retention_ttl`
* **Lưu ý vận hành về file S3 (`D17b`):** MongoDB TTL chỉ tự xóa document trong `chat_messages` / `chat_channel_posts`, **không** tự gọi AWS S3 `DeleteObject`. Việc dọn object S3 của tin nhắn/bài viết hết hạn retention cần kết hợp S3 Lifecycle Rule trên prefix `chat/` hoặc job đối chiếu `chat_attachments` ở giai đoạn vận hành Production.

### 6.2. Quy trình Backup & Restore MongoDB (`docs/chat/scripts/`)
* **Yêu cầu công cụ:** Cài đặt `MongoDB Database Tools` (`mongodump`, `mongorestore`) trên máy vận hành / server CI, và nạp biến môi trường `GO_MONGO_URI` (tuyệt đối không hardcode mật khẩu vào script hay commit file backup lên Git).
* **Sao lưu (Backup) ra file nén `.archive.gz`:**
  ```powershell
  $env:GO_MONGO_URI = "mongodb://<user>:<pass>@<host>:27017/<db>?authSource=admin"
  .\docs\chat\scripts\backup-chat-mongodb.ps1 -OutputDir "D:\backups\chat-mongodb"
  ```
* **Khôi phục (Restore) phạm vi các collection `*.chat_*`:**
  ```powershell
  # Kiểm tra trước bằng -DryRun
  .\docs\chat\scripts\restore-chat-mongodb.ps1 -ArchivePath "D:\backups\chat-mongodb\chat-mongodb-20261207-070000Z.archive.gz" -DryRun

  # Chạy khôi phục thật (thêm -Drop nếu muốn thay thế toàn bộ dữ liệu chat hiện tại)
  .\docs\chat\scripts\restore-chat-mongodb.ps1 -ArchivePath "D:\backups\chat-mongodb\chat-mongodb-20261207-070000Z.archive.gz" -Drop
  ```
* **Khuyến nghị kiểm tra định kỳ:** Chạy backup tự động hằng ngày trước khung giờ thấp tải, giữ tối thiểu 7 bản gần nhất, và định kỳ test restore trên database Staging để xác nhận archive không bị hỏng và đủ toàn bộ indexes.

