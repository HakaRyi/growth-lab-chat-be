# Quy Tắc Phát Triển Chung & Chống Xung Đột Module Chat (`chat-dev-rules.md`)

> **Áp dụng bắt buộc cho cả 3 thành viên**: **Khang (TV1)** · **Luân (TV2)** · **Gia (TV3)** _(cùng các AI Coding Agent hỗ trợ code)_  
> **Phạm vi**: Backend `com.go.go.chat` (`growth-lab-be`) & Hợp đồng tích hợp với Frontend (`growth-lab-fe`)  
> **Tài liệu nền bắt buộc đọc kèm**:
>
> - [chat-phase2-spec.md](./chat-phase2-spec.md) · [chat-decisions-adr.md](./chat-decisions-adr.md) · [chat-mongodb-schema.md](./chat-mongodb-schema.md)
> - [chat-channel-api.md](./chat-channel-api.md) · [chat-group-api.md](./chat-group-api.md) · [chat-websocket-and-ops.md](./chat-websocket-and-ops.md)
> - Thiết kế UI/UX Frontend: `fe_go/docs/chat/chat-design.md`

---

## 1. Mục Đích Tài Liệu

Khi 3 thành viên cùng code song song vào một package mới `com.go.go.chat`, hai rủi ro lớn nhất là:

1. **Merge conflict dây chuyền** ở `pom.xml`, `ErrorCode.java`, `SecurityConfig.java`, 4 class `@Document` MongoDB và `ChatAccessPolicy`.
2. **Lệch hợp đồng (Contract Drift)** giữa 3 luồng `DM` – `GROUP` – `CHANNEL` và giữa UI trên Stitch với API thực tế ở phiên bản **v1**.

Mọi PR của module Chat bắt buộc tuân thủ các quy tắc khóa cứng dưới đây.

---

## 2. Quy Trình Triển Khai 2 Pha (Chống Xung Đột Khi Tách Nhánh)

**TUYỆT ĐỐI KHÔNG** để 3 người cùng tự khởi tạo `pom.xml`, `@Document` và `Repository` trên 3 nhánh độc lập cùng lúc. Bắt buộc đi theo **2 Pha**:

```mermaid
flowchart LR
    P0["Pha 0: Foundation PR (F06 Skeleton)<br/>Gia tạo -> Khang & Luân review -> Merge trước"]
    B1["Nhánh TV1 (Khang)<br/>F01 DM + F08 Sync/Backfill + ReadState"]
    B2["Nhánh TV2 (Luân)<br/>F02 Group + F07 WebSocket/Revoke + F10 Metrics"]
    B3["Nhánh TV3 (Gia)<br/>F03-F05 Channel + Archive + Posts/React/Share"]
    INT["Nhánh tích hợp Module Chat / develop<br/>F10 Staging E2E"]

    P0 --> B1 & B2 & B3
    B1 & B2 & B3 --> INT
```

### 2.1. Pha 0 — Shared Foundation PR (Làm và merge ĐẦU TIÊN, mất ~1–2 giờ)

PR nền tảng duy nhất khởi tạo khung dùng chung cho cả 3 người:

1. **`pom.xml`** _(Spring Boot `4.1.1`, Java `21`)_ — thêm 1 lần duy nhất các dependency:
   - `org.springframework.boot:spring-boot-starter-data-mongodb`
   - `org.springframework.boot:spring-boot-starter-websocket`
   - `org.springframework.boot:spring-boot-starter-actuator` _(phục vụ Micrometer `/actuator/metrics` ở `D14`)_
   - `org.testcontainers:testcontainers-mongodb` (`<scope>test</scope>`, đi cặp với `spring-boot-testcontainers` & `testcontainers-postgresql` sẵn có).
   - `com.tngtech.archunit:archunit-junit5` (`<scope>test</scope>`, phục vụ `ChatModuleBoundaryTest`).
2. **Cấu hình môi trường (`application.properties`, `application-dev.properties`, `application-prod.properties`, `application-test.yml`)**:
   - Dùng namespace property chuẩn Spring Boot `4.1.1`: khai báo `spring.mongodb.uri=${GO_MONGO_URI:mongodb://localhost:27017/growth_lab_chat}` và `spring.mongodb.database=${GO_MONGO_DATABASE:growth_lab_chat}` ở profile `dev`/`prod`; đặt `spring.mongodb.representation.uuid=standard` và `spring.data.mongodb.auto-index-creation=false` ở `application.properties` & `application-test.yml`.
3. **4 MongoDB `@Document` + 4 `Repository` + Index Initializer** (`MongoChatConfig`, `ChatRoomDocument`, `ChatRoomMemberDocument`, `ChatMessageDocument`, `ChatRoomCounterDocument`, `ChatRoomSequenceRepository`, `ChatMongoIndexInitializer`).
4. **Public Contract, Enum & DTO gốc + `ErrorCode` bổ sung**:
   - Public contract liên module đặt ở `com.go.go.chat.ChatRoomQueryService` và **`com.go.go.chat.contract.*`** (`ChatPostCategory`, `ChatRoomSummaryResponse`, `ChatMessageResponse`, `ChatUnreadSummaryResponse`, theo chuẩn `activity.contract`).
   - Enum nội bộ module (`ChatRoomType`, `ChatRoomRole`, `ChatMemberStatus`, `ChatEventType`) và Controller DTOs (`com.go.go.chat.dto.*`, gồm `ChatRoomPageResponse<T>`, `ChatMessagePageResponse`, `SendChatMessageRequest`, `UpdateChatMessageRequest`, ...).
5. **Khung interface rỗng (Stub/Interface)** cho `ChatAccessPolicy`, `ChatMessageValidator`, `ChatRealtimePublisher`, `ChatSessionRegistry` để 3 nhánh gọi vào đúng chữ ký hàm mà không chờ nhau.
6. **Cập nhật Core & Security cho Pha 0**:
   - `GoApplication.java`: bật `@EnableAsync` và đăng ký bean `chatEventExecutor` (`ThreadPoolTaskExecutor`).
   - `SecurityConfig.java`: thêm `"Idempotency-Key"` vào `corsConfigurationSource()` `allowedHeaders` (cho `POST .../chat-channels`) và mở `.requestMatchers("/ws/chat/**").permitAll()`.
   - `com.go.go.auth.contract` (`AccountQueryService`, `AccountSummary`, `AccessTokenAuthenticator`, `AccountDisabledEvent`) + impl trong `AccountServiceImpl` & `AccessTokenAuthenticatorImpl`.
   - `com.go.go.project.contract` (`ProjectMembershipRevokedEvent`, `ProjectArchivedEvent`) + gắn `ApplicationEventPublisher` trong `ProjectService.removeMember(...)` & `ProjectService.archive(...)`.
   - `ProjectAccessService` (`findProjectAccessSnapshot`, `findProjectAccessSnapshotForWrite`, `findActiveMemberAccountIds`), `ErrorCode` (+4 mã Chat), và bổ sung constructor `(ErrorCode, String)` cho `ResourceNotFoundException` / `MembershipForbiddenException` *(riêng `400 ADMIN_TRANSFER_REQUIRED` dùng trực tiếp `new AppException(ErrorCode.ADMIN_TRANSFER_REQUIRED, ...)` đã được `GlobalExceptionHandler` hỗ trợ sẵn)*.

### 2.2. Pha 0.5 & Pha 1 — Đồng bộ hợp đồng mới và phát triển song song theo Phân Quyền Sở Hữu File (Mục 3)

1. **Pha 0.5 (ngay sau khi PR docs này được duyệt):** mở 1 PR nhỏ cập nhật khung dùng chung vào `develop` (`ErrorCode.CHANNEL_POST_DELETED`, `ChatEventType` 14 events, `ChatRoomDocument`/`ChatMessageDocument`, 2 collection Channel Post, bỏ `title`/`postCategory` khỏi DTO tin nhắn, `ChatMongoIndexInitializer` & `ChatMongoIndexIT`). Sau khi PR Pha 0.5 merge, Khang rebase nhánh `F01` theo hợp đồng mới còn Gia & Luân bắt đầu nhánh Pha 1 từ `develop`.
2. **Pha 1:** **Khang – Luân – Gia** phát triển song song logic nghiệp vụ + Unit/Integration Test theo đúng ranh giới Mục 3.

---

## 3. Ma Trận Sở Hữu File (`File Ownership Matrix`)

> **Quy tắc vàng**: File thuộc cột **Shared (Khóa chung)** sau Pha 0 nếu muốn thêm/sửa field hoặc chữ ký hàm thì **bắt buộc nhắn trên nhóm và được cả 2 thành viên còn lại đồng ý** trước khi sửa để tránh gãy code nhánh bạn.

| Khu vực / Tệp                                                                                                  | Người sở hữu chính        | Quyền sửa sau Pha 0                    | Ghi chú                                                                                                                                      |
| -------------------------------------------------------------------------------------------------------------- | ------------------------- | -------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------- |
| `pom.xml`, `ErrorCode.java`, `GlobalExceptionHandler.java`, `SecurityConfig.java`, `GoApplication.java`        | **Shared (Khóa ở Pha 0)** | Cấm tự ý sửa lẻ                        | Gom thay đổi ở Pha 0 (`archunit-junit5`, `@EnableAsync` + `chatEventExecutor`, thêm `"Idempotency-Key"` vào CORS & `/ws/chat/**` `permitAll()`) |
| `auth/contract/*`, `project/contract/*`, `ProjectAccessService.java`, `ProjectService.java`, `AccountServiceImpl.java` | **Shared (Khóa ở Pha 0)** | Cấm tự ý sửa lẻ                | Phơi bày `AccountQueryService`, `AccessTokenAuthenticator`, snapshot Project non-locking & phát 3 Spring Domain Events `AFTER_COMMIT`         |
| `chat/ChatRoomQueryService.java`, `chat/contract/*`, `chat/dto/*`, `chat/enums/*`                              | **Shared (Khóa cứng ở Pha 0)** | Cấm tự ý sửa chữ ký              | `chat/contract/*` chứa 4 kiểu công khai (`ChatPostCategory`, `ChatRoomSummaryResponse`, `ChatMessageResponse`, `ChatUnreadSummaryResponse`)  |
| `chat/entities/*` (6 class `@Document`)                                                                        | **Gia (TV3)**             | **Shared — Khóa cứng**                 | Phải khớp 100% tên field BSON trong `chat-mongodb-schema.md` & Mục 4 bên dưới *(4 bảng Pha 0 + 2 bảng Channel Post ở Pha 1)* |
| `chat/repository/*` (6 Repository + Sequence `$inc`)                                                           | **Gia (TV3)**             | Thêm query method phải báo nhóm        | Tránh đặt trùng tên method khác kiểu trả về                                                                                                  |
| `chat/policy/ChatAccessPolicy.java` (+ `ChatAccessPolicyImpl.java`)                                              | **Shared (Khang / Gia / Luân)** | **Shared — Khóa chữ ký hàm**     | Tập trung `404`/`403`/`409`/`400` (`BR-CHAT-11`). Trên impl chung: Khang giữ phần DM, Gia điền Project/Channel (và xóa `StubChatAccessPolicy`), Luân điền Group |
| `chat/policy/ChatMessageValidator.java` (+ `ChatMessageValidatorImpl.java`)                                      | **Shared (Khang / Gia / Luân)** | **Shared — Khóa chữ ký hàm**     | Dùng cho tin nhắn `DM`/`GROUP` & comment chia sẻ. Trên impl chung: Khang giữ DM + paging, Gia thêm validate optional comment (và xóa `StubChatMessageValidator`), Luân dùng cho Group |
| `chat/policy/ChatChannelPostValidator.java`                                                                    | **Gia (TV3)**             | TV3 toàn quyền                         | Tách riêng validate bài đăng Channel (`title`, `postCategory`, `content` khi `sharedPostId != null`, cursor `before` / `size`) để không phình `ChatMessageValidator` |
| `chat/listener/ChatCoreEventListener.java`                                                                     | **Luân / Gia** *(Pha 1)*  | Phối hợp Luân (WS/Group) & Gia (Policy) | Lắng nghe `AFTER_COMMIT` + `@Async("chatEventExecutor")` cho `ProjectMembershipRevokedEvent`, `AccountDisabledEvent`, `ProjectArchivedEvent`   |
| `chat/controller/DirectMessageController.java`<br/>`chat/service/DirectMessageService.java`                    | **Khang (TV1)**           | TV1 toàn quyền                         | `/api/v1/chat/direct-messages` (`F01`)                                                                                                       |
| `chat/controller/ChatMessageController.java`<br/>`chat/service/{ChatMessageService,ChatReadStateService}.java` | **Khang (TV1)**           | TV1 toàn quyền _(giữ chuẩn DTO chung)_ | `/api/v1/chat/rooms/{roomId}/messages` & `/read-state` (`F08`) — **chỉ dành cho DM & Group**; kèm helper `createSharedPostMessage(...)` cho Gia gọi khi chia sẻ bài vào Group/DM |
| `chat/controller/ChatGroupController.java`<br/>`chat/service/ChatGroupService.java`                            | **Luân (TV2)**            | TV2 toàn quyền                         | `/api/v1/projects/{projectId}/chat-groups/**` (`F02`)                                                                                        |
| `chat/websocket/{ChatRealtimePublisher,ChatSessionRegistry}.java`<br/>`chat/config/WebSocketChatConfig.java`   | **Luân (TV2)**            | TV2 sở hữu impl; khóa interface        | TV1 & TV3 chỉ gọi qua method public của `ChatRealtimePublisher` & `ChatSessionRegistry` (`F07`, `F10`)                                       |
| `chat/controller/{ChatChannelController,ChatChannelPostController}.java`<br/>`chat/service/{ChatChannelService,ChatChannelPostService}.java` | **Gia (TV3)** | TV3 toàn quyền | `/api/v1/projects/{projectId}/chat-channels/**` (`F03`, `F04`, `F05` bài đăng, react & chia sẻ) |
| `src/test/java/com/go/go/chat/*`                                                                               | Theo mảng từng người      | Tách file test riêng theo mảng         | Đặt tên `DirectMessage*IT`, `ChatMessage*IT` (Khang); `ChatGroup*IT`, `ChatWebSocket*IT` (Luân); `ChatChannel*IT`, `ChatMongoIndex*IT` (Gia) |

---

## 4. Khóa Cứng 5 Điểm Đồng Bộ Hợp Đồng Giữa Docs & Giao Diện Stitch

Qua rà soát chéo giữa 5 file docs hiện tại và bộ UI Stitch mới chốt, **5 điểm sau được khóa thống nhất** để không ai hiểu lệch:

### 4.1. Tách Hẳn Bài Đăng Channel Khỏi Tin Nhắn `chat_messages` (`D15`, `D16`)

Theo quyết định chốt nghiệp vụ Channel giống Microsoft Teams (ngày 2026-11-30):

- **Channel là bảng tin bài đăng** (`chat_channel_posts` + `chat_channel_post_reactions`), **không** dùng để nhắn tin và **không** đi qua `/api/v1/chat/rooms/{roomId}/messages` hay `chat_messages`:
  - `title` (`String`, nullable): tùy chọn cho bài đăng Channel (`1..200` Unicode code points sau trim).
  - `postCategory` (`ChatPostCategory`): `ANNOUNCEMENT` hoặc `GENERAL` (mặc định `GENERAL`, chỉ là nhãn hiển thị).
  - `content`: `1..5000` Unicode code points với bài thường, hoặc `0..5000` khi chia sẻ bài (`sharedPostId != null`).
  - `deletedAt`: xóa mềm bài đăng; khi đã xóa API trả `deleted = true`, che `title`, `postCategory`, `content`, `sharedPost` về `null`.
- **`chat_messages` chỉ dành cho `DM` và `GROUP`**: bỏ `title` & `postCategory` khỏi tin nhắn (`ChatMessageDocument`, `SendChatMessageRequest`, `UpdateChatMessageRequest`, `ChatMessageResponse`) và bổ sung `sharedPostId` (nullable) để hiển thị bản xem trước khi có người chia sẻ bài Channel vào Group/DM.
- **React tách riêng**: Gia làm react bài đăng (`chat_channel_post_reactions`, 6 loại `ChatPostReactionType`); Khang làm react tin nhắn DM/Group riêng biệt, không dùng chung dữ liệu hay enum.

### 4.2. Ranh giới `UI Placeholder (v2)` vs `Nghiệp vụ Backend thực tế (v1)`

Trên UI Stitch có hiển thị trước một số nút công cụ để hoàn chỉnh trải nghiệm thị giác, nhưng **Backend v1 TUYỆT ĐỐI KHÔNG tự chế thêm endpoint ngoài phạm vi đã chốt**:

| Tính năng trên màn hình Stitch                                                                                                                                            | Trạng thái Backend v1         | Trạng thái Phiên 2 (v2) / Ghi chú                                                                                                |
| ------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------- | -------------------------------------------------------------------------------------------------------------------------------- |
| Mở/tạo DM, tạo Group/Channel (tên không trùng), thêm/xóa member, duyệt `join-requests`, chuyển quyền Admin Group, Archive/Unarchive Channel                               | **Làm thật 100%**             | Đã hoàn thiện ở v1 (kèm duyệt thành viên & công tắc `requireApproval` cho Channel)                                               |
| Gửi/Sửa/Thu hồi tin nhắn `DM`/`GROUP`, Retry `clientMessageId`, phân trang `beforeSeq`, tải bù `afterSeq`, `read-state` Badge, Search tin nhắn, Reply, React, Hide-for-me | **Làm thật 100%**             | Đã hoàn thiện ở v1                                                                                                               |
| Đăng/Sửa/Xóa mềm bài đăng Channel (`title`, `postCategory`), React bài đăng (6 loại cố định), Chia sẻ bài sang Channel/Group/DM, Bình luận bài đăng Channel               | **Làm thật 100%**             | Đã hoàn thiện ở v1                                                                                                               |
| Đính kèm Ảnh/File qua AWS S3 (`Paperclip`), Ghim (`Pin`), Mention `@` (`AtSign`), Code block (`Code2`), Mute phòng, Channel Search & Unread Badge, In-app Notification | **Chưa làm ở v1**             | **Mở khóa triển khai ở Phiên 2** theo hợp đồng [chat-phase2-spec.md](./chat-phase2-spec.md) (`D17–D24`); riêng role `VIEWER` & Redis vẫn đẩy sau Phiên 2 |

### 4.2b. Quy trình triển khai Phiên 2 (Chặng 2A → Chặng 2B)
1. **Chặng 2A — Nghiệp vụ cốt lõi không cần `RabbitMQ`/`Redis` (`9` tính năng):**
   - **Pha 2.0-A (`Gia` — Đã merge vào `develop`):** khóa toàn bộ tệp dùng chung (`pom.xml`, `ErrorCode` +6, `ChatEventType` +6, `contract/*`, `dto/*`, `@Document` + Flamingock `chat-006..007`, giao diện `ChatAttachmentService`).
   - **Pha 2.0-B (`Khang`) & Pha 2.0-C (`Luân`) — làm song song:**
     - **2.0-B (`Khang`):** **Đã xong** phần lõi `AWS S3` (`com.go.go.chat.storage.*`, `ChatAttachmentServiceImpl`, `ChatAttachmentController`, `ChatAttachmentCleanupJob`), nối `ChatMessageServiceImpl` & giao diện tải/xem ảnh DM/Self-Chat; còn lại Tắt thông báo phòng (`ChatRoomMuteController/Service`), mở rộng trạng thái đã đọc hỗ trợ `CHANNEL`, và khối mã lệnh `chat-code-text.tsx`.
     - **2.0-C (`Luân`):** Cầu nối thông báo trong ứng dụng (Flyway `V25`, `NotificationService.publishDirect(...)`, `ChatNotificationEventListener`, `NotificationSummaryLocalizer`), và vận hành MongoDB (Flamingock `chat-008` tự xóa theo thời hạn + script sao lưu/khôi phục).
   - **Pha 2.1 (3 nhánh song song, 0% trùng file):**
     - **Khang (TV1):** Gửi & nhận tệp đính kèm cho Group, Nhắc tên thành viên (`@mention`), Ghim & bỏ ghim tin nhắn (mọi `ACTIVE` member), Tắt thông báo phòng DM/Group.
     - **Luân (TV2):** Quản lý thông báo trong ứng dụng, Tắt thông báo phòng *(giao diện Group)*, Nhận thông báo bài đăng Kênh *(luồng chuông/SSE)* và WebSocket 6 sự kiện mới.
     - **Gia (TV3):** Đính kèm ảnh & tài liệu vào bài đăng Kênh, Ghim bài đăng Kênh (chỉ Project `OWNER` / Global `ADMIN`), Tìm kiếm & lọc bài đăng Kênh, khối mã lệnh `Markdown` an toàn (`D20`), và phát sự kiện thông báo bài đăng Kênh.
2. **Chặng 2B — Nâng cấp hạ tầng `RabbitMQ`, `Redis` & Thời gian thực phân tán (`13` tính năng + Ảnh đại diện nhóm):**
   - **Luân (TV2):** Dựng & kiểm thử hạ tầng `Redis`, Tích hợp `Redis` & bộ nhớ đệm, Điều phối WebSocket đa máy chủ, Hiển thị đang nhập tin nhắn, Hiển thị trạng thái trực tuyến và Cập nhật ảnh đại diện nhóm.
   - **Gia (TV3):** Dựng & kiểm thử hạ tầng `RabbitMQ`, Tích hợp hạ tầng `RabbitMQ`, Triển khai `Transactional Outbox`, và Tạo bài đăng `Rich Text` *(kèm lọc sạch `HTML` chống `XSS`)*.
   - **Khang (TV1):** Xây dựng `Consumer` `RabbitMQ` tin cậy, Xóa bộ nhớ đệm đồng bộ & giới hạn tần suất phân tán, và ghép giao diện đang nhập tin nhắn / trạng thái trực tuyến.
   - *(Các tính năng Trả lời tin nhắn, Thả cảm xúc tin nhắn/bài đăng, Tìm kiếm tin nhắn cơ bản, Tên & mô tả nhóm, Bình luận bài đăng đã xong từ V1; Link mời nhóm, Lưu nháp/hẹn giờ đăng bài và vai trò `VIEWER` không áp dụng ở đợt này. Chi tiết xem Mục 7 của [chat-phase2-spec.md](./chat-phase2-spec.md).)*

### 4.3. Quy tắc `VIEWER` & `Self-Chat` ở Sprint hiện tại

- **`VIEWER` (`ProjectRole.VIEWER`)**:
  - Enum `com.go.go.project.enums.ProjectRole` trên code hiện tại **đã có sẵn `VIEWER`**, tuy nhiên role này **chưa được sử dụng trong dự án** nên tạm thời bỏ qua ở cả giao diện và luồng thử nghiệm v1.
  - **Backend (`ChatAccessPolicy`)**: Nếu sau này bật `VIEWER`, mặc định giữ nguyên tắc `D04` (chỉ đọc `GET`, chặn `403 PROJECT_ACCESS_DENIED` khi đăng bài/gửi tin/react/chia sẻ). `Group Chat` chỉ có 2 `roomRole` là `ADMIN` và `MEMBER`.
- **`Self-Chat` (Chat với chính mình)**:
  - Nếu Khang triển khai `directKey = "self:<accountId>"` ở `DirectMessageService` (`FR-CHAT-01`), dùng chung `roomType = DM`, `projectId = null` và chỉ có 1 bản ghi `chat_room_members`. Không ảnh hưởng luồng Group hay Channel.

### 4.4. Khởi tạo `lastReadSeq` khi thêm thành viên mới (`D07`, `BR-CHAT-12`)

Áp dụng **1 cách duy nhất cho `DM` và `GROUP`** *(Channel không dùng `lastSeq` hay badge chưa đọc ở v1)*:

- Khi tạo phòng mới (`lastSeq = 0`): mọi thành viên ban đầu có `lastReadSeq = 0L`.
- Khi thêm thành viên mới (hoặc Admin duyệt từ `PENDING_APPROVAL` → `ACTIVE`) vào phòng Group đang có sẵn lịch sử: khởi tạo **`lastReadSeq = room.getLastSeq()`** tại thời điểm vào phòng (vẫn đọc được toàn bộ lịch sử cũ theo `D03 = B`, nhưng không bị báo ảo hàng trăm tin nhắn cũ trước lúc tham gia là "chưa đọc").

### 4.5. Bảng `ErrorCode` bổ sung thống nhất trong `com.go.go.common.ErrorCode`

Bổ sung các hằng số Chat vào `ErrorCode.java` (tận dụng tối đa các mã sẵn có `VALIDATION_FAILED`, `RESOURCE_NOT_FOUND`, `RESOURCE_CONFLICT`, `PROJECT_ARCHIVED`, `PROJECT_ACCESS_DENIED`, `UNAUTHENTICATED`, `ACCOUNT_NOT_ELIGIBLE`):

| Hằng số `ErrorCode`               | HTTP Status       | Ý nghĩa dùng chung                                                                   |
| --------------------------------- | ----------------- | ------------------------------------------------------------------------------------ |
| `CHANNEL_ARCHIVED`                | `409 Conflict`    | Channel đã bị archive (read-only), từ chối đăng/sửa/xóa bài, react, chia sẻ hoặc thêm/xóa member |
| `GROUP_ARCHIVED`                  | `409 Conflict`    | Group đã auto-archive (khi thành viên cuối cùng rời nhóm), từ chối mọi thao tác ghi và chia sẻ vào Group |
| `ADMIN_TRANSFER_REQUIRED`         | `400 Bad Request` | Group Admin duy nhất gọi rời nhóm khi Group vẫn còn $\ge 1$ thành viên `ACTIVE` khác |
| `MESSAGE_ALREADY_REVOKED`         | `409 Conflict`    | Cố chỉnh sửa (`PATCH`) hoặc thu hồi lại (`DELETE`) một tin nhắn DM/Group đã bị thu hồi trước đó |
| `CHANNEL_POST_DELETED` _(mới)_    | `409 Conflict`    | Cố chỉnh sửa (`PATCH`), thả/gỡ react hoặc chia sẻ một bài đăng Channel đã bị xóa mềm |

---

## 5. Các Bẫy Kỹ Thuật Trong Codebase `be_go` BẮT BUỘC Tránh

### 5.1. Bẫy `403` vs `404` trong `ProjectAccessService` (Rất dễ fail test bảo mật!)

Trong code hiện hữu [`ProjectAccessService.java`](../../src/main/java/com/go/go/common/authorization/ProjectAccessService.java):

- Hàm `projectAccessService.requireActiveMembership(projectId, accountId)` hiện đang ném **`403 FORBIDDEN`** khi user không thuộc Project!
- Trong khi đó, luật **`BR-CHAT-02` / `BR-AUTH-08`** quy định: người **không phải active member của Project** (hoặc không phải thành viên `ACTIVE` của phòng Group/Channel/DM) gọi vào phải nhận **`404 RESOURCE_NOT_FOUND`** để không làm lộ sự tồn tại của phòng/dự án!
- **Cách làm đúng bắt buộc**:
  - Trong `ChatAccessPolicy`, **KHÔNG** gọi thẳng `requireActiveMembership(...)`.
  - Hãy gọi `projectAccessService.findActiveMembershipRoleForWrite(projectId, accountId)` (hoặc hàm đọc không lock tương ứng trả về `Optional<String>`):
    - Nếu `Optional.empty()` → ném `ResourceNotFoundException` (**`404 RESOURCE_NOT_FOUND`**).
    - Nếu có role trong Project nhưng chưa có bản ghi `ACTIVE` trong `chat_room_members` (trừ API tạo phòng / liệt kê phòng của mình) → ném `ResourceNotFoundException` (**`404 RESOURCE_NOT_FOUND`**).
    - Chỉ khi **đã là thành viên hợp lệ** nhưng không đủ quyền thao tác (vd: `MEMBER` xóa người trong Channel/Group, `VIEWER` đăng bài, sửa tin của người khác) → mới ném **`403 PROJECT_ACCESS_DENIED`**.

### 5.2. Cấm gọi chéo Repository & Chống lỗi N+1 khi map tên/avatar người gửi

- **Cấm tuyệt đối** import `AccountRepository`, `ProjectRepository`, `ProjectMembershipRepository` vào bên trong `com.go.go.chat.**` (`CON-CHAT-01`).
- Khi trả danh sách tin nhắn (`20–50` tin/trang) hoặc danh sách thành viên phòng, cần hiển thị `displayName` và `avatarUrl` của người gửi:
  - **Cấm** gọi `accountService.getAccountById(...)` trong vòng lặp `for` từng tin nhắn (gây 50 câu SQL xuống PostgreSQL!).
  - Ở Pha 0, bổ sung 1 method batch read-only trên public service (ví dụ `AccountService.getAccountSummariesByIds(Collection<UUID> ids)`) để gom toàn bộ `senderAccountId` truy vấn 1 lần bằng `WHERE id IN (...)`.

### 5.3. Quy tắc Java 21, Lombok, UUID MongoDB & Biến môi trường

1. **Không dùng `@Data`** trên `ChatRoomDocument`, `ChatRoomMemberDocument`, `ChatMessageDocument`, `ChatRoomCounterDocument`. Chỉ dùng `@Getter`, `@Setter`, `@NoArgsConstructor`, `@EqualsAndHashCode(onlyExplicitlyIncluded = true)` kèm `@EqualsAndHashCode.Include` tại `@Id`.
2. **Kiểu định danh trong MongoDB**: Thống nhất lưu `_id`, `roomId`, `projectId`, `accountId`, `senderAccountId`, `clientMessageId` theo chuẩn `UUID` (`UuidRepresentation.STANDARD` cấu hình trong `MongoChatConfig`) hoặc chuỗi UUID chữ thường nhất quán — tuyệt đối không chỗ dùng `ObjectId`, chỗ dùng `UUID` làm gãy query index!
3. **Đếm độ dài tin nhắn bằng Unicode Code Points**:
   - Dùng `trimmed.codePointCount(0, trimmed.length())` (từ `1` đến `5000`), **không** dùng `trimmed.length()` vì emoji 4-byte trong UTF-16 chiếm 2 `char` (surrogate pair).
4. **Cấm đặt biến `SPRING_*` trong file `.env`**:
   - Chỉ đặt `GO_MONGO_URI` và `GO_MONGO_DATABASE` trong `.env`. Tuyệt đối không đặt `SPRING_MONGODB_*` hay `SPRING_DATA_MONGODB_*` trong `.env`, nếu không Spring Boot sẽ ghi đè cấu hình `@ServiceConnection` của `MongoDBContainer` khi chạy `*IT` test!
5. **JaCoCo `argLine` trong `pom.xml`**:
   - Khi cấu hình plugin test, **tuyệt đối không** ghi đè `<argLine>` trần trong `maven-surefire-plugin` / `maven-failsafe-plugin` làm mất agent của JaCoCo (xem ghi chú tại `pom.xml` dòng 304).

---

## 6. Quy Ước Nhánh Git, Commit, PR & Kiểm Thử Bắt Buộc

### 6.1. Đặt tên nhánh & Commit (`conventions/branch-commit-be.md`)

- **Nhánh**: `<githubUsername>/<ticketOrTaskId>-<short-kebab-description>`
  - Ví dụ:
    - `nguyenquynhgia-79/F06-chat-mongo-foundation`
    - `nguyenquynhgia-79/F03-chat-channel-api`
    - `<khang-user>/F01-chat-dm-and-messages`
    - `<luan-user>/F02-chat-group-and-websocket`
- **Commit (Conventional Commits)**:
  - `feat(chat): implement channel creation and member authorization`
  - `fix(chat): return 404 instead of 403 for non-project caller`
  - `test(chat): add concurrent seq and idempotency integration tests`
  - `docs(chat): ...`

### 6.2. Lệnh kiểm tra bắt buộc chạy PASS ở máy local trước khi mở PR

- **Trên Backend (`be_go` — yêu cầu Docker Desktop đang bật cho Testcontainers)**:
  ```powershell
  .\mvnw.cmd clean verify
  ```
  *(Đảm bảo cả Unit Test `*Test`và Integration Test`_IT`chạy với`PostgreSQLContainer`+`MongoDBContainer` đều xanh 100%)._
- **Trên Frontend (`fe_go`)**:
  ```powershell
  npm run lint
  npm run build
  npm run build:vinext
  ```

### 6.3. Checklist Review chéo trước khi Merge (Theo phân công Mục 4.1 Plan)

Mỗi PR bắt buộc có đúng **Reviewer đã phân công** (`Gia ↔ Khang ↔ Luân`) kiểm tra đủ 6 điểm:

- [ ] Không chạm/sửa lén các file **Shared** ngoài phạm vi sở hữu nếu chưa thống nhất.
- [ ] Mọi endpoint bắt đầu bằng `/api/v1/...`, bọc kết quả trong `ApiResponse<T>`, lỗi trả đúng `ErrorResponse` + `ErrorCode` chuẩn.
- [ ] Caller lấy 100% từ `AuthenticatedAccountResolver.requireAccountId(authentication)`, không nhận `accountId` người gửi từ request body.
- [ ] Test chứng minh đủ 3 mã trạng thái bảo mật: **`404`** (ngoài Project / ngoài phòng), **`403`** (thiếu quyền trong phòng), **`409`** (Project/Channel/Group đã archive hoặc tin đã thu hồi).
- [ ] Mọi thao tác xóa thành viên (`Group`, `Channel`, hoặc bị loại khỏi `Project`) đều kích hoạt `ChatSessionRegistry.revokeRoomAccess(...)` và bắn `ACCESS_REVOKED`.
- [ ] Không có bất kỳ dòng log nào in ra raw JWT, password, secret hoặc connection string chứa mật khẩu.
