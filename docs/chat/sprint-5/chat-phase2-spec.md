# Đặc Tả Kỹ Thuật & Hợp Đồng Triển Khai Module Chat — Phiên 2 (`chat-phase2-spec.md`)

> **Áp dụng bắt buộc cho cả 3 thành viên**: **Khang (TV1)** · **Luân (TV2)** · **Gia (TV3)**  
> **Trạng thái**: Đã chốt kiến trúc Phiên 2 (`D17–D24`) ngày 2026-12-07 — chờ rà soát trước khi tạo PR **Pha 2.0**  
> **Tài liệu liên quan**:
> - [chat-decisions-adr.md](./chat-decisions-adr.md) (`D01–D24`)
> - [chat-mongodb-schema.md](./chat-mongodb-schema.md)
> - [chat-dev-rules.md](./chat-dev-rules.md)
> - [chat-websocket-and-ops.md](./chat-websocket-and-ops.md)
> - Thiết kế Frontend: `fe_go/docs/chat/chat-design.md`

---

## 1. Phạm Vi & Bảng Chốt Quyết Định Phiên 2 (`D17–D24`)

Phiên 2 mở rộng Module Chat/Channel hoàn thiện các tính năng còn lại sau Phiên 1 (**không** triển khai role `VIEWER`, giữ WebSocket **1 instance** chưa dựng Redis):

| Mã | Chủ đề | Quyết định đã chốt | Chi tiết áp dụng |
|---|---|---|---|
| **D17** | **Hạ tầng lưu trữ Media (AWS S3)** | **AWS SDK v2 (`software.amazon.awssdk:s3`) + Private Bucket + Presigned URL** | FE upload thẳng lên S3 bằng **Presigned PUT URL (`300s`)**, xem/tải bằng **Presigned GET URL (`900s`)**. Biến env dùng prefix `GO_AWS_S3_*` (tuyệt đối không đặt `SPRING_*` trong `.env`). Hỗ trợ `GO_AWS_S3_ENDPOINT` tùy chọn để test `*IT` bằng LocalStack Testcontainers; `*Test` dùng Mockito stub `ChatMediaStorage`. |
| **D17b** | **Phạm vi, nén ảnh & vòng đời file S3** | **DM + Group + Channel Post (`PENDING` → `ATTACHED` → `DELETED`)** | Áp dụng cho **DM, Group và bài đăng Channel** (chưa áp dụng Comment Channel). **Nén ảnh phía Client**: Canvas API chuyển `JPG/PNG/WEBP` → `WebP` chất lượng `0.82`, cạnh dài tối đa `1920px`; bỏ qua `GIF` động và ảnh `< 200KB`; tài liệu giữ nguyên. Hạn mức: tối đa **5 file/tin DM-Group**, **10 file/bài Channel**; Ảnh `<= 10MB` (`image/jpeg`, `image/png`, `image/webp`, `image/gif`), Tài liệu `<= 25MB` (`pdf`, `doc/docx`, `xls/xlsx`, `ppt/pptx`, `txt`, `csv`, `zip`; chặn `svg/html/exe`). Cho phép gửi chỉ có file (`content` rỗng khi có `attachmentIds`). File `PENDING` quá **24h** được `@Scheduled` dọn cả DB + S3; khi thu hồi tin / xóa mềm bài, attachment chuyển `DELETED` (chặn cấp Presigned GET ngay) và dọn object S3 theo lịch giữ audit (`BR-ARC-01`). |
| **D18** | **Ghim (`Pin`)** | **Tối đa 5 mục/phòng** | **DM & Group:** mọi thành viên `ACTIVE` đều được ghim/bỏ ghim (`D-V2-03`). **Channel:** chỉ Project `OWNER` (Project Channel) hoặc `roomRole = ADMIN` (Global Channel) đang `ACTIVE` mới được ghim/bỏ ghim bài đăng. Vượt `5` mục trả `409 PIN_LIMIT_REACHED`. Tự động gỡ ghim khi tin bị thu hồi hoặc bài đăng bị xóa mềm. |
| **D19** | **Mention (`@`)** | **Tag cá nhân + `@all`/`@everyone`** | Lưu `mentionedAccountIds: List<UUID>` và `mentionAll: boolean`. Thành viên `ACTIVE` trong Group & Channel được dùng `@all`/`@everyone`; **chặn `@all`/`@everyone` trong DM 1–1 và Self-Chat** (`D-V2-02`). FE hiển thị/highlight đồng bộ theo chuẩn `@name` / `@all` của `fe_go`. |
| **D20** | **Code block (`<>`)** | **Markdown an toàn phía Client (Chặng 2A)** | Chặng 2A giữ văn bản thuần + hỗ trợ chèn inline code `` `code` `` và fenced block ` ``` `; render bằng component React thuần (`chat-code-text.tsx`, **tuyệt đối không** lưu `HTML` và **không** dùng `dangerouslySetInnerHTML`), không phát sinh trường mới ở MongoDB. Phần `Rich Text HTML + HTML sanitization` (`Create Rich Text Blog Posts`) chuyển sang **Chặng 2B**. |
| **D21** | **Tắt thông báo phòng (`Mute`)** | **`muted` trên `chat_room_members`** | Endpoint `PUT /api/v1/chat/rooms/{roomId}/mute` cập nhật `muted: boolean` cho caller trên từng phòng (DM/Group/Channel). Khi `muted = true`, vẫn cập nhật badge số chưa đọc trong màn chat nhưng **không** tạo chuông/SSE ở module `notification`; đồng thời phát `ROOM_MUTE_UPDATED` tới riêng `/user/queue/chat.notifications` để đồng bộ nhiều tab. |
| **D22** | **Channel Search & Unread Badge** | **Search bài Channel + `lastSeq`/`lastReadSeq`** | Thêm `GET .../posts/search` (tìm theo `title` / `content`, bỏ qua bài đã xóa mềm) và bật cơ chế `lastSeq`/`lastReadSeq` trên Channel tương tự DM/Group để hiển thị badge chưa đọc. |
| **D23** | **In-App Notification (Chuông + SSE)** | **Flyway `V25` + `ChatNotificationRequestedEvent`** | Cho phép `notifications.project_id` nhận `NULL` (`V25`); bổ sung hàm ghi trực tiếp không cần PG transaction trong `NotificationService`. Module `chat` phát `ChatNotificationRequestedEvent` ở `com.go.go.chat.contract` sang `notification` listener cho: `@mention` (`@user` / `@all`), bài `ANNOUNCEMENT` mới trong Channel, và yêu cầu duyệt thành viên (`MEMBER_JOIN_REQUESTED`), tôn trọng `muted`. |
| **D24** | **Vận hành MongoDB & Loại trừ** | **TTL Retention + Backup/Restore; Không Redis, Không `VIEWER`** | Bổ sung TTL retention cấu hình qua env (mặc định tắt ở dev/test, bật `365` ngày qua `GO_CHAT_RETENTION_TTL_ENABLED=true`) và script/runbook `mongodump` / `mongorestore`. Giữ WebSocket 1 instance; `ProjectRole.VIEWER` (`D-V2-06`), Invitation Link (`D-V2-05`), Scheduled Post (`D-V2-10`), Presence (`D-V2-08`) và RabbitMQ/Redis (`D-V2-12`) tiếp tục đẩy sang pha sau. |

> **Quy tắc kiểm duyệt & trả lời tin nhắn (`D-V2-04`, `D-V2-07`):**
> - **Moderation (`D-V2-07`):** Quyền chung của `OWNER` / `ADMIN` chỉ được phép **xóa mềm, thu hồi hoặc ẩn** tin nhắn / bài đăng của thành viên — **không được phép sửa** nội dung của người khác (chỉ tác giả được sửa).
> - **Reply tin đã thu hồi (`D-V2-04`):** Không cho tạo Reply mới vào tin nhắn đã thu hồi (`409 MESSAGE_ALREADY_REVOKED`); Reply đã tồn tại vẫn giữ tham chiếu placeholder.
> - **Ghi chú đề xuất pha sau (`D-V2-05`, `D-V2-08`, `D-V2-10`, `D-V2-11`, `D-V2-12`):** Invitation Link (nếu làm sau): sống tối đa 1 tuần, tối đa 100 người/nhóm, `requireApproval` cho phép duyệt hàng loạt; Presence (đợt Redis): chỉ hiện Online/Last Seen cho người cùng Project hoặc cùng Group/DM + tùy chọn ẩn cá nhân; Scheduled Post (nếu làm sau): hủy lịch tự động đăng bài nếu tác giả bị xóa khỏi Channel; Search: bắt đầu bằng MongoDB index; Production HA (RabbitMQ/Redis): Local/Dev/Staging chạy single-node Docker, Production cấu hình HA/persistence/backup theo SLA cùng DevOps (anh Tiến).

---

## 2. Kiến Trúc AWS S3, Nén Ảnh Client & Bảo Mật Upload (`D17`, `D17b`)

### 2.1. Biến môi trường & cấu hình (`CON-CHAT-03`)

Đặt trong `be_go/.env` khi chạy local và Secrets môi trường `prod` (**tuyệt đối không** khai báo biến prefix `SPRING_*`):

```dotenv
GO_AWS_S3_BUCKET=growth-lab-chat-media-dev
GO_AWS_S3_REGION=ap-southeast-1
GO_AWS_S3_ACCESS_KEY=...
GO_AWS_S3_SECRET_KEY=...
GO_AWS_S3_ENDPOINT=
GO_AWS_S3_PRESIGN_PUT_TTL_SECONDS=300
GO_AWS_S3_PRESIGN_GET_TTL_SECONDS=900
GO_CHAT_RETENTION_TTL_ENABLED=false
GO_CHAT_RETENTION_DAYS=365
```

- Khi `GO_AWS_S3_ENDPOINT` để trống, SDK kết nối thẳng AWS S3 chuẩn theo `GO_AWS_S3_REGION`.
- Khi chạy `*IT` test với LocalStack (`Testcontainers`), Spring test gán `GO_AWS_S3_ENDPOINT` động trỏ tới container kèm `pathStyleAccessEnabled(true)`.

### 2.2. Yêu cầu cấu hình AWS S3 Bucket (Nhóm tạo 1 bucket Private trước khi code S3)

1. **Block all public access**: Bật `ON` 4/4 tùy chọn trên Bucket.
2. **IAM Policy tối thiểu cho backend user**: chỉ cấp `s3:PutObject`, `s3:GetObject`, `s3:DeleteObject`, `s3:HeadObject` trên `arn:aws:s3:::<bucket>/chat/*`.
3. **Bucket CORS** (bắt buộc để trình duyệt PUT thẳng từ FE):

```json
[
  {
    "AllowedHeaders": ["Content-Type", "Content-Length"],
    "AllowedMethods": ["PUT", "GET", "HEAD"],
    "AllowedOrigins": [
      "http://localhost:3000",
      "https://<cloudflare-prod-domain>"
    ],
    "ExposeHeaders": ["ETag"],
    "MaxAgeSeconds": 3600
  }
]
```

### 2.3. Nén ảnh phía Client (`fe_go`) trước khi xin Presigned PUT

Tạo helper dùng chung (ví dụ `fe_go/src/features/chat/chat-media-upload.ts`) chạy trước bước gọi API `presign`:
- Nếu file là `image/jpeg`, `image/png`, `image/webp` **và** kích thước `>= 200KB`: vẽ qua `<canvas>`, scale giữ tỷ lệ sao cho cạnh dài nhất `<= 1920px`, xuất ra `image/webp` với `quality = 0.82` (đổi tên đuôi tương ứng `.webp` khi gửi metadata lên BE). Nếu kết quả nén không nhỏ hơn file gốc thì giữ file gốc.
- Nếu file là `image/gif` (tránh mất animation) hoặc ảnh `< 200KB` hoặc file tài liệu (`pdf/docx/xlsx/pptx/txt/csv/zip`): **giữ nguyên file gốc**.
- Nếu tổng dung lượng hoặc định dạng vẫn vượt ngưỡng sau nén: chặn ngay tại UI trước khi gọi BE.

### 2.4. Whitelist MIME, Hạn mức & Luồng Presigned URL

| Loại | MIME Types được phép | Kích thước tối đa | Nén Client |
|---|---|---|---|
| **Ảnh** | `image/jpeg`, `image/png`, `image/webp`, `image/gif` | `10 MB` (`10 * 1024 * 1024` bytes) | `JPG/PNG/WEBP >= 200KB` → `WebP` (`0.82`, max `1920px`) |
| **Tài liệu** | `application/pdf`, `application/msword`, `application/vnd.openxmlformats-officedocument.wordprocessingml.document`, `application/vnd.ms-excel`, `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`, `application/vnd.ms-powerpoint`, `application/vnd.openxmlformats-officedocument.presentationml.presentation`, `text/plain`, `text/csv`, `application/zip`, `application/x-zip-compressed` | `25 MB` (`25 * 1024 * 1024` bytes) | Giữ nguyên |
| **Chặn cứng** | `image/svg+xml`, `text/html`, `.exe`, `.bat`, `.sh`, `.js`, file không khớp whitelist | Từ chối `400 ATTACHMENT_TYPE_NOT_ALLOWED` | — |

- **S3 Object Key chuẩn**: `chat/{roomId}/{yyyy}/{MM}/{attachmentId}.{ext}` (không lấy path do client truyền lên).
- **Bảo mật kiểm chứng khi gắn vào tin nhắn / bài đăng**:
  1. Kiểm tra `attachmentIds` tồn tại, thuộc đúng `roomId`, thuộc đúng `uploaderAccountId == callerAccountId`, đang có `status == PENDING` và `expiresAt > now`.
  2. Gọi S3 `HeadObject` xác nhận file thực sự đã có trên S3 (nếu chưa có → `400 ATTACHMENT_UPLOAD_INCOMPLETE`) và dung lượng S3 thực tế nằm trong giới hạn cho phép (`contentLength <= maxAllowedBytes`).
  3. Chuyển atomic `status = ATTACHED`, gán `targetType` (`MESSAGE` | `CHANNEL_POST`) và `targetId`.

```mermaid
sequenceDiagram
    autonumber
    actor FE as Client (fe_go)
    participant API as BE ChatAttachmentController
    participant Mongo as chat_attachments
    participant S3 as AWS S3 (Private Bucket)

    FE->>FE: Compress image via Canvas (WebP 0.82, max 1920px)
    FE->>API: POST /api/v1/chat/rooms/{roomId}/attachments/presign
    API->>Mongo: Insert chat_attachments (status=PENDING, expiresAt=+24h)
    API->>S3: Generate Presigned PUT URL (TTL 300s, Content-Type fixed)
    API-->>FE: { attachmentId, uploadUrl, storageKey, expiresAt }
    FE->>S3: HTTP PUT file bytes to uploadUrl
    FE->>API: POST /messages (or /posts) with attachmentIds[]
    API->>S3: HeadObject(storageKey) verify exists & size
    API->>Mongo: Update attachment status=ATTACHED, targetId=...
    API-->>FE: Created Message/Post with attachment metadata
    Note over FE,API: Khi user khác xem hoặc tải file
    FE->>API: GET /api/v1/chat/rooms/{roomId}/attachments/{attachmentId}/url
    API->>Mongo: Verify ACTIVE room member & status == ATTACHED
    API->>S3: Generate Presigned GET URL (TTL 900s, inline/attachment)
    API-->>FE: { downloadUrl, expiresAt }
```

---

## 3. Mở Rộng MongoDB Schema & Flamingock Migrations (`chat-006+`)

### 3.1. Collection mới `chat_attachments`

| Trường BSON | Kiểu | Ràng buộc / Ý nghĩa |
|---|---|---|
| `_id` | `UUID` | `attachmentId` |
| `roomId` | `UUID` | Tham chiếu `chat_rooms._id` |
| `projectId` | `UUID \| null` | `null` cho DM & Global |
| `uploaderAccountId` | `UUID` | Người xin presign |
| `storageKey` | `string` | Unique key `chat/{roomId}/{yyyy}/{MM}/{attachmentId}.{ext}` |
| `originalFilename` | `string` | Tên file đã sanitize (`1..255` ký tự) |
| `contentType` | `string` | MIME thuộc whitelist |
| `mediaKind` | `string` | `IMAGE` \| `DOCUMENT` |
| `sizeBytes` | `long` | Kích thước khai báo & xác nhận qua `HeadObject` |
| `status` | `string` | `PENDING` \| `ATTACHED` \| `DELETED` |
| `targetType` | `string \| null` | `MESSAGE` \| `CHANNEL_POST` |
| `targetId` | `UUID \| null` | `messageId` hoặc `postId` sau khi gửi thành công |
| `createdAt` | `date` | Thời điểm tạo record `PENDING` |
| `attachedAt` | `date \| null` | Thời điểm gắn vào tin nhắn / bài đăng |
| `deletedAt` | `date \| null` | Thời điểm thu hồi tin nhắn / xóa bài hoặc dọn orphan |

**Indexes cho `chat_attachments`:**
- `uq_chat_attachments_storageKey` (`unique`): `{ storageKey: 1 }`
- `ix_chat_attachments_pending_createdAt`: `{ createdAt: 1 }` với `partialFilterExpression: { status: "PENDING" }` *(tối ưu riêng cho `ChatAttachmentCleanupJob` quét toàn hệ thống quá hạn 24h mà không bị `COLLSCAN`)*
- `ix_chat_attachments_target`: `{ targetType: 1, targetId: 1 }` *(batch load attachment khi trả trang tin nhắn/bài đăng & dọn khi thu hồi/xóa)*

### 3.2. Các trường bổ sung trên Collections hiện hữu

1. **`chat_messages`**:
   - `attachmentIds: UUID[]` *(nullable / mặc định rỗng; max 5 phần tử)*
   - `mentionedAccountIds: UUID[]` *(nullable)*
   - `mentionAll: boolean` *(default `false`)*
   - `pinnedAt: date | null`, `pinnedBy: UUID | null`
   - *(Cập nhật validator/code cho phép `content == null` hoặc rỗng **chỉ khi** `attachmentIds` không rỗng hoặc `sharedPostId != null`)*
2. **`chat_channel_posts`**:
   - `attachmentIds: UUID[]` *(nullable / mặc định rỗng; max 10 phần tử)*
   - `mentionedAccountIds: UUID[]` *(nullable)*
   - `mentionAll: boolean` *(default `false`)*
   - `pinnedAt: date | null`, `pinnedBy: UUID | null`
   - Index bổ sung: `ix_channel_posts_pinned`: `{ channelId: 1, pinnedAt: -1 }` *(partial filter `pinnedAt: { $type: "date" }`, `deletedAt: null`)*
3. **`chat_room_members`**:
   - `muted: boolean` *(default `false` — tắt thông báo ngoài màn chat cho phòng này)*
   - `lastReadSeq`: bật dùng chung cả cho thành viên `CHANNEL` (`>= 0L`)
4. **`chat_rooms`**:
   - `lastSeq`: bật cập nhật nguyên tử cho cả `CHANNEL` (qua `ChatRoomSequenceRepository`) để tính `unreadCount` trên Channel.

### 3.3. Flamingock Changesets (`com.go.go.chat.migration`)

- **`_0006__CreateChatAttachmentsChange`** (`chat-006-create-chat-attachments`): tạo collection `chat_attachments` + `$jsonSchema` + 3 indexes.
- **`_0007__AddPhase2FieldsToMessagesPostsMembersChange`** (`chat-007-add-phase2-fields`): cập nhật `$jsonSchema` (nới `content` cho phép null khi có đính kèm trên `chat_messages`/`chat_channel_posts`, thêm `pinnedAt`/`pinnedBy`/`mentionedAccountIds`/`mentionAll`/`attachmentIds`/`muted`) và tạo partial index `pinnedAt` cho `chat_messages` (`{ roomId: 1, pinnedAt: -1 }`), `chat_channel_posts`, cùng text/search index phù hợp cho tìm kiếm bài Channel.
- **`_0008__ConfigureRetentionTtlChange`** (`chat-008-configure-retention-ttl`): chỉ tạo/đồng bộ TTL index khi `GO_CHAT_RETENTION_TTL_ENABLED=true` (tránh xóa nhầm dữ liệu dev/test).

---

## 4. Hợp Đồng REST API, `ErrorCode` & `ChatEventType` Phiên 2

### 4.1. Danh sách Endpoint mới / mở rộng (`/api/v1/...`)

| Mảng | Method & Endpoint | Người phụ trách | Mô tả chính |
|---|---|---|---|
| **Attachments (Core)** | `POST /api/v1/chat/rooms/{roomId}/attachments/presign` | **Khang (2.0-B)** | Kiểm tra `ACTIVE` member + room chưa archive, validate MIME/size/quota, lưu `PENDING`, trả Presigned PUT URL (`300s`). |
| **Attachments (Core)** | `GET /api/v1/chat/rooms/{roomId}/attachments/{attachmentId}/url` | **Khang (2.0-B)** | Kiểm tra `ACTIVE` member & `status == ATTACHED` (tôn trọng `visibleFromSeq` với Group), trả Presigned GET URL (`900s`). |
| **Attachments (Core)** | `DELETE /api/v1/chat/rooms/{roomId}/attachments/{attachmentId}` | **Khang (2.0-B)** | Cho phép uploader hủy file đang `PENDING` trước khi gửi (xóa record + S3 object). |
| **Messages (DM/Group)** | `POST /api/v1/chat/rooms/{roomId}/messages`<br>`PATCH /api/v1/chat/rooms/{roomId}/messages/{messageId}` *(mở rộng)* | **Khang (2.1)** | `POST` nhận `attachmentIds`, `mentionedAccountIds`, `mentionAll`; cho phép `content` rỗng nếu có `attachmentIds`. `PATCH` (`UpdateChatMessageRequest`) bỏ `@NotBlank` cứng trên DTO (validate qua `ChatMessageValidator` theo file/share sẵn có), hỗ trợ cập nhật `mentionedAccountIds` & `mentionAll` và chỉ bắn `CHAT_MENTION` cho người được tag mới thêm. |
| **Pin (DM/Group)** | `GET /api/v1/chat/rooms/{roomId}/messages/pinned`<br>`POST /api/v1/chat/rooms/{roomId}/messages/{messageId}/pin`<br>`DELETE /api/v1/chat/rooms/{roomId}/messages/{messageId}/pin` | **Khang (2.1)** | Tối đa 5 mục ghim/phòng (`409 PIN_LIMIT_REACHED`); mọi `ACTIVE` member đều ghim/bỏ ghim được; tự gỡ khi thu hồi tin. |
| **Mute (All Rooms)** | `PUT /api/v1/chat/rooms/{roomId}/mute` | **Khang (2.0-B)** | Body `{ "muted": true \| false }`; trả `200 OK` trạng thái mới trên `chat_room_members` và phát `ROOM_MUTE_UPDATED` tới `/user/queue/chat.notifications`. |
| **Channel Posts** | `POST .../chat-channels/{channelId}/posts`<br>`PATCH .../chat-channels/{channelId}/posts/{postId}` *(mở rộng)* | **Gia (2.1)** | `POST` nhận `attachmentIds` (tối đa 10), `mentionedAccountIds`, `mentionAll` trên cả Project & Global Channel. `PATCH` (`ChatChannelPostUpdateRequest`) bỏ `@NotBlank` cứng (nới qua Validator khi bài đã có file/share), cho phép cập nhật lại `mentionedAccountIds` & `mentionAll` (chỉ bắn `CHAT_MENTION` cho người mới tag thêm). |
| **Channel Search** | `GET /api/v1/projects/{projectId}/chat-channels/{channelId}/posts/search?q=...`<br>`GET /api/v1/chat/channels/{channelId}/posts/search?q=...` | **Gia (2.1)** | Tìm bài chưa bị xóa mềm theo `title` / `content` (`limit` mặc định 20, max 50). |
| **Channel Pin** | `GET .../posts/pinned`, `POST .../posts/{postId}/pin`, `DELETE .../posts/{postId}/pin` | **Gia (2.1)** | Tối đa 5 bài ghim/Channel (`409 PIN_LIMIT_REACHED`); chỉ Project `OWNER` (Project Channel) hoặc `roomRole = ADMIN` (Global Channel) đang `ACTIVE`. |
| **Channel Read-State** | `PUT /api/v1/chat/rooms/{roomId}/read-state` *(mở rộng)* | **Khang (2.0-B) + Gia (2.1)** | `ChatReadStateServiceImpl` (Khang 2.0-B) hỗ trợ `CHANNEL` & phát `CHANNEL_READ_STATE_UPDATED`; `ChatChannelPostServiceImpl` (Gia 2.1) tăng `lastSeq` khi tạo bài mới. |

> **Lưu ý DTO trả về:**
> - `ChatMessageResponse` và `ChatChannelPostResponse` trả danh sách `List<ChatAttachmentSummaryResponse>` (`attachmentId`, `originalFilename`, `contentType`, `mediaKind`, `sizeBytes`) + `mentionedAccountIds` + `mentionAll` + `pinnedAt` + `pinnedBy`. Không trả URL S3 hết hạn cứng trong list message; FE gọi endpoint `/attachments/{id}/url` khi render preview/click tải (cache ngắn ở client theo `expiresAt`).
> - Bổ sung trường `boolean muted` vào cả **`ChatRoomSummaryResponse`**, **`DirectMessageRoomResponse`**, **`ChatGroupDetailResponse`** và **`ChatChannelDetailResponse`** (kèm `unreadCount` cho `CHANNEL`) để mọi màn danh sách và Info Drawer đều hiển thị ngay trạng thái tắt thông báo của caller.

### 4.2. Bổ sung `ErrorCode` (`com.go.go.common.ErrorCode`)

| Hằng số `ErrorCode` | HTTP Status | Ý nghĩa |
|---|---|---|
| `PIN_LIMIT_REACHED` | `409 Conflict` | Phòng đã đủ `5` mục ghim, cần bỏ ghim bớt trước khi ghim mới |
| `ATTACHMENT_NOT_FOUND` | `404 Not Found` | Không tìm thấy attachment trong phòng hoặc người gọi không thuộc phòng |
| `ATTACHMENT_INVALID_STATE` | `409 Conflict` | Attachment không ở trạng thái `PENDING` (hoặc đã `DELETED` / đã gắn vào mục khác) |
| `ATTACHMENT_TYPE_NOT_ALLOWED` | `400 Bad Request` | MIME type không nằm trong whitelist hoặc thuộc danh sách chặn (`svg/html/exe`) |
| `ATTACHMENT_SIZE_EXCEEDED` | `400 Bad Request` | Dung lượng vượt ngưỡng (`10MB` ảnh / `25MB` tài liệu) hoặc vượt quota `5`/`10` file |
| `ATTACHMENT_UPLOAD_INCOMPLETE` | `400 Bad Request` | Attachment chưa được client PUT lên AWS S3 khi gửi tin nhắn/bài đăng |

### 4.3. Bổ sung `ChatEventType` (`com.go.go.chat.enums.ChatEventType`)

Bổ sung 6 event mới (ngoài 21 event đã có):
- `MESSAGE_PINNED`
- `MESSAGE_UNPINNED`
- `POST_PINNED`
- `POST_UNPINNED`
- `CHANNEL_READ_STATE_UPDATED`
- `ROOM_MUTE_UPDATED` *(chỉ phát riêng tới user qua `/user/queue/chat.notifications` bằng `publishToUser`, tuyệt đối không broadcast ra topic phòng)*

---

## 5. Cầu Nối In-App Notification (`D23`, `V25` & Ranh Giới ArchUnit)

`ChatModuleBoundaryTest` cấm module `chat` phụ thuộc vào `notification` hoặc JPA/Flyway, nên cầu nối bắt buộc đi theo chiều **từ `notification` sang `chat.contract` qua Spring ApplicationEvent**:

1. **Flyway Migration (`be_go/src/main/resources/db/migration/V25__allow_nullable_project_id_in_notifications.sql`)**:
   - `ALTER TABLE notifications ALTER COLUMN project_id DROP NOT NULL;` *(để lưu được thông báo từ DM & Global Group/Channel vốn có `projectId = null`)*.
   - Bổ sung nhánh format localized summary trong `NotificationSummaryLocalizer` cho 3 `eventType` mới:
     - `CHAT_MENTION` (`targetType = "CHAT_MESSAGE"` hoặc `"CHANNEL_POST"`)
     - `CHAT_CHANNEL_ANNOUNCEMENT` (`targetType = "CHANNEL_POST"`)
     - `CHAT_JOIN_REQUESTED` (`targetType = "CHAT_ROOM"`)
2. **`NotificationService`**: thêm method `publishDirect(...)` cho phép lưu + đẩy SSE (`NotificationDeliveryService.persist(...)`) bên ngoài transaction PostgreSQL (vì service Chat chạy trên MongoDB, không mở `@Transactional` của JPA).
3. **Contract Event tại `com.go.go.chat.contract.ChatNotificationRequestedEvent`** *(chỉ chứa scalar `UUID`, `String`, `Instant`, `Set<UUID>` — không lộ `@Document` MongoDB)*:
   - Service Chat lọc bỏ người gửi và mọi thành viên có `muted == true` trước khi phát `ApplicationEventPublisher`.
   - Listener ở `com.go.go.notification.listener.ChatNotificationEventListener` (`@Async`, lắng nghe `ChatNotificationRequestedEvent`) gọi `NotificationService.publishDirect(...)` để ghi bảng `notifications` và đẩy SSE tới chuông Topbar `/notifications/stream`.

---

## 6. Vận Hành MongoDB Retention TTL & Backup/Restore (`D24`)

1. **TTL Index cấu hình động**:
   - Biến env `GO_CHAT_RETENTION_TTL_ENABLED` (mặc định `false`) & `GO_CHAT_RETENTION_DAYS` (mặc định `365`).
   - Khi bật `true`, Flamingock `_0008__ConfigureRetentionTtlChange` (hoặc `ChatMongoIndexInitializer`) tạo TTL index trên `createdAt` (`expireAfterSeconds = days * 86400`) cho `chat_messages` và `chat_channel_posts`.
2. **Backup & Restore Script/Runbook (`be_go/docs/chat/scripts/`)**:
   - Bổ sung `backup-chat-mongodb.ps1` (gọi `mongodump --uri="$env:GO_MONGO_URI" --archive=... --gzip`) và `restore-chat-mongodb.ps1` (`mongorestore --gzip --nsInclude=...`), kèm hướng dẫn kiểm tra & khôi phục định kỳ trong [chat-websocket-and-ops.md](./chat-websocket-and-ops.md).

---

## 7. Ánh Xạ Toàn Bộ 30 User Story, Lộ Trình 2 Chặng & Chia Việc Nhóm

> **Nguyên tắc đồng bộ thực tế:**
> - Giữ nguyên **Chat 1:1 (`DM`) và Tự nhắn (`Self-Chat`)** đang hoạt động ổn định từ Phiên 1 (không áp dụng ghi chú cũ *"không DM 1–1"* trong bản nháp US).
> - Mọi tệp dùng chung (`pom.xml`, `ErrorCode`, `ChatEventType`, `@Document`, `dto/`, `contract/`, `types.ts`) đã được **khóa xong ở PR 2.0-A** (đã hợp nhất vào `develop`). Sang các nhánh song song, mỗi thành viên chỉ sửa đúng phạm vi tệp mình sở hữu.

### 7.0. Bảng Phân Công Chi Tiết Từng User Story (Đủ 30 US)

| STT | Tên User Story | Trạng thái / Chặng | Người phụ trách | Công việc cụ thể & ghi chú |
|---|---|---|---|---|
| 1 | **Gửi & nhận tệp đính kèm trong Chat** *(Send and Receive File Attachments)* | **Chặng 2A** | **Khang (TV1)** | **Đã xong** phần lõi `AWS S3` (`ChatAttachmentServiceImpl`, `ChatAttachmentController`, `ChatAttachmentCleanupJob`), nối `ChatMessageServiceImpl` và giao diện tải/xem ảnh Chat 1:1 & `Self-Chat`. Còn nối giao diện đính kèm cho màn Group. |
| 2 | **Trả lời tin nhắn** *(Reply to Message)* | **Đã xong từ V1** | **Khang (TV1)** | Đã triển khai trong `ChatMessageServiceImpl` cho cả DM & Group (chặn trả lời tin đã thu hồi `409 MESSAGE_ALREADY_REVOKED`). |
| 3 | **Thả cảm xúc tin nhắn nhóm** *(React to Group Messages)* | **Đã xong từ V1** | **Khang (TV1)** | Đã triển khai cho cả DM & Group với 6 loại cố định (`LIKE`, `HEART`, `LAUGH`, `WOW`, `SAD`, `ANGRY`), mỗi tài khoản 1 cảm xúc/tin. |
| 4 | **Nhắc tên thành viên** *(Mention Group Members)* | **Chặng 2A** | **Khang (TV1)** | Lưu `mentionedAccountIds` + `mentionAll`, hỗ trợ `@all`/`@everyone` trong Group & Channel (chặn `@all` trong DM 1:1 & `Self-Chat`), phát `ChatNotificationRequestedEvent`. |
| 5 | **Ghim & bỏ ghim tin nhắn** *(Pin and Unpin Group Messages)* | **Chặng 2A** | **Khang (TV1)** | API & UI ghim/bỏ ghim tin nhắn DM & Group, tối đa 5 mục/phòng (`409 PIN_LIMIT_REACHED`), mọi thành viên `ACTIVE` đều ghim/bỏ ghim được, tự gỡ khi thu hồi. |
| 6 | **Tìm kiếm tin nhắn nhóm** *(Search Group Messages)* | **Đã xong cơ bản từ V1** | **Khang (TV1)** | Đã có `GET /api/v1/chat/rooms/{roomId}/messages/search` tìm theo từ khóa và tôn trọng `visibleFromSeq`. |
| 7 | **Hiển thị đang nhập tin nhắn** *(Display Typing Indicator)* | **Chặng 2B** | **Luân (TV2)** *(BE)*<br>**Khang (TV1)** *(FE)* | Luân làm lưu trạng thái tạm `TTL` trên `Redis` + phát sự kiện WebSocket; Khang gắn hiển thị "đang nhập..." lên khung chat. |
| 8 | **Hiển thị trạng thái trực tuyến** *(Display Account Online Presence)* | **Chặng 2B** | **Luân (TV2)** *(BE)*<br>**Khang (TV1)** *(FE)* | Luân làm `Online`/`Offline`/`Last Seen` đa thiết bị trên `Redis` (chỉ hiện cho người cùng Project/Group/DM + tùy chọn ẩn cá nhân); Khang gắn chấm trạng thái lên UI. |
| 9 | **Quản lý thông báo trong ứng dụng** *(Manage In-App Notifications)* | **Chặng 2A** | **Luân (TV2)** | Flyway `V25` (cho phép `project_id` rỗng), `NotificationService.publishDirect(...)`, `ChatNotificationEventListener`, nối chuông & luồng đẩy `SSE` mở thẳng tới phòng/bài viết trên FE. |
| 10 | **Tùy chỉnh & tắt thông báo phòng** *(Manage Notification Preferences and Mute Rooms)* | **Chặng 2A** | **Khang (TV1)** *(API & DM)*<br>**Luân (TV2)** *(Group UI)*<br>**Gia (TV3)** *(Channel UI)* | Khang làm `PUT /api/v1/chat/rooms/{roomId}/mute`, phát `ROOM_MUTE_UPDATED` và nút Mute ở DM; Luân làm nút Mute ở Group Info & Global Hub; Gia làm nút Mute ở Channel. |
| 11 | **Quản lý hồ sơ & thông tin nhóm** *(Manage Group Profile and Information)* | **Tên/mô tả: Đã xong V1**<br>**Ảnh đại diện: Chặng 2B** | **Luân (TV2)** | Đổi tên và mô tả nhóm đã có từ V1 (`PATCH /{groupId}`); phần cập nhật ảnh đại diện nhóm dời sang Chặng 2B. |
| 12 | **Tạo & quản lý link mời vào nhóm** *(Generate and Manage Group Invitation Links)* | **Không áp dụng ở Phiên 2** | *Chưa phân công* | Không làm trong đợt này (chỉ ghi nhận đề xuất cho pha sau: link sống tối đa 1 tuần, tối đa 100 người/nhóm, duyệt hàng loạt). |
| 13 | **Tạo bài đăng `Rich Text`** *(Create Rich Text Blog Posts)* | **Chặng 2B** | **Gia (TV3)** | Chặng 2A giữ văn bản thuần + khối mã lệnh `Markdown` an toàn (`chat-code-text.tsx`, `D20`). Phần `Rich Text` (`Bold`, `Italic`, `Underline`, `Heading`, `List`, `Hyperlink`) + thư viện lọc làm sạch `HTML` chống `XSS` ở cả BE & FE chuyển sang Chặng 2B. |
| 14 | **Đính kèm ảnh & tài liệu vào bài đăng Kênh** *(Attach Media and Files to Blog Posts)* | **Chặng 2A** | **Gia (TV3)** | Nối lõi `AWS S3` của Khang vào `ChatChannelPostServiceImpl` & UI bài đăng Kênh, giới hạn tối đa 10 tệp/bài, tự vô hiệu hóa khi xóa mềm bài. |
| 15 | **Bình luận bài đăng Kênh** *(Comment on Blog Posts)* | **Đã xong từ V1** | **Gia (TV3)** | Đã có đủ API tạo/xem/sửa/xóa mềm bình luận (`POST/GET/PATCH/DELETE .../posts/{postId}/comments`) và sự kiện WebSocket. |
| 16 | **Thả cảm xúc bài đăng Kênh** *(React to Blog Posts)* | **Đã xong từ V1** | **Gia (TV3)** | Đã triển khai 6 loại cố định (`LIKE..ANGRY`), mỗi tài khoản 1 cảm xúc/bài. |
| 17 | **Ghim bài đăng Kênh** *(Pin and Feature Blog Posts)* | **Chặng 2A** | **Gia (TV3)** | API & nút `Pin` danh sách bài đã ghim trên Kênh, tối đa 5 bài/Kênh (`409 PIN_LIMIT_REACHED`), chỉ Project `OWNER` (Project Channel) hoặc `roomRole = ADMIN` (Global Channel) đang `ACTIVE` được ghim/bỏ ghim (`D18`), tự gỡ khi xóa mềm. |
| 18 | **Tìm kiếm & lọc bài đăng Kênh** *(Search and Filter Blog Posts)* | **Chặng 2A** | **Gia (TV3)** | API `GET .../posts/search` tìm theo tiêu đề/nội dung (bỏ qua bài đã xóa mềm) + giao diện tìm kiếm trên Kênh; kết hợp bật badge số bài chưa đọc Channel (`lastSeq`/`lastReadSeq`). |
| 19 | **Lưu nháp & hẹn giờ đăng bài** *(Save Draft and Schedule Blog Posts)* | **Không áp dụng ở Phiên 2** | *Chưa phân công* | Không làm trong đợt này (nếu làm pha sau sẽ tự hủy lịch nếu tác giả bị xóa khỏi Kênh). |
| 20 | **Nhận thông báo bài đăng Kênh** *(Receive Blog Channel Notifications)* | **Chặng 2A** | **Gia (TV3)** *(phát sự kiện)*<br>**Luân (TV2)** *(nhận & đẩy chuông)* | Gia phát `ChatNotificationRequestedEvent` khi có bài `ANNOUNCEMENT` hoặc `@mention` (bỏ qua người tắt thông báo); Luân xử lý ghi bảng thông báo & đẩy chuông `SSE`. |
| 21 | **Tích hợp hạ tầng nhắn tin `RabbitMQ`** *(Integrate RabbitMQ Messaging Infrastructure)* | **Chặng 2B** | **Gia (TV3)** | Tích hợp `Spring AMQP`, cấu hình `ConnectionFactory`/`RabbitTemplate` tập trung, `Topic Exchange`, chuẩn hóa `Event Envelope` và `Publisher Confirmation`. |
| 22 | **Triển khai mẫu `Transactional Outbox`** *(Implement Transactional Outbox Pattern)* | **Chặng 2B** | **Gia (TV3)** | Tạo bảng `outbox_events`, ghi dữ liệu nghiệp vụ và sự kiện trong cùng giao dịch `MongoDB Replica Set`, worker nền đẩy sự kiện có xác nhận và thử lại. |
| 23 | **Xây dựng `Consumer` `RabbitMQ` tin cậy** *(Implement Reliable RabbitMQ Consumers)* | **Chặng 2B** | **Khang (TV1)** | Các `Consumer` độc lập, xác nhận thủ công (`Manual ACK`), thử lại có giãn cách, chuyển hàng đợi lỗi (`DLQ`), chống xử lý trùng bằng `ProcessedEvent`. |
| 24 | **Tích hợp `Redis` & quản lý bộ nhớ đệm** *(Integrate Redis Infrastructure and Cache Management)* | **Chặng 2B** | **Luân (TV2)** | Cấu hình `Redis` tập trung, quy ước đặt tên khóa, lớp dịch vụ bộ nhớ đệm dùng chung có `TTL`, kiểm tra sức khỏe và chính sách dự phòng khi `Redis` lỗi. |
| 25 | **Điều phối thời gian thực phân tán bằng `Redis`** *(Implement Distributed Realtime Coordination with Redis)* | **Chặng 2B** | **Luân (TV2)** | `Session Registry` theo máy chủ/kết nối, `Redis Pub/Sub` đẩy sự kiện WebSocket xuyên nhiều máy chủ, thu hồi quyền `ACCESS_REVOKED` toàn cụm. |
| 26 | **Xóa bộ nhớ đệm & giới hạn tần suất phân tán** *(Implement Redis Cache Invalidation and Distributed Rate Limiting)* | **Chặng 2B** | **Khang (TV1)** | Xóa đệm đồng bộ giữa nhiều máy chủ và giới hạn tần suất dùng chung trên `Redis` (`429 Too Many Requests`) cho các API gửi tin, tải tệp. |
| 27 | **Dựng hạ tầng `RabbitMQ`** *(Provision RabbitMQ Infrastructure)* | **Chặng 2B** | **Gia (TV3)** | Dựng `Docker Compose` `RabbitMQ` ghim phiên bản, bật `Management UI`, tạo `Virtual Host` & tài khoản ứng dụng riêng, lưu bền vững và `Health Check`. |
| 28 | **Kiểm thử hạ tầng `RabbitMQ`** *(Test RabbitMQ Infrastructure and Integration)* | **Chặng 2B** | **Gia (TV3)** | Kiểm thử tự động kết nối `RabbitMQ` thật: xác thực, `VHost`, định tuyến, `ACK/NACK`, thử lại, `DLQ`, phục hồi khi khởi động lại và báo cáo kiểm thử. |
| 29 | **Dựng hạ tầng `Redis`** *(Provision Redis Infrastructure)* | **Chặng 2B** | **Luân (TV2)** | Dựng `Docker Compose` `Redis` ghim phiên bản, bật xác thực/`ACL`, cấu hình giới hạn bộ nhớ & chính sách giải phóng, `Health Check` và tài liệu vận hành. |
| 30 | **Kiểm thử hạ tầng `Redis`** *(Test Redis Infrastructure and Integration)* | **Chặng 2B** | **Luân (TV2)** | Kiểm thử tự động kết nối `Redis` thật: đọc/ghi, `TTL`, `Pub/Sub`, đồng thời nhiều client/máy chủ, phục hồi sau khởi động lại và báo cáo kiểm thử. |

---

### 7.1. Chặng 2A — Nền Tảng (`Pha 2.0`) & Hoàn Thiện Nghiệp Vụ (`Pha 2.1`)

#### Bước 1: Pha 2.0 — 3 PR nền tảng độc lập
1. **PR 2.0-A (`Gia` — Đã hoàn tất & hợp nhất vào `develop`):** Khóa `pom.xml` (`AWS SDK S3`), `ErrorCode` (+6 mã), `ChatEventType` (+6 sự kiện), `contract/*`, `dto/*`, `@Document` + `Flamingock` `chat-006..007`, giao diện `ChatAttachmentService` kèm lớp dự phòng `StubChatAttachmentService`.
2. **PR 2.0-B (`Khang`) & PR 2.0-C (`Luân`) — làm song song:**

| PR | Người phụ trách | Tính năng (User Story) tương ứng | Phạm vi tệp & tiến độ |
|---|---|---|---|
| **PR 2.0-B** | **Khang (TV1)** | • Gửi & nhận tệp đính kèm<br>• Tắt thông báo phòng (`Mute`) | • **Đã hoàn tất phần lõi `AWS S3` & tải ảnh DM/Self-Chat:** `com.go.go.chat.storage.*` (`AwsS3Properties`, `ChatMediaStorage`, `S3ChatMediaStorage`), `ChatAttachmentServiceImpl`, `ChatAttachmentController`, `ChatAttachmentCleanupJob`, nối `ChatMessageServiceImpl`, `ChatAttachmentServiceImplTest`, `ChatMessageAttachmentTest`, cùng giao diện tải & xem ảnh ở FE (`chat-media-upload.ts`, `chat-attachment-service.ts`, `chat-image-attachments.tsx`, `direct-message-room-view.tsx`).<br>• **Phần còn lại của `2.0-B`:** `ChatRoomMuteController` / `ChatRoomMuteService` (`PUT /api/v1/chat/rooms/{roomId}/mute`, phát `ROOM_MUTE_UPDATED`), mở rộng `ChatReadStateServiceImpl` hỗ trợ `CHANNEL`, và `chat-code-text.tsx` cho khối mã lệnh ở tin nhắn. |
| **PR 2.0-C** | **Luân (TV2)** | • Quản lý thông báo trong ứng dụng<br>• Nhận thông báo bài đăng Kênh | • **Cầu nối thông báo trong ứng dụng (`be_go`):** Flyway `V25__allow_nullable_project_id_in_notifications.sql`, thêm `NotificationService.publishDirect(...)`, `ChatNotificationEventListener` & `NotificationSummaryLocalizer` trong `com.go.go.notification.*` (xử lý `CHAT_MENTION`, `CHAT_CHANNEL_ANNOUNCEMENT`, `CHAT_JOIN_REQUESTED`).<br>• **Vận hành MongoDB (`D24`):** Flamingock `_0008__ConfigureRetentionTtlChange`, script `backup-chat-mongodb.ps1` & `restore-chat-mongodb.ps1`. |

#### Bước 2: Pha 2.1 — 3 nhánh nghiệp vụ & giao diện song song (Chặng 2A)

| Thành viên | Tính năng (User Story) phụ trách | File & Module sở hữu ở Backend (`be_go`) | File & Module sở hữu ở Frontend (`fe_go`) | Kiểm thử bắt buộc |
|---|---|---|---|---|
| **Khang (TV1)**<br>*(DM & Tin nhắn)* | • Gửi & nhận tệp đính kèm *(nhóm)*<br>• Nhắc tên thành viên (`@mention`)<br>• Ghim & bỏ ghim tin nhắn<br>• Tắt thông báo phòng DM/Group | • `DirectMessageServiceImpl` (`muted`).<br>• `ChatMessageController`, `ChatMessageServiceImpl`, `ChatMessageValidatorImpl`: Ghim/bỏ ghim tối đa `5` mục (mọi thành viên `ACTIVE`, tự gỡ khi thu hồi), `@mention` + `@all`/`@everyone` (chặn `@all` ở DM/Self-Chat) và phát `ChatNotificationRequestedEvent`. | • `direct-message-room-view.tsx`, `direct-message-info-drawer.tsx`, `group-chat-room-view.tsx`, `use-chat-messages.ts`, `chat-service.ts`.<br>• Nối đính kèm ảnh/tệp cho màn `Group`, `@mention`, khối mã lệnh (`chat-code-text.tsx`), Ghim & Tắt thông báo DM/Group. | `ChatMessageAttachmentTest/IT`, `ChatMessagePinTest`, `ChatRoomMuteTest` |
| **Luân (TV2)**<br>*(Group, WebSocket & Thông báo)* | • Quản lý thông báo trong ứng dụng<br>• Tắt thông báo phòng *(giao diện Group)*<br>• Nhận thông báo bài đăng Kênh *(luồng chuông/SSE)* | • `ChatGroupServiceImpl` (trả `muted` trên danh sách/chi tiết, phát `ChatNotificationRequestedEvent` khi có `MEMBER_JOIN_REQUESTED`).<br>• `ChatRealtimePublisherImpl` & kiểm thử WebSocket cho 6 sự kiện mới (`ROOM_MUTE_UPDATED` chỉ gửi riêng tới người dùng qua `publishToUser`). | • `group-info-drawer.tsx` (nút Mute gọi thẳng `chat-attachment-service.ts` để không đụng `group-chat-room-view.tsx`).<br>• `global-chat-hub.tsx` (biểu tượng tắt thông báo & số chưa đọc), `use-chat-websocket.ts`.<br>• `src/features/notifications/*` (bấm chuông mở thẳng tới DM/Group/Channel/Post). | `ChatNotificationBridgeTest/IT`, `ChatWebSocketPhase2Test`, kiểm thử script sao lưu/khôi phục |
| **Gia (TV3)**<br>*(Kênh bảng tin Channel)* | • Đính kèm ảnh & tài liệu vào bài đăng Kênh<br>• Ghim bài đăng Kênh<br>• Tìm kiếm & lọc bài đăng Kênh<br>• Phát sự kiện thông báo bài đăng Kênh | • `ChatChannelServiceImpl` (`muted` + `unreadCount` theo `lastSeq`/`lastReadSeq`, phát `ChatNotificationRequestedEvent` khi `MEMBER_JOIN_REQUESTED`).<br>• `ProjectChatChannelPostController`, `GlobalChatChannelPostController`, `ChatChannelPostServiceImpl`, `ChatChannelPostValidatorImpl`: giữ văn bản thuần + `Markdown` code block an toàn (`D20`), đính kèm tối đa `10` tệp, tìm kiếm `GET .../posts/search`, Ghim/bỏ ghim tối đa `5` bài (chỉ Project `OWNER` / Global `ADMIN` `ACTIVE`), `@mention` + thông báo bài `ANNOUNCEMENT`, tăng `lastSeq`. | • Toàn bộ `src/features/channels/*` (`channel-workspace.tsx`, `channel-post-card.tsx`, `channel-dialogs.tsx`, `channel-info-drawer.tsx`, `channel-service.ts`, `channel-sidebar-section.tsx`).<br>• Nối tải tệp `S3`, `@mention`, khối mã lệnh an toàn (`chat-code-text.tsx`), tìm kiếm bài, nút `Pin` danh sách bài đã ghim, nút Mute & badge chưa đọc Channel. | `ChatChannelAttachmentIT`, `ChatChannelSearchAndPinIT`, `ChatChannelUnreadIT`, `ChatModuleBoundaryTest`, `channel-permissions.test.mjs` |

> **Ranh giới tuyệt đối chống sai module (`ChatModuleBoundaryTest`):**
> - Chỉ **Luân** sửa trong `com.go.go.notification.*` (lắng nghe `ChatNotificationRequestedEvent` từ `com.go.go.chat.contract`). **Khang** và **Gia** trong `com.go.go.chat.service.*` chỉ gọi `applicationEventPublisher.publishEvent(new ChatNotificationRequestedEvent(...))` — **cấm** import `notification` vào `chat`.
> - **Gia** chỉ dùng `ChannelAccessPolicy` (không chạm `ChatAccessPolicyImpl` của DM/Group); **Khang** chỉ sửa `ChatMessage*` & `DirectMessage*` (không chạm `ChatGroupServiceImpl` hay `ChatChannel*`).
> - Trên `fe_go`, **Luân** không sửa `group-chat-room-view.tsx`.

---

### 7.2. Chặng 2B — Đợt Nâng Cấp Hạ Tầng `RabbitMQ`, `Redis` & Thời Gian Thực Phân Tán

> Thực hiện sau khi **Chặng 2A** hoàn tất và hợp nhất ổn định. Đi đúng thứ tự ưu tiên **Hạ tầng trước → Kiểm thử hạ tầng → Tích hợp lõi → Tính năng thời gian thực**. Môi trường `Local/Dev/Staging` chạy `Docker` đơn máy chủ; khi lên `Production` cấu hình cụm dự phòng (`HA`), lưu bền vững và sao lưu theo `SLA` cùng DevOps (anh Tiến).

| Thành viên | Cụm phụ trách | Danh sách tính năng (User Story) theo thứ tự triển khai | Phạm vi công việc chính |
|---|---|---|---|
| **Luân (TV2)**<br>*(Redis & Realtime đa máy chủ)* | Hạ tầng `Redis`, điều phối WebSocket, Đang nhập tin nhắn, Trực tuyến & Ảnh đại diện nhóm | 1. Dựng hạ tầng `Redis` → Kiểm thử hạ tầng `Redis`<br>2. Tích hợp `Redis` & quản lý bộ nhớ đệm<br>3. Điều phối thời gian thực phân tán bằng `Redis` (`Pub/Sub` & `Session Registry`)<br>4. Hiển thị đang nhập tin nhắn (`Typing Indicator`)<br>5. Hiển thị trạng thái trực tuyến (`Account Online Presence` — chỉ hiện cho cùng Project/Group/DM + tùy chọn ẩn cá nhân)<br>6. Cập nhật ảnh đại diện nhóm | Cấu hình `Redis` có xác thực/ACL & giới hạn bộ nhớ, quản lý phiên đa thiết bị, phát `ACCESS_REVOKED` xuyên máy chủ, trạng thái tạm có thời gian hết hạn (`TTL`) và kiểm thử mô phỏng tối thiểu 2 máy chủ Backend. |
| **Gia (TV3)**<br>*(RabbitMQ, Outbox & Rich Text)* | Hạ tầng `RabbitMQ`, đảm bảo phát sự kiện nguyên tử & `Rich Text` Channel | 1. Dựng hạ tầng `RabbitMQ` (`Docker` + `VHost` + người dùng riêng)<br>2. Kiểm thử hạ tầng `RabbitMQ` (xác thực, định tuyến, `ACK/NACK`, `Retry`, `DLQ`, phục hồi)<br>3. Tích hợp hạ tầng `RabbitMQ` (`Spring AMQP`, chuẩn `Event Envelope`, `Topic Exchange`, `Publisher Confirmation`)<br>4. Triển khai `Transactional Outbox` (bảng `outbox_events` trên `MongoDB Replica Set`)<br>5. Tạo bài đăng `Rich Text` (`Bold/Italic/Underline/Heading/List/Link` + lọc sạch `HTML` chống `XSS` tương thích `SSR`/`Vinext`) | Đảm bảo không mất sự kiện khi `MongoDB` lưu thành công nhưng `RabbitMQ` tạm gián đoạn; chuẩn hóa cấu trúc sự kiện dùng chung cho toàn module Chat; nâng cấp trình soạn thảo `Rich Text` an toàn cho Channel. |
| **Khang (TV1)**<br>*(Consumer tin cậy, Rate Limiting & UI)* | Tiêu thụ sự kiện an toàn, giới hạn tần suất phân tán & giao diện | 1. Xây dựng `Consumer` `RabbitMQ` tin cậy (xác nhận thủ công `Manual ACK`, thử lại có giãn cách, `DLQ`, chống xử lý trùng `ProcessedEvent`)<br>2. Xóa bộ nhớ đệm đồng bộ & giới hạn tần suất phân tán (`429 Too Many Requests` cho gửi tin/tải tệp)<br>3. Ghép giao diện hiển thị đang nhập tin nhắn & chấm xanh trực tuyến lên khung Chat `fe_go` | Bảo vệ API khỏi gửi quá tải trên nhiều máy chủ, đảm bảo xử lý lại sự kiện từ `DLQ` an toàn không gây trùng thông báo, và đồng bộ trải nghiệm trực tuyến lên UI. |

### 7.3. Checklist bắt buộc trước khi mở PR Phiên 2
- [ ] `.\mvnw.cmd clean verify` xanh 100% (bao gồm `ChatModuleBoundaryTest` và `*IT` với Testcontainers).
- [ ] Trên `fe_go`: chạy `npm.cmd run lint`, `npm.cmd run test:i18n`, `node --test src/features/channels/channel-permissions.test.mjs`, `.\node_modules\.bin\tsc.cmd --noEmit`, `npm.cmd run build` (trước khi mở PR) đều xanh.
- [ ] Không tự ý sửa chéo file thuộc phạm vi sở hữu của thành viên khác nếu chưa thống nhất lại hợp đồng trong tài liệu này.
