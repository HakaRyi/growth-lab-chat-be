# Danh Sách Công Việc Giai Đoạn 1 — MCP Server (`Self-Chat`)

> **Nhánh tài liệu:** `Khang/mcp-server-docs`  
> **Khi bắt đầu viết mã nguồn:** Tạo nhánh mới kèm mã công việc theo quy ước `<accountName>/<ticketId>-<kebab-description>`.  
> **Tài liệu thiết kế gốc:** [mcp-server-spec.md](./mcp-server-spec.md)  
> **Phạm vi giai đoạn 1:** Hoàn thiện trọn vẹn luồng từ **ứng dụng AI -> cổng `/api/v1/mcp` -> mã khóa cá nhân -> phòng `Self-Chat` -> đồng bộ thời gian thực lên giao diện web**. Chưa làm nhóm chat và kênh thông báo (để sang giai đoạn 2).

---

## Tổng Quan Thứ Tự Thực Hiện

```text
Task 1: Kiểm chứng thư viện MCP trên Spring Boot 4.1.1
  -> Task 2: Tạo bảng PostgreSQL lưu mã khóa cá nhân (Flyway V28)
  -> Task 3: API tạo, xem danh sách và thu hồi mã khóa cá nhân (JWT)
  -> Task 4: Bộ lọc xác thực mã khóa cho riêng đường dẫn /api/v1/mcp/**
  -> Task 5: Cổng giao tiếp công khai Self-Chat trong com.go.go.chat.contract
  -> Task 6: Dựng cổng MCP Streamable HTTP và 3 công cụ Self-Chat (com.go.go.mcp)
  -> Task 7: Kiểm thử tự động toàn luồng và hướng dẫn cấu hình cho ứng dụng AI
```

### Quy ước đặt gói mã nguồn đã chốt

- **Không tạo thư mục `internal` trong `chat`:** Giữ nguyên các dịch vụ `DirectMessageService` và `ChatMessageService` ngay tại `src/main/java/com/go/go/chat/service/`.
- **Mã khóa cá nhân:** Đặt trong `com.go.go.auth` (cùng nhóm với đăng nhập, làm mới thẻ, xác thực hai lớp).
- **Cổng giao tiếp cho MCP:** Đặt giao diện công khai nhỏ trong `com.go.go.chat.contract` để bọc các thao tác `Self-Chat` đang có sẵn trong `com.go.go.chat.service`.
- **Cổng MCP & các công cụ AI:** Đặt trong gói riêng `com.go.go.mcp`, chỉ gọi sang `com.go.go.chat.contract` (không gọi thẳng vào các lớp xử lý chi tiết trong `com.go.go.chat.service`).

---

## Task 1 — Kiểm Chứng Thư Viện MCP Tương Thích Với Spring Boot `4.1.1`

- **Mục tiêu:** Chốt chắc chắn thư viện MCP nào chạy ổn định trên Java 21 và Spring Boot `4.1.1` của `growth-lab-be`, tránh tình trạng viết xong mới gặp lỗi xung đột thư viện.
- **Đầu vào (`Input Event`):**
  - *Yêu cầu kích hoạt:* Bắt đầu giai đoạn 1, đối chiếu phiên bản hiện tại trong [pom.xml](../../../pom.xml).
  - *Ngữ cảnh hệ thống:* Dự án dùng Spring Boot `4.1.1`, Java 21, Spring Security 7, chạy qua Servlet.
- **Đầu ra (`Output Event`):**
  - *Kết quả kỹ thuật:* Chốt 1 lựa chọn duy nhất (ưu tiên `Spring AI MCP Server` nếu đã hỗ trợ ổn định Spring Boot 4; nếu chưa ổn định thì dùng bộ thư viện chính thức `io.modelcontextprotocol.sdk` gắn trực tiếp với Servlet).
  - *Tài liệu/Môi trường:* Cập nhật `pom.xml` với phiên bản đã chọn và ghi ngắn gọn lý do chọn vào phần ghi chú trong PR.
- **Công việc cần làm:**
  1. Kiểm tra phiên bản `Spring AI` và `io.modelcontextprotocol.sdk` mới nhất trên kho Maven.
  2. Chạy thử một cổng `/api/v1/mcp` tối thiểu trả về danh sách 1 công cụ mẫu trên máy cá nhân.
  3. Xác nhận ứng dụng vẫn khởi động sạch, không làm hỏng các bộ kiểm thử cũ (`.\mvnw.cmd test`).
- **Cách kiểm tra hoàn thành:**
  - `.\mvnw.cmd test` xanh toàn bộ.
  - Gửi lệnh `initialize` hoặc `tools/list` thử nghiệm tới `/api/v1/mcp` nhận về phản hồi hợp lệ theo chuẩn `Streamable HTTP`.

---

## Task 2 — Tạo Bảng PostgreSQL `personal_access_tokens`

- **Mục tiêu:** Chuẩn bị nơi lưu trữ **bản băm (`SHA-256`)** của mã khóa cá nhân (*thẻ ra vào riêng cho từng tài khoản khi AI gọi vào ứng dụng*), hỗ trợ phân quyền (`scopes`), hạn dùng (`expires_at`), thời điểm thu hồi (`revoked_at`) và lần dùng gần nhất (`last_used_at`).
- **Đầu vào (`Input Event`):**
  - *Yêu cầu kích hoạt:* Khởi động ứng dụng Spring Boot có bật `Flyway` (bản mới nhất hiện tại là `V27__create_mfa_recovery_codes.sql`).
- **Đầu ra (`Output Event`):**
  - *Sự kiện cơ sở dữ liệu:* Bảng `personal_access_tokens` và các chỉ mục tra cứu được tạo tự động trong PostgreSQL (dự kiến bản `V28__create_personal_access_tokens.sql`, hoặc số lớn hơn nếu nhánh `develop` đã thêm bản mới trước đó).
  - *Mã nguồn Java:* Có lớp ánh xạ bảng dữ liệu (`PersonalAccessTokenEntity`) và lớp truy vấn (`PersonalAccessTokenRepository`) trong `com.go.go.auth`.
- **Công việc cần làm:**
  1. Viết file migration Flyway gồm các cột: `id`, `account_id`, `name`, `token_prefix`, `token_hash` (duy nhất), `scopes`, `expires_at`, `last_used_at`, `revoked_at`, `created_at`.
  2. Đánh chỉ mục cho `account_id` (lấy danh sách mã của một người) và `token_hash` (tra cứu nhanh khi AI gọi tới).
  3. Tạo lớp thực thể và lớp truy vấn Spring Data JPA tương ứng, tuyệt đối không có cột lưu mã gốc dạng chữ rõ.
- **Cách kiểm tra hoàn thành:**
  - Chạy migration trên PostgreSQL sạch qua Testcontainers hoặc `.\mvnw.cmd spring-boot:test-run` thành công, không lỗi khóa ngoại hay ràng buộc duy nhất.

---

## Task 3 — API Tạo, Xem Và Thu Hồi Mã Khóa Cá Nhân

- **Mục tiêu:** Cho phép người dùng **đang đăng nhập web bình thường (JWT)** tự tạo mã khóa cho ứng dụng AI của mình, xem danh sách mã đang có và thu hồi ngay bất kỳ mã nào nghi bị lộ.
- **Đầu vào (`Input Event`):**
  - `POST /api/v1/account/personal-access-tokens` kèm tiêu đề JWT hợp lệ và thân yêu cầu (`name`, `scopes` mặc định `chat:self:read,chat:self:write`, `expiresInDays` tùy chọn).
  - `GET /api/v1/account/personal-access-tokens` kèm tiêu đề JWT hợp lệ.
  - `DELETE /api/v1/account/personal-access-tokens/{tokenId}` kèm tiêu đề JWT hợp lệ.
- **Đầu ra (`Output Event`):**
  - *Phản hồi HTTP `201` (tạo mới):* Trả thông tin mã (`id`, `name`, `tokenPrefix`, `scopes`, `expiresAt`, `createdAt`) và **mã gốc `plainToken` dạng `gl_pat_...` duy nhất 1 lần**.
  - *Phản hồi HTTP `200` (xem danh sách):* Trả danh sách mã của chính tài khoản đó (chỉ có `tokenPrefix`, **không bao giờ** trả `tokenHash` hay mã gốc).
  - *Phản hồi HTTP `200` / `204` (thu hồi):* Cập nhật `revoked_at = thời điểm hiện tại` trong PostgreSQL.
  - *Sự kiện bảo mật:* Nếu người dùng cầm `Personal Access Token` cố gọi lại 3 đường dẫn quản lý này thì trả về `403`, ngăn trường hợp 1 mã bị lộ tự đẻ thêm mã mới.
- **Công việc cần làm:**
  1. Viết `PersonalAccessTokenService` sinh mã ngẫu nhiên an toàn có tiền tố `gl_pat_`, băm `SHA-256` trước khi lưu.
  2. Viết `PersonalAccessTokenController` dùng `AuthenticatedAccountResolver` để lấy đúng tài khoản đang đăng nhập.
  3. Kiểm tra quyền sở hữu khi thu hồi: không cho tài khoản A thu hồi mã của tài khoản B.
  4. Không ghi giá trị `plainToken` hoặc `Authorization` vào nhật ký hệ thống (log).
- **Cách kiểm tra hoàn thành:**
  - Có bài kiểm thử đơn vị và kiểm thử đường dẫn API cho: tạo mới, xem danh sách không lộ mã gốc, thu hồi thành công, chặn thu hồi chéo tài khoản và chặn dùng chính `gl_pat_...` để quản lý mã.

---

## Task 4 — Bộ Lọc Xác Thực `PersonalAccessTokenAuthenticationFilter`

- **Mục tiêu:** Nhận diện và xác thực mọi yêu cầu AI gửi vào đường dẫn `/api/v1/mcp/**` bằng mã `gl_pat_...`, chuyển `scopes` thành quyền trong Spring Security mà **không làm ảnh hưởng** luồng đăng nhập JWT hiện có của toàn hệ thống.
- **Đầu vào (`Input Event`):**
  - *Yêu cầu HTTP:* Bất kỳ yêu cầu nào đi tới `/api/v1/mcp/**` có tiêu đề `Authorization: Bearer gl_pat_...`.
- **Đầu ra (`Output Event`):**
  - *Khi mã hợp lệ:* Gắn đối tượng `Authentication` chứa đúng `accountId` (tương thích với `AuthenticatedAccountResolver`) và danh sách quyền `GrantedAuthority` tương ứng với cột `scopes` (ví dụ `SCOPE_chat:self:read`, `SCOPE_chat:self:write`).
  - *Cập nhật phụ:* Ghi nhận `last_used_at` chạy ngầm ở luồng riêng hoặc chỉ ghi xuống PostgreSQL khi lần cập nhật trước cách tối thiểu **5 phút** để tránh nghẽn khi AI gọi liên tiếp nhiều công cụ.
  - *Khi mã sai / hết hạn / đã thu hồi / tài khoản bị khóa:* Trả ngay HTTP `401` (`Authentication is required`) và không cho đi tiếp vào cổng MCP.
- **Công việc cần làm:**
  1. Tạo `PersonalAccessTokenAuthenticationFilter` chỉ áp dụng cho đường dẫn `/api/v1/mcp/**` và chỉ xử lý chuỗi mã bắt đầu bằng `gl_pat_`.
  2. Gắn bộ lọc vào [SecurityConfig.java](../../../src/main/java/com/go/go/config/SecurityConfig.java#L56-L84).
  3. Đảm bảo `last_used_at` không chạy đồng bộ trên từng yêu cầu sát nhau.
  4. Không ghi nguyên văn tiêu đề `Authorization` vào log lỗi.
- **Cách kiểm tra hoàn thành:**
  - Thử với đủ 5 tình huống: mã đúng, mã sai, mã quá hạn `expires_at`, mã đã bị thu hồi `revoked_at`, tài khoản đã bị vô hiệu hóa — và xác nhận các API JWT cũ vẫn hoạt động bình thường.

---

## Task 5 — Cổng Giao Tiếp Công Khai `Self-Chat` Trong `com.go.go.chat.contract`

- **Mục tiêu:** Tạo một giao diện nhỏ, rõ ràng tại `com.go.go.chat.contract` (ví dụ `SelfChatGateway`) để bọc lại các hàm sẵn có của [DirectMessageService.java](../../../src/main/java/com/go/go/chat/service/DirectMessageService.java) và [ChatMessageService.java](../../../src/main/java/com/go/go/chat/service/ChatMessageService.java). Nhờ đó gói `com.go.go.mcp` không phải phụ thuộc sâu vào toàn bộ các dịch vụ nội bộ trong `com.go.go.chat.service`.
- **Đầu vào (`Input Event`):**
  - *Lệnh từ `com.go.go.mcp`:*
    - `addNote(accountId, content, clientMessageId)`
    - `listNotes(accountId, beforeSeq, limit)`
    - `searchNotes(accountId, query, limit)`
- **Đầu ra (`Output Event`):**
  - *Kết quả trả về cho `com.go.go.mcp`:* Thông tin gọn gồm `roomId`, `messageId`, `seq` (số thứ tự tăng dần trong phòng), `content`, `createdAt`.
  - *Sự kiện hệ thống phát sinh khi `addNote` tạo tin mới:*
    - MongoDB lưu thêm 1 bản ghi trong `chat_messages` (hoặc trả lại bản cũ nếu trùng `clientMessageId` — *tránh tạo 2 ghi chú giống nhau khi mạng chập chờn*).
    - Tầng `ChatMessageService` tự phát sự kiện thời gian thực `MESSAGE_CREATED` qua WebSocket để giao diện web `growth-lab-fe` hiện ghi chú ngay lập tức.
- **Công việc cần làm:**
  1. Khai báo giao diện công khai `SelfChatGateway` trong `com.go.go.chat.contract` (giữ nguyên các lớp cũ trong `com.go.go.chat.service`, không di chuyển vào `internal`).
  2. Viết lớp triển khai trong `com.go.go.chat.service` gọi `directMessageService.openOrCreateDirectMessage(accountId, null)` rồi gọi `chatMessageService.sendMessage(...)` / `getMessages(...)` / `searchMessages(...)`.
  3. Kiểm tra lại giới hạn nội dung sau `trim()` là `1..5.000` ký tự Unicode (`code points`) theo quyết định `D13`.
- **Cách kiểm tra hoàn thành:**
  - Bài kiểm thử đơn vị xác nhận `addNote` tạo đúng phòng `Self-Chat`, gửi lại cùng `clientMessageId` không tạo tin trùng, và từ chối nội dung rỗng hoặc vượt `5.000` ký tự Unicode.

---

## Task 6 — Dựng Cổng `/api/v1/mcp` Và 3 Công Cụ `Self-Chat`

- **Mục tiêu:** Mở chính thức cửa giao tiếp MCP theo chuẩn `Streamable HTTP` tại `/api/v1/mcp` và đăng ký 3 công cụ cho trợ lý AI tự gọi: thêm ghi chú, xem ghi chú gần đây, và tìm ghi chú theo từ khóa.
- **Đầu vào (`Input Event`):**
  - *Yêu cầu MCP qua HTTP:* `POST /api/v1/mcp` từ ứng dụng AI (đã đi qua Task 4 nên có `accountId` và `scopes`), gọi 1 trong 3 công cụ:
    1. `add_self_chat_note` (`content` bắt buộc, `clientMessageId` tùy chọn) — cần quyền `chat:self:write`.
    2. `list_self_chat_notes` (`limit` mặc định 10, tối đa 50; `beforeSeq` tùy chọn) — cần quyền `chat:self:read`.
    3. `search_self_chat_notes` (`query` bắt buộc; `limit` mặc định 10, tối đa 30) — cần quyền `chat:self:read`.
- **Đầu ra (`Output Event`):**
  - *Kết quả MCP trả về cho AI:*
    - `add_self_chat_note`: `{ "roomId", "messageId", "seq", "content", "createdAt" }`.
    - `list_self_chat_notes` / `search_self_chat_notes`: danh sách ghi chú gọn kèm `seq` để AI dễ đọc tiếp hoặc tóm tắt.
  - *Sự kiện lỗi:* Thiếu quyền (`scope`) -> trả lỗi `403` / lỗi MCP rõ nghĩa; nội dung vượt `5.000` ký tự Unicode -> trả lỗi hướng dẫn ngắn gọn để AI tự rút gọn rồi gửi lại.
  - *Sự kiện thời gian thực đi kèm:* Khi `add_self_chat_note` lưu thành công, sự kiện `MESSAGE_CREATED` được phát tới giao diện web của đúng tài khoản đó.
- **Công việc cần làm:**
  1. Tạo lớp `SelfChatMcpTools` trong `com.go.go.mcp` chỉ gọi qua `SelfChatGateway`.
  2. Viết mô tả công cụ rõ ràng bằng ngôn ngữ dễ hiểu để AI chọn đúng công cụ và biết giới hạn `1..5.000` ký tự Unicode của `add_self_chat_note`.
  3. Kiểm tra `GrantedAuthority` tương ứng với `scope` trước khi gọi sang tầng `SelfChatGateway`.
  4. Tự sinh `clientMessageId` mới nếu ứng dụng AI không truyền vào.
- **Cách kiểm tra hoàn thành:**
  - Gọi trực tiếp `/api/v1/mcp` bằng mã khóa thật: xem thấy đúng 3 công cụ, gọi `add_self_chat_note` xong mở web thấy ghi chú hiện lên ngay, gọi `list_self_chat_notes` và `search_self_chat_notes` trả về đúng ghi chú đó.

---

## Task 7 — Kiểm Thử Tự Động & Hướng Dẫn Kết Nối Từ Ứng Dụng AI

- **Mục tiêu:** Đảm bảo toàn bộ giai đoạn 1 được khóa chặt bằng bài kiểm thử tự động và bất kỳ thành viên nào trong nhóm cũng có thể nối AI với máy của mình trong vòng 2 phút.
- **Đầu vào (`Input Event`):**
  - *Kích hoạt kiểm thử:* Chạy `.\mvnw.cmd test` (và bộ kiểm thử tích hợp `*IT.java` nếu có Testcontainers đang bật Docker).
  - *Kích hoạt dùng thực tế:* Thành viên tạo mã khóa `gl_pat_...` rồi cấu hình vào ứng dụng AI (Antigravity, Cursor, Claude Desktop).
- **Đầu ra (`Output Event`):**
  - *Báo cáo kiểm thử:* Bộ kiểm thử đơn vị và tích hợp đều xanh cho toàn bộ luồng mã khóa + `Self-Chat` MCP.
  - *Tài liệu vận hành:* Bổ sung đoạn hướng dẫn ngắn (chỉ gồm các bước tạo mã, dán file cấu hình JSON mẫu và thử câu lệnh *"Ghi chú giúp mình: ..."*) để thành viên làm theo ngay.
- **Công việc cần làm:**
  1. Bổ sung bài kiểm thử cho: thiếu quyền trả `403`, mã khóa hết hạn/thu hồi trả `401`, gửi lặp `clientMessageId` không tạo tin trùng, vượt `5.000` ký tự Unicode bị từ chối.
  2. Kiểm tra chéo trên giao diện web `growth-lab-fe`: nhắn 1 ghi chú qua AI và xác nhận tin nhắn xuất hiện ngay trong phòng `Self-Chat`.
  3. Viết mục hướng dẫn nối ứng dụng AI ngắn gọn (cập nhật vào [mcp-server-spec.md](./mcp-server-spec.md) hoặc file hướng dẫn dùng nhanh).
- **Cách kiểm tra hoàn thành:**
  - Bộ kiểm thử liên quan chạy xanh, và luồng dùng thật từ khung chat AI -> ghi chú hiện trên web Project Go chạy trơn tru từ đầu tới cuối.

---

## Tóm Lại 1 Câu Để Nhớ

**Giai đoạn 1 gồm 7 task nối tiếp nhau: chốt thư viện -> tạo bảng & API mã khóa cá nhân -> chặn lọc bảo mật `/api/v1/mcp/**` -> mở cổng `SelfChatGateway` -> bật 3 công cụ `Self-Chat` -> kiểm thử & nối thẳng vào ứng dụng AI.**
