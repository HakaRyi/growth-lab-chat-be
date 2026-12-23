# Danh Sách Công Việc Giai Đoạn 2 — MCP Server (Nhóm Chat & Kênh Thông Báo)

> **Nhánh tài liệu:** `Khang/mcp-server-docs`  
> **Khi bắt đầu viết mã nguồn:** Tạo nhánh mới kèm mã công việc theo quy ước `<accountName>/<ticketId>-<kebab-description>`.  
> **Tài liệu liên quan:** [mcp-server-spec.md](./mcp-server-spec.md) · [mcp-phase1-tasks.md](./mcp-phase1-tasks.md)  
> **Điều kiện tiên quyết:** Giai đoạn 1 (`Self-Chat`) đã hoàn tất và chạy ổn định từ ứng dụng AI tới giao diện web.  
> **Phạm vi giai đoạn 2:** Cho phép trợ lý AI **tra cứu nhóm chat và kênh thông báo trong từng dự án (`projectId != null`)**, **gửi báo lỗi/tin nhắn vào nhóm chat**, và **đăng thông báo lên kênh**, **bắt buộc có bước hiện bản nháp để người dùng xác nhận (`confirmed: true`) trước khi gửi**.

---

## Tổng Quan Thứ Tự Thực Hiện

```text
Task 1: Mở rộng quyền (scopes) cho nhóm chat và kênh trong Personal Access Token
  -> Task 2: Mở cổng giao tiếp công khai Group & Channel trong com.go.go.chat.contract
  -> Task 3: Bổ sung cơ chế khóa xác nhận (confirmed: true) trước khi gửi thật
  -> Task 4: Thêm 2 công cụ tra cứu (`list_chat_groups`, `list_chat_channels`)
  -> Task 5: Thêm 2 công cụ gửi tin/đăng thông báo (`send_group_message`, `create_channel_post`)
  -> Task 6: Kiểm thử tự động toàn luồng và cập nhật hướng dẫn sử dụng
```

### Quy tắc kiến trúc giữ nguyên từ giai đoạn 1

- **Cô lập tuyệt đối theo dự án (`D01`):** Chỉ `DM` và `Self-Chat` là toàn hệ thống; mọi thao tác với `GROUP` và `CHANNEL` đều **bắt buộc có `projectId`**, không trộn dữ liệu giữa các dự án.
- **Không tạo thư mục `internal` trong `chat`:** Giữ nguyên các dịch vụ `ChatGroupService`, `ChatChannelService`, `ChatChannelPostService`, `ChatMessageService` trong `src/main/java/com/go/go/chat/service/`.
- **Gói `com.go.go.mcp` chỉ gọi qua `com.go.go.chat.contract`:** Giữ ranh giới gọn gàng giữa lớp công cụ AI và tầng nghiệp vụ chat.
- **Không lưu nháp vào bảng `chat_messages`:** `chat_messages` hiện chưa có trạng thái bản nháp (`draft`); bản nháp chỉ tồn tại ngay trong cuộc hội thoại giữa người dùng và AI trước khi gửi thật.

---

## Task 1 — Mở Rộng `scopes` Cho Nhóm Chat Và Kênh Thông Báo

- **Mục tiêu:** Cho phép người dùng khi tạo mã khóa cá nhân `gl_pat_...` tự chọn rõ AI chỉ được phép ghi chú cá nhân hay được phép đọc/gửi trong nhóm chat và kênh thông báo.
- **Đầu vào (`Input Event`):**
  - `POST /api/v1/account/personal-access-tokens` kèm danh sách `scopes` mới: `chat:group:read`, `chat:group:write`, `chat:channel:read`, `chat:channel:write`.
  - Yêu cầu MCP đi tới `/api/v1/mcp` mang mã `gl_pat_...`.
- **Đầu ra (`Output Event`):**
  - *Cơ sở dữ liệu PostgreSQL:* Cột `scopes` trong bảng `personal_access_tokens` lưu đúng các quyền hợp lệ mà người dùng đã chọn (từ chối nếu truyền tên quyền lạ).
  - *Phiên xác thực Spring Security:* `PersonalAccessTokenAuthenticationFilter` ánh xạ thêm các quyền `SCOPE_chat:group:read`, `SCOPE_chat:group:write`, `SCOPE_chat:channel:read`, `SCOPE_chat:channel:write` vào `Authentication`.
- **Công việc cần làm:**
  1. Cập nhật danh sách `scopes` hợp lệ trong lớp kiểm tra của `PersonalAccessTokenService`.
  2. Giữ mặc định khi tạo mã mới chỉ là `chat:self:read,chat:self:write` (nguyên tắc cấp quyền tối thiểu — người dùng phải chủ động chọn thêm quyền nhóm/kênh).
  3. Kiểm tra `scopes` không được chứa khoảng trắng thừa hay quyền trùng lặp.
- **Cách kiểm tra hoàn thành:**
  - Tạo mã với quyền lạ trả lỗi `400`.
  - Tạo mã mặc định không có quyền nhóm/kênh; khi gọi công cụ nhóm/kênh phải bị chặn với lỗi `403`.

---

## Task 2 — Mở Cổng Giao Tiếp Công Khai Cho `Group` & `Channel` Trong `com.go.go.chat.contract`

- **Mục tiêu:** Bọc lại các thao tác cần thiết từ [ChatGroupService](../../../src/main/java/com/go/go/chat/controller/ChatGroupController.java#L75-L86), [ChatChannelService](../../../src/main/java/com/go/go/chat/controller/ProjectChatChannelController.java#L58-L68), [ChatChannelPostService](../../../src/main/java/com/go/go/chat/controller/ProjectChatChannelPostController.java#L50-L61) và [ChatMessageService](../../../src/main/java/com/go/go/chat/controller/ChatMessageController.java#L62-L70) thành giao diện công khai nhỏ trong `com.go.go.chat.contract` (ví dụ `ProjectChatMcpGateway`).
- **Đầu vào (`Input Event`):**
  - *Lệnh từ `com.go.go.mcp`:*
    - `listMyGroups(projectId, callerAccountId, page, size)`
    - `sendGroupMessage(projectId, groupRoomId, callerAccountId, content, clientMessageId)`
    - `listMyChannels(projectId, callerAccountId, page, size)`
    - `createChannelPost(projectId, channelId, callerAccountId, request)`
- **Đầu ra (`Output Event`):**
  - *Kết quả trả về cho `com.go.go.mcp`:* Danh sách tóm tắt phòng/kênh (`projectId`, `roomId`, `name`, `isArchived`, quyền gửi/đăng bài) hoặc thông tin tin nhắn/bài đăng vừa lưu (`messageId`, `seq`, `createdAt`).
  - *Sự kiện hệ thống phát sinh:*
    - MongoDB lưu tin nhắn nhóm hoặc bài đăng kênh mới (giữ nguyên cơ chế chống trùng `clientMessageId`).
    - Hệ thống tự đẩy sự kiện thời gian thực qua WebSocket tới các thành viên trong nhóm/kênh của đúng dự án đó.
- **Công việc cần làm:**
  1. Khai báo giao diện công khai trong `com.go.go.chat.contract` và lớp triển khai trong `com.go.go.chat.service`.
  2. Kiểm tra chặt `projectId != null` và `groupRoomId`/`channelId` đúng thuộc `projectId` đó trước khi gửi (theo `D01`).
  3. Kiểm tra lại giới hạn nội dung sau `trim()` là `1..5.000` ký tự Unicode (`code points`) theo `D13`.
- **Cách kiểm tra hoàn thành:**
  - Bài kiểm thử đơn vị xác nhận truyền `groupRoomId` của dự án A kèm `projectId` của dự án B bị từ chối rõ ràng, không gửi nhầm sang dự án khác.

---

## Task 3 — Cơ Chế Khóa Xác Nhận Trước Khi Gửi Vào Nhóm / Kênh

- **Mục tiêu:** Tránh việc AI hiểu nhầm câu nói rồi tự động đăng thông báo hoặc gửi báo lỗi nhầm nhóm làm phiền cả team. Mọi thao tác ghi vào `GROUP` hoặc `CHANNEL` phải đi qua bước **xem trước bản nháp -> người dùng đồng ý -> gọi lại kèm `confirmed: true`**.
- **Đầu vào (`Input Event`):**
  - *Lần gọi 1 (chưa xác nhận):* `send_group_message` hoặc `create_channel_post` với `confirmed: false` (hoặc không truyền `confirmed`).
  - *Lần gọi 2 (đã xác nhận):* Người dùng đồng ý trên khung chat AI -> AI gọi lại với đúng nội dung đó kèm `confirmed: true`.
- **Đầu ra (`Output Event`):**
  - *Ở lần gọi 1 (`confirmed != true`):* **Không ghi vào MongoDB, không phát WebSocket.** Trả về đối tượng xem trước (`status: "CONFIRMATION_REQUIRED"`, tên dự án, tên nhóm/kênh, nội dung chuẩn bị gửi) để AI hiển thị cho người dùng xác nhận.
  - *Ở lần gọi 2 (`confirmed == true`):* Thực hiện gửi thật sang `ProjectChatMcpGateway` và trả kết quả đã lưu.
- **Công việc cần làm:**
  1. Định nghĩa một cấu trúc phản hồi xem trước dùng chung cho cả `send_group_message` và `create_channel_post`.
  2. Viết mô tả công cụ rõ ràng dặn AI **tuyệt đối không tự đặt `confirmed: true`** khi chưa được người dùng gõ đồng ý.
  3. Xử lý an toàn ở phía máy chủ: dù AI có quên xem trước, máy chủ vẫn từ chối ghi nếu `confirmed != true`.
- **Cách kiểm tra hoàn thành:**
  - Gọi trực tiếp công cụ với `confirmed: false` hoặc thiếu `confirmed` -> MongoDB không có bản ghi mới, nhận về `CONFIRMATION_REQUIRED`.
  - Gọi lại với `confirmed: true` -> tin nhắn/bài đăng được lưu thật và hiện trên web.

---

## Task 4 — Thêm 2 Công Cụ Tra Cứu (`list_chat_groups`, `list_chat_channels`)

- **Mục tiêu:** Giúp AI tự tìm đúng mã `roomId` / `channelId` khi bạn chỉ nói bằng tên đời thường (ví dụ: *"gửi lỗi vào nhóm Backend trong dự án Growth Lab"*).
- **Đầu vào (`Input Event`):**
  - *Yêu cầu MCP `POST /api/v1/mcp`:*
    - `list_chat_groups(projectId, page, size)` — cần quyền `chat:group:read`.
    - `list_chat_channels(projectId, page, size)` — cần quyền `chat:channel:read`.
- **Đầu ra (`Output Event`):**
  - *Kết quả MCP trả về cho AI:* Danh sách rút gọn các nhóm/kênh đang hoạt động mà tài khoản có quyền truy cập (kèm `id`, `name`, `projectId`, số lượng thành viên hoặc cờ quyền đăng bài nếu có).
  - *Sự kiện lỗi:* Thiếu quyền -> trả `403` / lỗi MCP; `projectId` không hợp lệ hoặc người dùng không thuộc dự án -> trả lỗi rõ nghĩa để AI báo lại.
- **Công việc cần làm:**
  1. Đăng ký 2 công cụ đọc trong `ProjectChatMcpTools` (gói `com.go.go.mcp`).
  2. Kiểm tra `GrantedAuthority` tương ứng trước khi gọi sang `ProjectChatMcpGateway`.
  3. Giới hạn `size` tối đa `50` để không trả về quá nhiều dữ liệu làm nặng ngữ cảnh AI.
- **Cách kiểm tra hoàn thành:**
  - Người dùng ở dự án A gọi `list_chat_groups(projectId = B)` bị chặn.
  - Danh sách trả về khớp đúng với các nhóm/kênh hiện trên giao diện web của cùng tài khoản.

---

## Task 5 — Thêm 2 Công Cụ Gửi Tin & Đăng Thông Báo (`send_group_message`, `create_channel_post`)

- **Mục tiêu:** Hoàn thiện trọn vẹn kịch bản chính: AI soạn sẵn báo lỗi gửi lên nhóm chat dự án (`send_group_message`) hoặc đăng thông báo lên kênh dự án (`create_channel_post`) sau khi bạn xác nhận bản nháp.
- **Đầu vào (`Input Event`):**
  - *Yêu cầu MCP `POST /api/v1/mcp`:*
    - `send_group_message(projectId, groupId, content, clientMessageId, confirmed)` — cần quyền `chat:group:write`.
    - `create_channel_post(projectId, channelId, title/content theo hợp đồng hiện có, clientMessageId, confirmed)` — cần quyền `chat:channel:write`.
- **Đầu ra (`Output Event`):**
  - *Khi `confirmed != true`:* Trả bản xem trước `CONFIRMATION_REQUIRED` (không ghi cơ sở dữ liệu).
  - *Khi `confirmed == true`:*
    - Trả kết quả đã lưu (`projectId`, `roomId`/`channelId`, `messageId`/`postId`, `seq` nếu là tin nhắn nhóm, `createdAt`).
    - MongoDB lưu bản ghi mới; WebSocket tự đẩy tin nhắn/bài đăng thời gian thực tới tất cả thành viên đang mở nhóm/kênh trên web.
  - *Sự kiện lỗi:* Không có quyền đăng bài trên kênh, nhóm/kênh đã lưu trữ (`archived`), hoặc nội dung vượt `5.000` ký tự Unicode -> trả lỗi dễ hiểu để AI tự thông báo hoặc rút gọn.
- **Công việc cần làm:**
  1. Đăng ký 2 công cụ ghi trong `ProjectChatMcpTools`, bắt buộc đi qua bước khóa xác nhận ở Task 3.
  2. Tự sinh `clientMessageId` nếu AI không truyền vào để chống tạo trùng khi mạng chập chờn.
  3. Giữ nguyên mọi quy tắc kiểm tra quyền thành viên/chủ kênh của tầng dịch vụ chat hiện có (không tự bỏ qua kiểm tra quyền).
- **Cách kiểm tra hoàn thành:**
  - Chạy trọn luồng qua khung chat AI: *"Gửi báo lỗi này vào nhóm ... trong dự án ..."* -> AI hiện bản nháp -> bạn trả lời *"đồng ý"* -> tin nhắn hiện ngay trên web.
  - Tương tự với đăng thông báo lên kênh dự án mà bạn có quyền đăng bài; thử với kênh không có quyền thì bị từ chối đúng cách.

---

## Task 6 — Kiểm Thử Tự Động & Cập Nhật Hướng Dẫn Dùng Nhanh

- **Mục tiêu:** Đảm bảo các tính năng mở rộng ở giai đoạn 2 an toàn trước khi cho cả nhóm dùng chung, và hướng dẫn rõ cách cấp thêm quyền `chat:group:*` / `chat:channel:*`.
- **Đầu vào (`Input Event`):**
  - *Kích hoạt kiểm thử:* Chạy `.\mvnw.cmd test` (và các bài kiểm thử tích hợp liên quan nếu bật Docker).
  - *Kích hoạt thực tế:* Thành viên tạo mã khóa mới có chọn quyền nhóm/kênh và thử cả 2 kịch bản gửi lỗi + đăng thông báo.
- **Đầu ra (`Output Event`):**
  - *Báo cáo kiểm thử:* Xanh toàn bộ cho các tình huống: thiếu quyền `403`, sai `projectId`, `confirmed: false` không ghi dữ liệu, `confirmed: true` gửi thành công, gửi trùng `clientMessageId` không tạo bản sao, vượt `5.000` ký tự Unicode bị từ chối.
  - *Tài liệu:* Bổ sung ví dụ câu lệnh mẫu cho nhóm chat và kênh vào [mcp-server-spec.md](./mcp-server-spec.md).
- **Công việc cần làm:**
  1. Viết bài kiểm thử đơn vị và kiểm thử luồng cho `ProjectChatMcpTools` và `ProjectChatMcpGateway`.
  2. Kiểm tra chéo trên giao diện web `growth-lab-fe` với 2 tài khoản khác nhau (1 người có quyền đăng kênh, 1 người không có quyền).
  3. Rà lại log để chắc chắn không lộ `Authorization: Bearer gl_pat_...`.
- **Cách kiểm tra hoàn thành:**
  - `.\mvnw.cmd test` xanh toàn bộ và kịch bản demo thật trên web chạy đúng quyền, đúng dự án, có bước xác nhận trước khi gửi.

---

## Tóm Lại 1 Câu Để Nhớ

**Giai đoạn 2 gồm 6 task: mở rộng `scopes` nhóm/kênh -> bọc cổng `ProjectChatMcpGateway` theo từng dự án -> khóa xác nhận bản nháp (`confirmed: true`) -> thêm 2 công cụ tra cứu -> thêm 2 công cụ gửi tin/đăng bài -> kiểm thử phân quyền chéo và cập nhật hướng dẫn.**
