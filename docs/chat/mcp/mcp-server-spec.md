# Đặc Tả Tích Hợp MCP Server Trong `growth-lab-be`

> **Nhánh tài liệu:** `Khang/mcp-server-docs` (tạo từ `develop`). Khi tạo nhánh triển khai mã nguồn, đặt tên kèm mã công việc theo quy ước `<accountName>/<ticketId>-<kebab-description>`.  
> **Trạng thái:** Bản chốt thiết kế trước khi viết mã nguồn  
> **Mục tiêu:** Cho phép người dùng trò chuyện trực tiếp với trợ lý AI để ghi chú cá nhân (phiên bản 1), sau đó mở rộng sang gửi báo lỗi lên nhóm chat và đăng thông báo lên kênh thông báo (phiên bản 2) mà không cần tự mở ứng dụng bấm tay.

---

## 1. Hình Dung Nhanh Nguyên Lý

Hãy tưởng tượng backend `growth-lab-be` giống như **một quầy lễ tân** của văn phòng Project Go.
- Trước đây, chỉ có con người bấm nút trên giao diện web mới gửi được yêu cầu vào quầy lễ tân.
- Khi tích hợp thêm **MCP Server** (*cổng giao tiếp chuẩn giúp trợ lý AI biết rõ hệ thống có những thao tác nào và tự gọi đúng thao tác đó*), quầy lễ tân mở thêm một cửa sổ riêng tên là `/api/v1/mcp`.
- Mỗi người dùng được cấp một **thẻ ra vào riêng** (`Personal Access Token` — *mã khóa cá nhân do hệ thống cấp riêng cho từng tài khoản, có thể thu hồi bất kỳ lúc nào mà không cần đưa mật khẩu cho AI*).
- Khi bạn nhắn với AI: *"Ghi chú giúp mình: sáng mai kiểm tra lỗi gửi ảnh ở nhóm Backend"*, AI sẽ tự cầm thẻ của bạn, gọi vào cửa sổ `/api/v1/mcp`, và máy chủ sẽ chuyển thẳng yêu cầu đó vào đúng hàm xử lý chat đã có sẵn trong dự án.

---

## 2. Các Quyết Định Thiết Kế Đã Chốt

| Hạng mục | Quyết định đã chốt | Lý do dễ hiểu |
| :--- | :--- | :--- |
| **Vị trí đặt mã nguồn** | Nhúng thẳng vào `growth-lab-be` (Java 21, Spring Boot `4.1.1`) | Gọi trực tiếp các lớp nghiệp vụ (`DirectMessageService`, `ChatMessageService`) đang chạy sẵn, không phải dựng thêm một máy chủ rời và không lặp lại logic kiểm tra quyền. |
| **Kiểu kết nối** | `Streamable HTTP` tại đường dẫn `/api/v1/mcp` | Chuẩn giao tiếp MCP mới nhất qua HTTP; dùng được ngay cả khi chạy ở máy cá nhân (`http://localhost:8080/api/v1/mcp`) lẫn khi triển khai lên máy chủ chung. |
| **Cách xác thực** | `Personal Access Token` riêng cho từng tài khoản, gửi qua tiêu đề `Authorization: Bearer <token>` | An toàn hơn dùng mật khẩu, không bị hết hạn quá nhanh như thẻ đăng nhập tạm (`accessToken`), và người dùng có thể khóa/thu hồi ngay nếu nghi lộ mã. |
| **Lưu trữ mã khóa** | Chỉ lưu **bản băm** (`SHA-256`) trong bảng PostgreSQL mới | Nếu lỡ có người xem được dữ liệu trong cơ sở dữ liệu thì cũng không đọc được mã khóa gốc của bạn. |
| **Phạm vi phiên bản 1** | Làm gọn đúng **Self-Chat** (ghi chú cá nhân vào phòng chat với chính mình) | Gọn, ít rủi ro, kiểm chứng thông suốt toàn bộ đường đi từ AI -> MCP -> mã khóa -> MongoDB -> WebSocket trước khi mở rộng. |
| **Phạm vi phiên bản 2** | Gửi báo lỗi/tin nhắn lên **nhóm chat** và đăng thông báo lên **kênh** | Phục vụ trọn vẹn nhu cầu làm việc nhóm sau khi phiên bản 1 đã chạy ổn định. |
| **Chính sách an toàn** | Phân tầng theo rủi ro | Ghi chú vào `Self-Chat` (chỉ mình mình thấy) thì gửi thẳng ngay; gửi vào nhóm chat hoặc kênh (nhiều người thấy) thì bắt buộc hiện bản nháp để bạn xác nhận trước khi gửi. |

---

## 3. Luồng Xử Lý Tổng Thể (Phiên Bản 1 — Ghi Chú Self-Chat)

```text
Người dùng nhắn trong khung AI
  -> Ứng dụng AI gửi yêu cầu HTTP POST tới /api/v1/mcp
     (kèm tiêu đề Authorization: Bearer gl_pat_...)
  -> Bộ lọc bảo mật MCP (PersonalAccessTokenAuthenticationFilter)
     kiểm tra bản băm trong PostgreSQL, tìm đúng tài khoản (accountId),
     và ánh xạ `scopes` thành danh sách quyền (`GrantedAuthority`) trong `Authentication`
     (đảm bảo vẫn tương thích với `AuthenticatedAccountResolver`)
  -> Cổng MCP nhận tên công cụ `add_self_chat_note`
  -> `SelfChatMcpTools` kiểm tra quyền `chat:self:write`
     (nếu thiếu quyền thì trả lỗi `403` / lỗi MCP, không gọi tiếp xuống tầng nghiệp vụ)
  -> Lớp MCP gọi qua giao diện dịch vụ công khai của `com.go.go.chat`
     (tương ứng `DirectMessageService.openOrCreateDirectMessage(accountId, null)`)
     để lấy hoặc tạo phòng Self-Chat của chính tài khoản đó
  -> Lớp MCP gọi tiếp giao diện gửi tin công khai
     (tương ứng `ChatMessageService.sendMessage(roomId, accountId, sendMessageRequest)`)
     để lưu tin nhắn vào MongoDB và tự đẩy thông báo thời gian thực (WebSocket)
  -> Trả kết quả ngắn gọn (mã tin nhắn, số thứ tự `seq`, thời gian lưu) về cho AI
  -> AI báo lại cho người dùng là đã ghi chú xong
```

### Tách rõ vai trò từng lớp

- **Lớp bảo mật (`SecurityConfig` & `PersonalAccessTokenAuthenticationFilter`):** Chỉ làm nhiệm vụ đọc mã `gl_pat_...` trên đường dẫn `/api/v1/mcp/**`, đối chiếu bản băm trong PostgreSQL, ánh xạ cột `scopes` thành `GrantedAuthority` trong `Authentication` (giữ nguyên tương thích với `AuthenticatedAccountResolver`) và gắn danh tính người dùng vào phiên xử lý hiện tại. Không chạm vào luồng đăng nhập JWT sẵn có.
- **Lớp quản lý mã khóa (`PersonalAccessTokenController` & `PersonalAccessTokenService`):** Cho phép người dùng đang đăng nhập tạo mã khóa mới (chỉ hiển thị bản gốc đúng 1 lần khi tạo), xem danh sách mã đang hoạt động và thu hồi mã cũ.
- **Lớp công cụ MCP (`SelfChatMcpTools`):** Khai báo tên công cụ, mô tả rõ ràng để AI hiểu khi nào nên dùng, kiểm tra dữ liệu đầu vào và đối chiếu đúng quyền (`scope`) trước khi chạy (thiếu quyền thì trả `403` / lỗi MCP). Các dịch vụ chat hiện giữ nguyên trong `com.go.go.chat.service` (không tách vào thư mục `internal`); lớp MCP nằm ở `com.go.go.mcp` chỉ gọi qua cổng giao tiếp công khai nhỏ trong `com.go.go.chat.contract`.
- **Lớp chat có sẵn (`DirectMessageService`, `ChatMessageService`):** Giữ nguyên hoàn toàn — lo việc tạo phòng `Self-Chat`, cấp số thứ tự tăng dần trong phòng, chống lưu trùng khi gửi lại (`clientMessageId` — *mã tự sinh để nhận biết yêu cầu bị gửi lặp*) và phát sự kiện thời gian thực cho giao diện web.

---

## 4. Ánh Xạ Thẳng Vào Mã Nguồn Hiện Có

> **Lưu ý kiến trúc:** Các dịch vụ chat giữ nguyên trong `com.go.go.chat.service` (không tạo thư mục `internal`). Khi triển khai MCP ở gói `com.go.go.mcp`, lớp MCP gọi sang module `chat` thông qua cổng giao tiếp công khai nhỏ trong `com.go.go.chat.contract`.

| Khái niệm / Thao tác | Thành phần trong code dự án | Ý nghĩa thực tế |
| :--- | :--- | :--- |
| Mở hoặc tạo phòng `Self-Chat` | [src/main/java/com/go/go/chat/controller/DirectMessageController.java](../../../src/main/java/com/go/go/chat/controller/DirectMessageController.java#L63-L70) -> `DirectMessageService.openOrCreateDirectMessage(callerAccountId, null)` | Khi truyền `request = null`, hệ thống tự mở lại phòng `Self-Chat` đã có hoặc tạo mới nếu chưa tồn tại. |
| Gửi tin nhắn ghi chú | [src/main/java/com/go/go/chat/controller/ChatMessageController.java](../../../src/main/java/com/go/go/chat/controller/ChatMessageController.java#L62-L70) -> `ChatMessageService.sendMessage(roomId, callerAccountId, sendMessageRequest)` | Lưu nội dung ghi chú vào MongoDB với số thứ tự riêng của phòng và tự đồng bộ lên giao diện web. |
| Đọc lịch sử ghi chú gần đây | [src/main/java/com/go/go/chat/controller/ChatMessageController.java](../../../src/main/java/com/go/go/chat/controller/ChatMessageController.java#L77-L86) -> `ChatMessageService.getMessages(roomId, callerAccountId, beforeSeq, afterSeq, limit)` | Giúp AI đọc lại các ghi chú gần đây khi bạn hỏi *"Mình vừa ghi chú những gì?"*. |
| Tìm kiếm ghi chú theo từ khóa | [src/main/java/com/go/go/chat/controller/ChatMessageController.java](../../../src/main/java/com/go/go/chat/controller/ChatMessageController.java#L93-L104) -> `ChatMessageService.searchMessages(...)` | Giúp AI tìm nhanh ghi chú cũ theo chữ hoặc khoảng thời gian. |
| Cấu trúc dữ liệu gửi tin | [src/main/java/com/go/go/chat/dto/SendChatMessageRequest.java](../../../src/main/java/com/go/go/chat/dto/SendChatMessageRequest.java#L9-L20) | Dùng hàm khởi tạo 2 tham số `new SendChatMessageRequest(clientMessageId, content)` là đủ cho ghi chú văn bản. |
| Cấu hình chuỗi lọc bảo mật | [src/main/java/com/go/go/config/SecurityConfig.java](../../../src/main/java/com/go/go/config/SecurityConfig.java#L56-L84) | Nơi gắn thêm bộ lọc xác thực mã khóa cá nhân cho riêng nhánh đường dẫn `/api/v1/mcp/**`. |

---

## 5. Thiết Kế Bảng PostgreSQL Cho Mã Khóa Cá Nhân

Tại thời điểm viết tài liệu, bản chuyển đổi dữ liệu mới nhất là `V27__create_mfa_recovery_codes.sql`. Khi triển khai mã nguồn, sẽ thêm bản chuyển đổi tiếp theo (dự kiến `V28__create_personal_access_tokens.sql`, hoặc số lớn hơn nếu có nhánh khác gộp vào trước).

### Cấu trúc bảng `personal_access_tokens`

| Cột | Kiểu dữ liệu | Ý nghĩa |
| :--- | :--- | :--- |
| `id` | `UUID PRIMARY KEY` | Mã định danh duy nhất của bản ghi mã khóa. |
| `account_id` | `UUID NOT NULL` | Tài khoản sở hữu mã khóa (khóa ngoại trỏ sang bảng tài khoản). |
| `name` | `VARCHAR(100) NOT NULL` | Tên gợi nhớ do người dùng đặt (ví dụ: `Antigravity Máy Cá Nhân`). |
| `token_prefix` | `VARCHAR(16) NOT NULL` | Vài ký tự đầu để người dùng phân biệt các mã trong danh sách (ví dụ: `gl_pat_a1b2`). |
| `token_hash` | `VARCHAR(64) NOT NULL UNIQUE` | Bản băm `SHA-256` của mã khóa gốc; tuyệt đối không lưu mã gốc. |
| `scopes` | `VARCHAR(255) NOT NULL` | Danh sách quyền được phép (phiên bản 1 mặc định chỉ có `chat:self:write,chat:self:read`). |
| `expires_at` | `TIMESTAMPTZ` | Thời điểm hết hạn (có thể đặt 30/90 ngày hoặc để trống nếu muốn tự thu hồi tay). |
| `last_used_at` | `TIMESTAMPTZ` | Lần gần nhất mã khóa được AI gọi tới (chỉ nên cập nhật ở luồng riêng chạy ngầm, hoặc chỉ ghi lại khi lần trước cách tối thiểu **5 phút** để tránh ghi cơ sở dữ liệu liên tục khi AI gọi nhiều công cụ liền nhau). |
| `revoked_at` | `TIMESTAMPTZ` | Thời điểm người dùng thu hồi mã; nếu có giá trị thì mã lập tức mất hiệu lực. |
| `created_at` | `TIMESTAMPTZ NOT NULL` | Thời điểm tạo mã. |

### API quản lý mã khóa (dùng JWT đăng nhập web bình thường)

- `POST /api/v1/account/personal-access-tokens` — Tạo mã khóa mới (trả về mã gốc `plainToken` **duy nhất 1 lần**).
- `GET /api/v1/account/personal-access-tokens` — Xem danh sách mã đã tạo (chỉ hiện tên, `tokenPrefix`, quyền, hạn dùng, lần dùng cuối; **không** hiện mã gốc).
- `DELETE /api/v1/account/personal-access-tokens/{tokenId}` — Thu hồi ngay một mã khóa.

> **Lưu ý an toàn:** Không cho phép dùng `Personal Access Token` để gọi lại 3 đường dẫn quản lý mã khóa ở trên, nhằm tránh trường hợp một mã bị lộ lại tự sinh thêm mã mới.

---

## 6. Danh Sách Công Cụ MCP Theo Từng Phiên Bản

### Phiên bản 1 — Gọn đúng `Self-Chat` (ưu tiên làm trước)

| Tên công cụ | Đầu vào | Quyền cần có | Hỏi xác nhận trước khi chạy? | Mô tả |
| :--- | :--- | :--- | :--- | :--- |
| `add_self_chat_note` | `content` (bắt buộc, sau `trim()` dài `1..5.000` ký tự Unicode theo `D13`), `clientMessageId` (tùy chọn) | `chat:self:write` | **Không** (gửi thẳng) | Mở/tạo phòng `Self-Chat` của chính tài khoản đang xác thực rồi lưu ghi chú vào đó. Mô tả công cụ cần ghi rõ giới hạn `1..5.000` ký tự Unicode (`code points`) để AI tự biết cắt ngắn nếu ghi chú quá dài. |
| `list_self_chat_notes` | `limit` (mặc định 10, tối đa 50), `beforeSeq` (tùy chọn) | `chat:self:read` | **Không** | Đọc các ghi chú gần nhất trong phòng `Self-Chat` để AI xem lại hoặc tóm tắt. |
| `search_self_chat_notes` | `query` (bắt buộc), `limit` (mặc định 10, tối đa 30) | `chat:self:read` | **Không** | Tìm nhanh ghi chú cũ trong `Self-Chat` theo từ khóa. |

**Ví dụ đầu ra khi gọi `add_self_chat_note`:**

```json
{
  "roomId": "9f1c2d3e-...",
  "messageId": "4a5b6c7d-...",
  "seq": 42,
  "content": "Sáng mai kiểm tra lỗi gửi ảnh ở nhóm Backend",
  "createdAt": "2026-12-22T03:00:00Z"
}
```

### Phiên bản 2 — Mở rộng sang Nhóm Chat & Kênh Thông Báo (theo dự án)

> **Lưu ý kiến trúc (`D01`):** Trong Project Go, chỉ `DM` và `Self-Chat` mới có phạm vi toàn hệ thống. Còn `GROUP` và `CHANNEL` luôn tách biệt tuyệt đối theo từng dự án (`projectId != null`). Đồng thời, cấu trúc `chat_messages` hiện chưa có trạng thái bản nháp (`draft`), nên ở phiên bản 2 bài đăng thông báo sẽ được gửi thẳng sau khi người dùng xác nhận bản xem trước với AI.

| Tên công cụ | Quyền cần có | Hỏi xác nhận trước khi chạy? | Mục đích |
| :--- | :--- | :--- | :--- |
| `list_chat_groups` | `chat:group:read` | Không | Lấy danh sách nhóm chat (`projectId != null`) mà tài khoản đang tham gia để AI tìm đúng nhóm. |
| `send_group_message` | `chat:group:write` | **Có** (bắt buộc hiện bản nháp) | Gửi báo lỗi hoặc tin nhắn vào nhóm chat thuộc dự án (`projectId != null`). |
| `list_chat_channels` | `chat:channel:read` | Không | Lấy danh sách kênh thông báo (`projectId != null`) mà tài khoản có quyền đăng bài. |
| `create_channel_post` | `chat:channel:write` | **Có** (bắt buộc hiện bản nháp) | Đăng thông báo lên kênh của dự án (`projectId != null`). |

> **Quy tắc bắt buộc ở phiên bản 2:** Trước khi gọi `send_group_message` hoặc `create_channel_post`, mô tả công cụ và lớp dịch vụ sẽ yêu cầu cờ xác nhận rõ ràng (`confirmed: true`) sau khi AI đã trình bày tên nhóm/kênh và nội dung bản nháp cho người dùng đồng ý.

---

## 7. Cấu Hình Kết Nối Từ Ứng Dụng AI

Khi mã nguồn phiên bản 1 hoàn tất và backend đang chạy ở `http://localhost:8080`, người dùng chỉ cần khai báo đường dẫn MCP và mã khóa cá nhân trong cấu hình trình khách AI:

```json
{
  "mcpServers": {
    "project-go": {
      "url": "http://localhost:8080/api/v1/mcp",
      "headers": {
        "Authorization": "Bearer gl_pat_YOUR_TOKEN_HERE"
      }
    }
  }
}
```

---

## 8. Những Điểm Cần Kiểm Tra Kỹ Khi Triển Khai

1. **Chống gửi trùng khi mạng chập chờn:** Nếu AI không truyền `clientMessageId`, dịch vụ MCP tự sinh một mã mới; nếu AI gửi lại đúng mã cũ thì `ChatMessageService.sendMessage(...)` tự trả về tin nhắn đã lưu chứ không tạo thành 2 ghi chú giống nhau.
2. **Bảo vệ lộ dữ liệu nhạy cảm:** Tuyệt đối không ghi nguyên văn mã khóa `Authorization: Bearer gl_pat_...` vào nhật ký hệ thống (log).
3. **Phân biệt rõ mã khóa và mã đăng nhập:** Bộ lọc mã khóa chỉ xử lý chuỗi bắt đầu bằng `gl_pat_` trên đường dẫn `/api/v1/mcp/**`; mọi đường dẫn khác giữ nguyên cơ chế xác thực JWT cũ.
4. **Kiểm tra tài khoản bị khóa & giới hạn ghi `last_used_at`:** Nếu tài khoản đã bị vô hiệu hóa hoặc mã khóa đã có `revoked_at` / quá hạn `expires_at`, trả về lỗi `401` ngay tại bộ lọc bảo mật. Khi cập nhật `last_used_at`, nên chạy ngầm ở luồng riêng hoặc chỉ ghi xuống PostgreSQL khi lần cập nhật trước cách tối thiểu **5 phút** để không làm chậm khi AI gọi liên tiếp nhiều công cụ.
5. **Tương thích thư viện Spring Boot `4.1.1`:** Trước khi viết code, cần kiểm tra phiên bản thư viện MCP tương thích với Spring Boot `4.1.1` (ưu tiên `Spring AI MCP Server` nếu đã hỗ trợ ổn định Spring Boot 4, hoặc thư viện `io.modelcontextprotocol.sdk` chính thức dùng trực tiếp với `Servlet` của Spring).
6. **Kiểm thử tự động:** Viết đủ bài kiểm tra đơn vị cho lớp mã khóa (tạo, băm, hết hạn, thu hồi, thiếu quyền trả `403`) và bài kiểm tra luồng gọi công cụ `add_self_chat_note` (gửi mới, gửi trùng `clientMessageId`, vượt quá `5.000` ký tự Unicode, sai mã khóa trả về `401`).

---

## 9. Đọc Thử Một Dòng Code Thật Thành Câu Tiếng Việt

Trong [src/main/java/com/go/go/chat/controller/DirectMessageController.java](../../../src/main/java/com/go/go/chat/controller/DirectMessageController.java#L66-L67):

```java
UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
OpenDirectMessageResult result = directMessageService.openOrCreateDirectMessage(callerAccountId, request);
```

Có thể đọc thành câu đời thường là: *"Hãy lấy đúng mã tài khoản của người đang cầm thẻ ra vào hợp lệ, rồi bảo dịch vụ nhắn tin mở lại phòng Self-Chat của chính người đó (hoặc tạo mới nếu trước giờ chưa có)."*

---

## Tóm Lại 1 Câu Để Nhớ

**MCP của Project Go là một cửa sổ riêng `/api/v1/mcp` ngay trong `growth-lab-be`, dùng mã khóa cá nhân có thể thu hồi để cho AI tự gọi lại đúng các hàm chat có sẵn — làm gọn `Self-Chat` ở phiên bản 1 rồi mới mở rộng sang nhóm chat và kênh thông báo có bước xác nhận ở phiên bản 2.**
