# Kế Hoạch Triển Khai Sprint 5 — Khang (TV1)

> **Thời gian thực hiện:** **9 ngày làm việc** từ **Thứ 3 (08/12/2026)** đến **Thứ 6 (18/12/2026)** *(Tuần 1: Thứ 3 → Thứ 6; Tuần 2: Thứ 2 → Thứ 6)*.  
> **Phạm vi phụ trách (`TV1`):** Toàn bộ phần còn lại của **Chặng 2A** (`2.0-B` + `2.1`: Đính kèm tệp, `@mention`, Ghim tin nhắn, Tắt thông báo DM, khối mã lệnh) và **Chặng 2B** (Bộ nhận `RabbitMQ` tin cậy, xóa bộ nhớ đệm & giới hạn tần suất `Redis`, giao diện Đang nhập tin nhắn & Trực tuyến).  
> **Lưu ý Git:** File nằm trong `docs/chat/sprint-5/` (đã loại trừ trong `.git/info/exclude`), chỉ lưu cục bộ trên máy cá nhân, **không đẩy lên GitHub**.

---

## 1. Quy Tắc Ranh Giới Bắt Buộc & Điểm Phụ Thuộc

- **Ranh giới tuyệt đối trong Pha 2.1:**
  - **Không sửa** `src/lib/i18n/messages.ts` — mọi chuỗi dịch tiếng Anh & tiếng Việt mới đều ghi đối xứng vào `src/lib/i18n/chat-dm-phase2-messages.ts`.
  - **Không `import`** bất kỳ lớp nào từ `com.go.go.notification` vào `com.go.go.chat` (`ChatModuleBoundaryTest` kiểm tra tự động); khi cần gửi thông báo chỉ gọi `applicationEventPublisher.publishEvent(new ChatNotificationRequestedEvent(...))`.
  - **Phạm vi file của Khang:** `ChatMessage*`, `DirectMessage*`, `ChatAttachment*`, `ChatRoomMute*`, `ChatReadState*` ở BE; `direct-message-*`, `group-chat-room-view.tsx`, `chat-image-attachments.tsx`, `chat-document-reader-modal.tsx`, `chat-media-upload.ts`, `chat-code-text.tsx`, `use-chat-messages.ts` ở FE. **Không chạm** `ChatGroupServiceImpl` (Luân) và `ChatChannel*` (Gia).
- **Điểm chặn chuyển chặng:** Chỉ bắt đầu viết code **Chặng 2B** sau khi nhánh **Pha 2.1** của cả 3 thành viên (**Khang, Luân, Gia**) đều đã gộp (`merge`) xong vào `develop`.
- **Điểm phụ thuộc sang Tuần 2 (Chặng 2B):**
  - Cần nhánh hạ tầng **RabbitMQ + Event Envelope** của **Gia** để nối bộ nhận tin cậy (`US-CHAT-V2-23`).
  - Cần nhánh hạ tầng **Redis + sự kiện WebSocket Typing/Presence** của **Luân** để nối giới hạn tần suất (`US-CHAT-V2-26`) và giao diện đang nhập/trực tuyến (`US-CHAT-V2-07`, `US-CHAT-V2-08`).

---

## 2. Tổng Quan Tiến Độ 9 Ngày Làm Việc

| Ngày | Thứ / Ngày | Chặng | Trọng tâm chính | Tiến độ |
| :--- | :--- | :--- | :--- | :--- |
| **Ngày 1** | Thứ 3, 08/12 | 2A (`2.0-B`) | Lõi đính kèm S3, API tắt thông báo phòng, trạng thái đọc Kênh, giao diện gửi ảnh DM & `chat-code-text` | Đã hoàn thành |
| **Ngày 2** | Thứ 4, 09/12 | 2A (`2.0-B` → `2.1`) | Gộp PR `2.0-B` (BE & FE), rẽ nhánh `2.1`, chuẩn hóa `AC-02/03/04`, đính kèm `DOCUMENT` & trang xem toàn màn hình | Đã hoàn thành |
| **Ngày 3** | Thứ 5, 10/12 | 2A (`2.1` BE + FE mở rộng) | Backend Pha 2.1 (`muted` DM, `@mention` + `@all`, API Ghim + 44 Unit Test) + Khung thông báo nổi, Ghim & Tìm kiếm DM/Self-Chat, push nhánh `2.1` | Đã hoàn thành |
| **Ngày 4** | Thứ 6, 11/12 | 2A (`2.1` FE & PR) | Frontend Pha 2.1: nối đính kèm & `chat-code-text` cho Group, UI `@mention`, Ghim tin nhắn, Mute DM, chạy full kiểm thử & mở PR `2.1` | Chưa làm |
| **Ngày 5** | Thứ 2, 14/12 | Chuyển giao `2A → 2B` | Xử lý nhận xét review & gộp PR `2.1`, đồng bộ `develop` nhận hạ tầng từ Gia & Luân, thiết kế chi tiết Chặng 2B | Chưa làm |
| **Ngày 6** | Thứ 3, 15/12 | 2B (`US-V2-23`) | Bộ nhận `RabbitMQ` tin cậy (`Manual ACK`, thử lại có giãn cách, `DLQ`, `ProcessedEvent`) + kiểm thử | Chưa làm |
| **Ngày 7** | Thứ 4, 16/12 | 2B (`US-V2-26`) | Xóa bộ nhớ đệm đồng bộ & giới hạn tần suất phân tán trên `Redis` (`429`) + kiểm thử tích hợp | Chưa làm |
| **Ngày 8** | Thứ 5, 17/12 | 2B (`US-V2-07`, `08`) | Giao diện Đang nhập tin nhắn & Chấm trạng thái trực tuyến (`Online` / `Last Seen`) cho DM & Group | Chưa làm |
| **Ngày 9** | Thứ 6, 18/12 | 2B (Chốt Sprint) | Kiểm thử toàn trình BE + FE, kiểm thử tay 2 trình duyệt, mở & gộp PR `2B`, dọn quy tắc tạm | Chưa làm |

---

## 3. Kế Hoạch Chi Tiết Theo Ngày (Đủ 5 Bước Vòng Đời Module)

### TUẦN 1 — CHẶNG 2A (Nền tảng `2.0-B` & Hoàn thiện nghiệp vụ `2.1`)

---

#### Ngày 1 — Thứ 3, 08/12/2026 *(Pha 2.0-B: Lõi S3, Tắt thông báo & Giao diện ảnh DM)* `[ĐÃ HOÀN THÀNH]`

- **1. Phân tích & thiết kế**
  - [x] Rà soát hợp đồng từ Pha `2.0-A` (`ChatAttachmentService`, `ChatAttachmentDocument`, `ErrorCode`, `ChatEventType`).
  - [x] Đồng bộ đặc tả `chat-phase2-spec.md`, `chat-decisions-adr.md` (chốt giới hạn quyền ghim Kênh & dời `Rich Text` sang Chặng 2B).
- **2. Triển khai Backend (`growth-lab-be`)**
  - [x] Xây dựng lớp lưu trữ `AwsS3Properties`, `ChatMediaStorage`, `S3ChatMediaStorage` (hỗ trợ cả AWS S3 thật, MinIO và LocalStack qua `GO_AWS_S3_ENDPOINT`).
  - [x] Triển khai `ChatAttachmentController`, `ChatAttachmentServiceImpl`, `ChatAttachmentCleanupJob` và nối `attachmentIds` vào `ChatMessageServiceImpl`.
  - [x] Triển khai `ChatRoomMuteController`, `ChatRoomMuteService`, `ChatRoomMuteServiceImpl` (`PUT /api/v1/chat/rooms/{roomId}/mute`, phát `ROOM_MUTE_UPDATED`).
  - [x] Mở rộng `ChatReadStateServiceImpl` hỗ trợ phòng dạng Kênh (`CHANNEL`) và phát `CHANNEL_READ_STATE_UPDATED`.
- **3. Triển khai Frontend (`growth-lab-fe`)**
  - [x] Tạo `chat-attachment-service.ts`, `chat-media-upload.ts`, `chat-image-attachments.tsx` (nén WebP, lưới ảnh thu nhỏ, phóng to ảnh).
  - [x] Nối tải/xem ảnh vào `direct-message-room-view.tsx` và `use-chat-messages.ts`.
  - [x] Tạo `chat-code-text.tsx` hiển thị khối mã lệnh `Markdown` an toàn (không dùng HTML thô).
- **4. Kiểm thử**
  - [x] Viết và chạy xanh `ChatAttachmentServiceImplTest`, `ChatMessageAttachmentTest`, `ChatRoomMuteAndReadStateTest`, `ChatAttachmentIT` (LocalStack S3).
- **5. Rà soát & Tiêu chí hoàn thành cuối ngày**
  - [x] Kiểm tra không xung đột file với nhánh `2.0-C` của Luân.

---

#### Ngày 2 — Thứ 4, 09/12/2026 *(Gộp 2.0-B, chuẩn hóa AC-02/03/04 & Đính kèm DOCUMENT)* `[ĐÃ HOÀN THÀNH]`

- **1. Phân tích & thiết kế**
  - [x] Kiểm tra chéo PR `2.0-C` của Luân (`Notification` cầu nối + vận hành MongoDB) để chốt cách lọc người tắt thông báo khi phát `ChatNotificationRequestedEvent`.
  - [x] Đối chiếu 12 tiêu chí (`AC-01` → `AC-12`) của `US-CHAT-V2-01` để phát hiện thiếu sót ở `AC-02`, `AC-03`, `AC-04`.
  - [x] Dựng môi trường lưu trữ MinIO cục bộ (`cgr.dev/chainguard/minio`, bucket `growth-lab-chat-media-dev`) và cấu hình `.env`.
- **2. Triển khai Backend (`growth-lab-be`)**
  - [x] Gộp PR `2.0-B` vào `develop` và rẽ nhánh mới `Khang/chat-phase2-1`.
  - [x] Tạo `ChatAttachmentProperties` (đọc 4 thông số giới hạn dung lượng & số tệp từ `application.properties`, không gán cứng trong code Java — hoàn tất `AC-03`, `AC-04`).
  - [x] Bổ sung `readObjectHeaderBytes` (`Range: bytes=0-15`) trên `S3ChatMediaStorage`, đối chiếu khớp đuôi tệp – MIME ở `presignUpload` và kiểm tra chữ ký đầu tệp (*magic bytes*) + `contentType` trên S3 ở `attachToTarget` (sai thì từ chối và xóa trên S3 — hoàn tất `AC-02`).
- **3. Triển khai Frontend (`growth-lab-fe`)**
  - [x] Gộp PR `2.0-B` vào `develop` và rẽ nhánh mới `Khang/chat-phase2-1`.
  - [x] Mở rộng `chat-media-upload.ts`, `chat-image-attachments.tsx`, `direct-message-room-view.tsx` hỗ trợ đính kèm đủ 11 loại tài liệu `DOCUMENT` (suy luận MIME khi trình duyệt Windows bỏ trống `file.type`, nút `Paperclip` chọn chung ảnh & tài liệu).
  - [x] Tạo trang xem tài liệu toàn màn hình ở tab mới `/chat-document-viewer` (`chat-document-reader-modal.tsx`) hỗ trợ xem trực tiếp `PDF`, `DOCX` (lọc `DOMPurify`), `XLSX`/`XLS`, `CSV`, `TXT`, nút Tải về, nút Toàn màn hình và nút Chia sẻ (chuyển tiếp sang 1 hoặc nhiều phòng chat).
- **4. Kiểm thử**
  - [x] Chạy xanh 22 unit test (`ChatAttachmentServiceImplTest`, `ChatMessageAttachmentTest`, `ChatModuleBoundaryTest`) và `ChatAttachmentIT` (LocalStack S3 + JaCoCo).
  - [x] Chạy xanh FE: `npm run lint` (0 lỗi), `npm run test:i18n` (5/5), `npm run test:internal` (7/7), `npm run build`.
- **5. Rà soát & Tiêu chí hoàn thành cuối ngày**
  - [x] Gom tài liệu trọng tâm Sprint 5 vào thư mục cục bộ `docs/chat/sprint-5/` và khóa trong `.git/info/exclude`.

---

#### Ngày 3 — Thứ 5, 10/12/2026 *(Pha 2.1 Backend + Khung thông báo nổi & Ghim/Tìm kiếm DM)* `[ĐÃ HOÀN THÀNH]`

- **1. Phân tích & thiết kế**
  - [x] Đọc lại đặc tả `US-CHAT-V2-04` (`@mention`), `US-CHAT-V2-05` (Ghim tin nhắn) và `US-CHAT-V2-10` (`muted` trên `DirectMessageRoomResponse`).
  - [x] Kiểm tra các trường đã có sẵn từ `2.0-A` trong `ChatMessageDocument`, `SendChatMessageRequest`, `UpdateChatMessageRequest`, `ChatMessageResponse`, `ChatNotificationRequestedEvent`.
  - [x] Xác nhận quy ước `occurredAt` khi phát `ChatNotificationRequestedEvent` (tạo tin mới dùng `createdAt`, sửa tin thêm người được nhắc dùng `editedAt` để tránh trùng `eventId` bên `ChatNotificationEventListener`).
- **2. Triển khai Backend (`growth-lab-be`)**
  - [x] **`DirectMessageServiceImpl`:** Trả thêm trạng thái `muted` của người gọi trên danh sách và chi tiết phòng DM / Self-Chat.
  - [x] **Nhắc tên thành viên (`@mention` & `@all`/`@everyone`):**
    - [x] Cập nhật `ChatMessageValidatorImpl` (và `StubChatMessageValidator`) kiểm tra danh sách `mentionedAccountIds` (thuộc thành viên `ACTIVE` trong phòng, lọc trùng, bỏ qua người gửi) và **chặn cả nhắc tên cá nhân lẫn `mentionAll = true` trong phòng `DM` và `Self-Chat`** (`400`).
    - [x] Cập nhật `ChatMessageServiceImpl` (chuyển sang `@RequiredArgsConstructor`, bỏ `@Autowired`): lưu `mentionedAccountIds` và `mentionAll` trong `sendMessage` & `updateMessage`; giữ hỗ trợ sửa tin nhắn chỉ có tệp đính kèm/bài chia sẻ.
    - [x] Lọc bỏ những thành viên đang tắt thông báo (`muted`) rồi phát sự kiện `ChatNotificationRequestedEvent` (`eventType = "CHAT_MENTION"`, `targetType = "CHAT_MESSAGE"`); khi sửa tin nhắn chỉ bắn thông báo cho **người được nhắc tên mới thêm vào**.
  - [x] **Ghim & bỏ ghim tin nhắn (`US-CHAT-V2-05`):**
    - [x] Thêm 3 đầu mối API trong `ChatMessageController`:
      - `GET /api/v1/chat/rooms/{roomId}/messages/pinned`
      - `POST /api/v1/chat/rooms/{roomId}/messages/{messageId}/pin`
      - `DELETE /api/v1/chat/rooms/{roomId}/messages/{messageId}/pin`
    - [x] Triển khai trong `ChatMessageServiceImpl` + `ChatMessageRepository`: mọi thành viên `ACTIVE` đều ghim/bỏ ghim được; chặn ghim khi phòng/dự án đã lưu trữ (`409`), chặn ghim tin đã thu hồi (`409 MESSAGE_ALREADY_REVOKED`), chặn vượt quá **5 tin ghim/phòng** (`409 PIN_LIMIT_REACHED`); tự động bỏ ghim khi thu hồi tin nhắn (`revokeMessage`); phát sự kiện WebSocket `MESSAGE_PINNED` / `MESSAGE_UNPINNED`.
- **3. Triển khai Frontend (`growth-lab-fe`)**
  - [x] Cập nhật `chat-service.ts` bổ sung hàm gọi 3 API Ghim/bỏ ghim và truyền `mentionedAccountIds`, `mentionAll` trong `sendRoomMessage` / `editRoomMessage`.
  - [x] *(Làm vượt kế hoạch)* Tạo khung thông báo tin nhắn mới nổi toàn cục góc dưới bên phải (`chat-message-toast-host.tsx`, gắn trong `app-shell.tsx`): hiển thị ảnh đại diện, tên người nhắn, nhãn nhóm và nội dung tin nhắn; tự trượt sang phải biến mất sau **5 giây** (tạm dừng khi rê chuột) hoặc khi bấm nút `X`, bấm vào khung mở đúng đoạn chat; hiệu ứng 3 vòng gợn sóng + lấp lánh nhẹ bằng `motion` và `lottie-react`.
  - [x] *(Làm vượt kế hoạch)* Đưa giao diện **Ghim/Bỏ ghim tin nhắn** (thanh tin ghim 1 dòng có cắt `...`, danh sách tối đa 5 tin ghim, menu thao tác, đồng bộ WebSocket) và **Tìm kiếm tin nhắn** (`searchMessages`) lên màn `DM` & `Self-Chat` (`direct-message-room-view.tsx`, `use-chat-messages.ts`, `chat-dm-phase2-messages.ts`).
- **4. Kiểm thử**
  - [x] Viết `ChatMessagePinTest` (10 ca: ghim, bỏ ghim, chạm trần 5 tin trả `409 PIN_LIMIT_REACHED`, thu hồi tin tự gỡ ghim, chặn khi phòng `archived`, tôn trọng `visibleFromSeq` / ẩn riêng).
  - [x] Viết `ChatMessageMentionAndDmMuteTest` (6 ca: `muted` trên DM, chặn `@mention` & `@all` ở DM/Self-Chat, lọc người đang `muted` khi phát `ChatNotificationRequestedEvent`, chỉ bắn cho người mới thêm khi sửa tin) và cập nhật 6 tệp test dùng constructor mới của `ChatMessageServiceImpl`.
  - [x] Chạy sạch `.\mvnw.cmd clean test "-Dtest=ChatGroupReadAndSearchUnitTest,ChatHideMessageForMeTest,ChatMessageAttachmentTest,ChatMessageReactionTest,ChatMessageReplyTest,ChatRealtimeDmSyncTest,ChatMessagePinTest,ChatMessageMentionAndDmMuteTest,ChatModuleBoundaryTest"`: **44/44 đạt**, 0 lỗi.
  - [x] Chạy kiểm thử Frontend: `npm run lint` (0 lỗi), `npm run test:i18n` (5/5), `npm run test:internal` (7/7), `npm run build` và `.\node_modules\.bin\tsc.cmd --noEmit` đều đạt.
- **5. Rà soát & Tiêu chí hoàn thành cuối ngày**
  - [x] `ChatModuleBoundaryTest` xanh 100% (không `import` `notification` vào `chat`), không dùng `@Autowired` trong `ChatMessageServiceImpl`.
  - [x] Commit và đẩy cả BE (`8fd8f0c`) và FE (`c629d8a`) lên nhánh `origin/Khang/chat-phase2-1`.

---

#### Ngày 4 — Thứ 6, 11/12/2026 *(Pha 2.1 Frontend: Đính kèm Group, `@mention`, Ghim, Mute DM & Mở PR 2.1)*

- **1. Phân tích & thiết kế**
  - [ ] Kiểm tra lại toàn bộ file FE thuộc phạm vi Khang (`group-chat-room-view.tsx`, `direct-message-room-view.tsx`, `direct-message-info-drawer.tsx`, `use-chat-messages.ts`, `chat-dm-phase2-messages.ts`) để chắc chắn không đụng `src/lib/i18n/messages.ts`.
  - [ ] Kiểm tra cách `use-chat-messages.ts` xử lý sự kiện WebSocket `MESSAGE_PINNED`, `MESSAGE_UNPINNED` và `ROOM_MUTE_UPDATED`.
- **2. Triển khai Backend (`growth-lab-be`)**
  - [ ] Rà soát các ca biên BE còn thiếu sau khi ghép thử với FE (ví dụ: người mới vào nhóm không nhìn thấy tin ghim có `seq <= visibleFromSeq`, định dạng trả về `pinnedAt`/`pinnedBy`).
- **3. Triển khai Frontend (`growth-lab-fe`)**
  - [ ] **Màn hình Nhóm (`group-chat-room-view.tsx`):**
    - [ ] Nối bộ chọn tệp ảnh & tài liệu (`CHAT_ATTACHMENT_INPUT_ACCEPT`, `createPendingAttachment`, `ChatImageAttachments`, kéo-thả & dán tệp) giống DM.
    - [ ] Nối `chat-code-text.tsx` hiển thị khối mã lệnh an toàn cho nội dung tin nhắn nhóm (và kiểm tra lại trên DM).
  - [ ] **Giao diện `@mention` (DM & Group):**
    - [ ] Thêm hộp gợi ý chọn thành viên khi gõ `@` trong khung soạn tin (`@tên` cho thành viên trong nhóm; `@all`/`@everyone` chỉ hiện trong Group, ẩn ở DM/Self-Chat).
    - [ ] Làm nổi bật phần nhắc tên trong bong bóng tin nhắn (không dùng HTML thô, giữ an toàn chống `XSS`).
  - [ ] **Giao diện Ghim & bỏ ghim tin nhắn (DM & Group):**
    - [ ] Thêm nút **Ghim / Bỏ ghim** trong menu thao tác tin nhắn.
    - [ ] Hiển thị thanh tin ghim gọn đầu phòng chat + danh sách tối đa 5 tin ghim (bấm vào nhảy tới đúng tin nhắn đó).
    - [ ] Xử lý cập nhật trực tiếp qua WebSocket `MESSAGE_PINNED` / `MESSAGE_UNPINNED` trong `use-chat-messages.ts`.
  - [ ] **Nút Tắt thông báo DM (`direct-message-info-drawer.tsx`):**
    - [ ] Gắn nút bật/tắt thông báo gọi `chatAttachmentApi.setRoomMute(roomId, muted)` và đồng bộ trạng thái `muted`.
  - [ ] **Từ điển đa ngôn ngữ:** Bổ sung đầy đủ khóa EN/VI cho `@mention`, Ghim tin nhắn, Mute DM vào `src/lib/i18n/chat-dm-phase2-messages.ts`.
- **4. Kiểm thử**
  - [ ] Chạy toàn bộ kiểm thử Backend: `.\mvnw.cmd clean verify` (Unit Test + Testcontainers `*IT` + JaCoCo).
  - [ ] Chạy toàn bộ kiểm thử Frontend: `npm run lint`, `npm run test:i18n`, `npm run test:internal`, `.\node_modules\.bin\tsc.cmd --noEmit`, `npm run build`.
  - [ ] Kiểm thử tay trên `localhost:3000` (kèm MinIO cổng `9000`): gửi ảnh/tài liệu trên Group, mở xem toàn màn hình & chia sẻ tài liệu, gõ `@mention` / `@all`, ghim đủ 5 tin + kiểm tra lỗi tin thứ 6, bật/tắt Mute DM.
- **5. Rà soát & Tiêu chí hoàn thành cuối ngày**
  - [ ] Đẩy nhánh `Khang/chat-phase2-1` (cả BE & FE) và **mở PR Pha 2.1** nhắm vào `develop`.
  - [ ] Báo nhóm (Gia & Luân) review chéo để chốt gộp toàn bộ Chặng 2A.

---

### TUẦN 2 — CHẶNG 2B (RabbitMQ Consumer tin cậy, Redis Rate Limit/Cache & UI Realtime)

> **Điều kiện vào Tuần 2:** PR Pha 2.1 của cả 3 thành viên (Khang, Gia, Luân) đã gộp xong vào `develop`.

---

#### Ngày 5 — Thứ 2, 14/12/2026 *(Đóng Chặng 2A, đồng bộ hạ tầng 2B & Thiết kế chi tiết)*

- **1. Phân tích & thiết kế**
  - [ ] Xử lý các nhận xét review (nếu có) và gộp xong PR Pha `2.1` (BE & FE) vào `develop`.
  - [ ] Kéo `develop` mới nhất về máy và rẽ nhánh mới cho Chặng 2B (ví dụ `Khang/chat-phase2b-consumer-ratelimit` ở BE và `Khang/chat-phase2b-typing-presence-ui` ở FE).
  - [ ] Đọc kỹ nhánh hạ tầng đã gộp của **Gia** (`RabbitMQ` `ConnectionFactory`, `Topic Exchange`, `Event Envelope`, `outbox_events`) và của **Luân** (`Redis` config, quy ước đặt khóa, sự kiện WebSocket `Typing` & `Presence`).
  - [ ] Chốt thiết kế 3 cụm việc của Khang:
    1. Bảng/collection `processed_events` (`eventId` duy nhất + chỉ mục tự xóa theo TTL) để chống xử lý trùng.
    2. Cơ chế `Manual ACK`, thử lại có giãn cách (`Retry` backoff) và hàng đợi lỗi (`DLQ`) cho Consumer.
    3. Bộ khóa & ngưỡng giới hạn tần suất (`Rate Limit`) trên Redis cho API gửi tin và tải tệp đính kèm (`429 Too Many Requests` + `Retry-After`).
- **2. Triển khai Backend (`growth-lab-be`)**
  - [ ] Tạo khung cấu hình & đối tượng dữ liệu nền (`ProcessedEventDocument`, `ProcessedEventRepository`, Flamingock migration tạo chỉ mục duy nhất cho `eventId` nếu cần, lớp cấu hình `ChatRateLimitProperties`).
- **3. Triển khai Frontend (`growth-lab-fe`)**
  - [ ] Kiểm tra và đồng bộ kiểu sự kiện WebSocket mới (`TYPING_STARTED`, `TYPING_STOPPED`, `PRESENCE_UPDATED` theo đúng hợp đồng Luân chốt) vào `types.ts` / `use-chat-websocket.ts`.
- **4. Kiểm thử**
  - [ ] Chạy khởi động thử `Docker Compose` kèm `RabbitMQ` + `Redis` + `MongoDB` + `PostgreSQL` + `MinIO` trên máy cục bộ để xác nhận toàn bộ hạ tầng Chặng 2B hoạt động trơn tru.
- **5. Rà soát & Tiêu chí hoàn thành cuối ngày**
  - [ ] Toàn bộ Chặng 2A đã nằm gọn trong `develop`, môi trường cục bộ Chặng 2B sẵn sàng 100%.

---

#### Ngày 6 — Thứ 3, 15/12/2026 *(Chặng 2B — `US-CHAT-V2-23`: Bộ nhận `RabbitMQ` tin cậy)*

- **1. Phân tích & thiết kế**
  - [ ] Xác định các hàng đợi Consumer cần lắng nghe từ `Topic Exchange` của Gia (ví dụ: thông báo sự kiện chat, đồng bộ trạng thái).
  - [ ] Phân tách rõ lỗi tạm thời (thử lại có giãn cách) và lỗi dữ liệu hỏng không thể phục hồi (đẩy thẳng vào `DLQ`).
- **2. Triển khai Backend (`growth-lab-be`)**
  - [ ] Cấu hình `RabbitListenerContainerFactory` với chế độ xác nhận thủ công (`AcknowledgeMode.MANUAL`), giới hạn số tin nhận trước (`prefetch`) và chính sách thử lại có giãn cách (`exponential backoff`).
  - [ ] Xây dựng dịch vụ chống xử lý trùng (`IdempotentEventProcessor` dùng `ProcessedEventRepository` với khóa duy nhất `eventId`) để xử lý lại sự kiện từ `DLQ` hoặc nhận trùng gói tin **không tạo thông báo/tác vụ lặp**.
  - [ ] Triển khai các Consumer độc lập gọi `channel.basicAck(...)` khi thành công và `channel.basicNack(..., requeue = false)` để định tuyến sang `DLQ` sau khi hết lượt thử lại.
  - [ ] Ghi nhật ký có cấu trúc (`eventId`, `routingKey`, số lần thử, không lộ dữ liệu nhạy cảm) và cập nhật chỉ số đo lường (`ChatMetrics`).
- **3. Triển khai Frontend (`growth-lab-fe`)**
  - [ ] Không thay đổi FE trong ngày này (tập trung trọn vẹn cho độ tin cậy phía BE).
- **4. Kiểm thử**
  - [ ] Viết Unit Test kiểm tra nhánh `ACK`, `NACK` → `DLQ`, và bỏ qua sự kiện đã tồn tại trong `ProcessedEvent`.
  - [ ] Viết Integration Test (`ChatReliableConsumerIT` dùng Testcontainers `RabbitMQ`): gửi trùng 1 `eventId` 2 lần chỉ xử lý 1 lần; giả lập lỗi liên tiếp kiểm tra tin rơi đúng vào `DLQ`; phát lại từ `DLQ` không gây trùng.
- **5. Rà soát & Tiêu chí hoàn thành cuối ngày**
  - [ ] `ChatReliableConsumerIT` và `ChatModuleBoundaryTest` xanh 100%.

---

#### Ngày 7 — Thứ 4, 16/12/2026 *(Chặng 2B — `US-CHAT-V2-26`: Xóa bộ nhớ đệm đồng bộ & Giới hạn tần suất `Redis`)*

- **1. Phân tích & thiết kế**
  - [ ] Rà soát các điểm đọc đang dùng bộ nhớ đệm từ phần của Luân để gắn đúng sự kiện xóa đệm đồng bộ giữa nhiều máy chủ khi dữ liệu thay đổi (quyền thành viên, trạng thái phòng, tệp đính kèm).
  - [ ] Chốt ngưỡng giới hạn tần suất theo tài khoản + thao tác (đọc từ cấu hình `application.properties`, không gán cứng): gửi tin nhắn (`POST .../messages`), xin đường dẫn tải tệp (`POST .../attachments/presign`).
- **2. Triển khai Backend (`growth-lab-be`)**
  - [ ] Xây dựng bộ giới hạn tần suất phân tán trên `Redis` (`RedisChatRateLimiter` dùng cửa sổ trượt hoặc bộ đếm có `TTL` nguyên tử qua Lua script / Redis ops).
  - [ ] Gắn kiểm tra giới hạn tần suất cho các API gửi tin và tải tệp; khi vượt ngưỡng trả đúng `429 Too Many Requests` kèm mã lỗi chuẩn và header `Retry-After`.
  - [ ] Triển khai cơ chế **dự phòng an toàn (`fail-open` có ghi cảnh báo)** khi `Redis` tạm thời mất kết nối để không làm sập luồng nhắn tin cốt lõi.
  - [ ] Nối cơ chế xóa bộ nhớ đệm đồng bộ (`cache invalidation`) khi thu hồi/cập nhật quyền hoặc thông tin phòng trên nhiều máy chủ.
- **3. Triển khai Frontend (`growth-lab-fe`)**
  - [ ] Xử lý hiển thị thông báo thân thiện khi API trả về `429 Too Many Requests` trong `direct-message-room-view.tsx` và `group-chat-room-view.tsx` (thêm khóa dịch EN/VI vào `chat-dm-phase2-messages.ts`).
- **4. Kiểm thử**
  - [ ] Viết Unit Test kiểm tra tính toán cửa sổ giới hạn, `429` + `Retry-After`, và cơ chế dự phòng khi Redis báo lỗi.
  - [ ] Viết Integration Test (`ChatRedisRateLimitIT` dùng Testcontainers `Redis`): bắn vượt ngưỡng liên tiếp nhận `429`, chờ hết cửa sổ thời gian gửi lại thành công `200`, kiểm tra xóa cache đồng bộ.
- **5. Rà soát & Tiêu chí hoàn thành cuối ngày**
  - [ ] `ChatRedisRateLimitIT` và toàn bộ unit test module Chat xanh 100%.

---

#### Ngày 8 — Thứ 5, 17/12/2026 *(Chặng 2B — `US-CHAT-V2-07` & `US-CHAT-V2-08`: Giao diện Đang nhập & Trực tuyến)*

- **1. Phân tích & thiết kế**
  - [ ] Đối chiếu hợp đồng sự kiện WebSocket `Typing` và `Presence` (Online / Offline / Last Seen / trạng thái ẩn) từ phần BE của Luân.
  - [ ] Thiết kế cơ chế giảm tần suất gửi tín hiệu đang gõ (`throttle` ~2–3 giây/lần) và tự tắt hiển thị phía người nhận sau `TTL` (~5 giây) nếu không nhận thêm tín hiệu mới để tránh bị kẹt chữ "đang nhập...".
- **2. Triển khai Backend (`growth-lab-be`)**
  - [ ] Chỉ phối hợp kiểm tra nhanh đầu cuối với nhánh BE của Luân nếu phát hiện lệch tên trường JSON.
- **3. Triển khai Frontend (`growth-lab-fe`)**
  - [ ] **Đang nhập tin nhắn (`US-CHAT-V2-07`):**
    - [ ] Tạo hook `use-chat-typing.ts` quản lý gửi sự kiện đang gõ có giãn cách và tự dọn danh sách người đang nhập khi hết hạn hoặc khi họ vừa gửi tin nhắn.
    - [ ] Gắn dòng trạng thái "A đang nhập..." / "A và B đang nhập..." ngay phía trên thanh soạn tin ở cả `direct-message-room-view.tsx` và `group-chat-room-view.tsx` (không hiện ở Self-Chat).
  - [ ] **Trạng thái trực tuyến (`US-CHAT-V2-08`):**
    - [ ] Tạo hook/component `ChatPresenceBadge` hiển thị chấm xanh trực tuyến và thời gian hoạt động gần nhất (`Last Seen`, tôn trọng trạng thái ẩn của người dùng).
    - [ ] Gắn chấm trực tuyến lên tiêu đề phòng DM, danh sách hội thoại DM và danh sách thành viên phòng nhóm.
  - [ ] **Từ điển đa ngôn ngữ:** Bổ sung đầy đủ chuỗi EN/VI (`đang nhập...`, `Đang hoạt động`, `Hoạt động ... phút trước`) vào `src/lib/i18n/chat-dm-phase2-messages.ts`.
- **4. Kiểm thử**
  - [ ] Chạy `npm run lint`, `npm run test:i18n`, `npm run test:internal`, `npm run build`.
  - [ ] Mở 2 trình duyệt đăng nhập 2 tài khoản khác nhau để kiểm thử thực tế: gõ chữ thấy hiện "đang nhập...", dừng gõ tự tắt sau vài giây; tắt tab/mất mạng chuyển sang ngoại tuyến & hiện `Last Seen`.
- **5. Rà soát & Tiêu chí hoàn thành cuối ngày**
  - [ ] Không có rò rỉ bộ đếm thời gian (`setTimeout` / `setInterval` được dọn sạch khi chuyển phòng hoặc đóng trang).

---

#### Ngày 9 — Thứ 6, 18/12/2026 *(Kiểm thử toàn trình, Chốt PR Chặng 2B & Đóng Sprint 5)*

- **1. Phân tích & thiết kế**
  - [ ] Rà soát toàn bộ danh sách tiêu chí nghiệm thu (`AC`) của tất cả US Khang phụ trách (`US-V2-01`, `04`, `05`, `07`, `08`, `10`, `23`, `26`).
- **2. Triển khai Backend (`growth-lab-be`)**
  - [ ] Sửa nốt các lỗi nhỏ hoặc nhận xét code review phát sinh khi chạy thử tích hợp cả 3 nhánh của nhóm.
- **3. Triển khai Frontend (`growth-lab-fe`)**
  - [ ] Tinh chỉnh chi tiết giao diện (chế độ tối/sáng `Dark/Light`, hiển thị màn hình nhỏ, trạng thái tải & lỗi tiếng Anh + tiếng Việt).
- **4. Kiểm thử toàn diện (Full Verification Gate)**
  - [ ] **Backend:** Chạy `.\mvnw.cmd clean verify` — xác nhận 100% Unit Test + Testcontainers `*IT` (PostgreSQL, MongoDB, LocalStack S3, RabbitMQ, Redis) + `ChatModuleBoundaryTest` + JaCoCo đều xanh.
  - [ ] **Frontend:** Chạy đầy đủ:
    - `npm run lint`
    - `npm run test:i18n && npm run test:internal`
    - `.\node_modules\.bin\tsc.cmd --noEmit`
    - `npm run build && npm run build:vinext`
  - [ ] **Kiểm thử tay đầu cuối (2 tài khoản song song):** Gửi ảnh & tài liệu (DM + Group) → Mở xem toàn màn hình & Chia sẻ → `@mention` & `@all` (kiểm tra chuông thông báo + lọc người Mute) → Ghim/bỏ ghim 5 tin → Bắn quá tần suất nhận `429` → Kiểm tra Đang nhập & Trực tuyến.
- **5. Rà soát, Gộp PR & Đóng Sprint 5**
  - [ ] Mở PR Chặng 2B (BE & FE), kiểm tra CI xanh và gộp vào `develop`.
  - [ ] Kiểm tra lại toàn bộ `git status` không có file nhạy cảm (`.env`) hoặc file tạm bị đẩy nhầm.
  - [ ] **Dọn quy tắc tạm:** Xóa file `.agents/rules/temp-chat-phase2-1-boundaries.md` sau khi hoàn tất Sprint 5.

---

## 4. Danh Sách Kiểm Tra Chốt Sprint 5 (Definition of Done)

- [ ] `.\mvnw.cmd clean verify` xanh 100% trên `growth-lab-be`.
- [ ] `npm run lint`, `npm run test:i18n`, `npm run test:internal`, `npm run build`, `npm run build:vinext` xanh 100% trên `growth-lab-fe`.
- [ ] Không sửa `src/lib/i18n/messages.ts` trong suốt Pha 2.1; mọi khóa EN & VI đều đối xứng.
- [ ] Không lộ `password_hash`, token thô, đường dẫn S3 công khai hoặc stack trace ra phản hồi API / WebSocket / nhật ký.
- [ ] Đã xóa file quy tắc tạm `.agents/rules/temp-chat-phase2-1-boundaries.md` khi đóng Sprint.
