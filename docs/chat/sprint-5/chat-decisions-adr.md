# Kiến Trúc & Bảng Chốt Quyết Định Module Chat (ADR)

> **Tác giả**: Gia (TV3) · **Cập nhật sau họp nhóm**: Gia, Khang, Luân  
> **Trạng thái**: Đã chốt **Phiên 1 (`D01–D16`)** (bỏ `D05`, chốt `D06`, `D15`, `D16`) và **Phiên 2 (`D17–D24`)** (AWS S3 Presigned + nén ảnh client, Pin, Mention, Code block, Mute, Channel Search/Unread, In-App Notification, MongoDB TTL/Backup; giữ WS 1 instance, bỏ qua `VIEWER`). Xem chi tiết hợp đồng Phiên 2 tại [chat-phase2-spec.md](./chat-phase2-spec.md).

---

## 1. Bảng Chốt Quyết Định Kiến Trúc & Nghiệp Vụ (`D01–D14`)

| Mã | Chủ đề | Chốt cuối | Chi tiết quyết định & lý do |
|---|---|---|---|
| **D01** | Phạm vi DM, Group & Channel | **Khác (Hybrid + Default & Global)** | **DM 1–1 & Self-Chat** toàn hệ thống Go (`projectId = null`). **Group Chat** hỗ trợ: (a) **1 Group mặc định của Project** (`isDefault = true`, tự đồng bộ member Project), (b) **Project Group** (`projectId != null`), và (c) **Global/Standalone Group** (`projectId = null`). **Channel** hỗ trợ tương tự: Default Project Channel, Project Channel (`/api/v1/projects/{projectId}/chat-channels`) và Global Channel (`/api/v1/chat/channels`). |
| **D02** | Quản trị thành viên Group | **Khác (`>= 3` thành viên)** | **Tạo Group (`GOP-18`)**: bắt buộc `>= 3` thành viên `ACTIVE` (gồm người tạo, không cho Group 2 người để tránh xung đột với DM 1:1), cho phép trùng danh sách thành viên, chống retry trùng bằng `Idempotency-Key`. **Thêm member**: mọi thành viên active đều thêm được, có `requireApproval` (`MEMBER_JOIN_REQUESTED` gửi tới Admin qua `/user/queue/chat.notifications`). **Xóa/Rời/Lưu trữ Group (`GOP-21`)**: Admin duy nhất phải `transfer admin` trước khi rời (`400 ADMIN_TRANSFER_REQUIRED`); **không cho xóa hoặc rời Group thường nếu làm số thành viên `ACTIVE` còn `< 3`** (`409 RESOURCE_CONFLICT`), thay vào đó Group `ADMIN` lưu trữ nhóm qua `POST .../archive` (trừ Default Group); riêng Default Group tự chuyển `SUSPENDED_MIN_MEMBERS` khi `< 3` người. |
| **D03** | Lịch sử khi mới vào / Re-join | **B (`+ visibleFromSeq`)** | Thành viên vào lần đầu (`visibleFromSeq = null`) xem **toàn bộ lịch sử** tin nhắn của phòng. Riêng với Group: thành viên từng bị xóa (`REMOVED`) nếu được thêm/duyệt lại (`GOP-22`) sẽ lưu `visibleFromSeq = room.lastSeq` để chỉ xem nội dung từ lần tham gia lại. |
| **D04** | Quyền trong Channel | **A (mở rộng Project + Global)** | **1) Project Channel (`projectId != null`)**: quyền lấy theo `ProjectRole` — `OWNER` tạo Channel, lưu trữ/khôi phục, xóa member và xóa bài người khác; `OWNER`, `ADMIN` & `MEMBER` (đang là member Channel) thêm member cùng Project và đăng/sửa/xóa bài của mình/react/chia sẻ (`VIEWER` chỉ xem, chưa dùng ở v1).<br>**2) Global Channel (`projectId = null`)**: quyền lấy theo `roomRole` trong `chat_room_members` — người tạo là `ADMIN`; `ADMIN` xóa member, lưu trữ/khôi phục và xóa bài người khác; `ADMIN` & `MEMBER` thêm tài khoản enabled bất kỳ trên Go và đăng/sửa/xóa bài của mình/react/chia sẻ. |
| **D05** | Tạo Channel từ Group | **Bỏ** | Không có tính năng tạo Channel từ Group (kể cả Group trong Project lẫn Group ngoài Project). Bỏ trường `sourceGroupId` và index `uq_chat_rooms_channel_source_group`. Mã `F05` dùng cho Bài đăng, React & Chia sẻ (`D15`, `D16`). |
| **D06** | Lưu trữ Channel | **B (đã chốt)** | **Project Channel**: chỉ Project `OWNER` (đang là member Channel) được lưu trữ và khôi phục (chỉ khi Project chưa archive → `409 PROJECT_ARCHIVED`); **Channel mặc định của Project (`isDefault = true`) không được archive độc lập** (`409 RESOURCE_CONFLICT`). **Global Channel**: chỉ `roomRole = ADMIN` được lưu trữ và khôi phục. Channel đã lưu trữ ẩn khỏi danh sách mặc định, xem lại qua `?archived=true`, khóa mọi thao tác ghi (`409 CHANNEL_ARCHIVED`). Gọi lặp trả `200 OK` trạng thái hiện tại, không phát event lần 2. Lưu trữ phát `CHANNEL_ARCHIVED`, khôi phục phát `CHANNEL_UNARCHIVED`. |
| **D07** | Thông báo tin mới | **A (+ Badge)** | Realtime khi online qua WebSocket, offline xem lại lịch sử qua REST; bổ sung **Badge đếm số tin chưa đọc trên từng phòng** (`lastReadSeq`). Chưa làm push/thông báo ngoài màn chat ở v1. |
| **D08** | Kiến trúc & nơi lưu trữ | **A** | Phát triển module `com.go.go.chat` theo **Modular Monolith** trong Spring Boot; dùng **MongoDB riêng** lưu phòng, thành viên phòng và tin nhắn; **PostgreSQL** tiếp tục giữ `accounts`, `projects`, `project_memberships`. |
| **D09** | Phân vai REST & WebSocket | **A** | Mọi thao tác tạo/sửa/thu hồi/đọc tin nhắn đi qua **REST API** (tận dụng JWT filter, validation, mã lỗi chuẩn); **WebSocket** chỉ dùng để đẩy sự kiện realtime về client. |
| **D10** | Mất kết nối & tải bù | **A** | Cấp thứ tự `seq` tăng đơn điệu, nguyên tử theo từng phòng (`chat_room_counters` + `$inc`); reconnect tải bù nhiều trang qua cursor `afterSeq`. |
| **D11** | Timeout / lỗi ghi | **A** | Client sinh `clientMessageId` (UUID) và giữ nguyên khi retry; unique index `(roomId, clientMessageId)` bảo đảm chỉ lưu 1 tin. Nếu lưu DB thành công nhưng phát WS lỗi, client đồng bộ lại qua REST. |
| **D12** | Thu hồi quyền đang xem | **A** | Khi user bị xóa khỏi Group/Channel hoặc bị loại khỏi Project, backend **ngừng phát sự kiện WS ngay lập tức**, hủy subscription và đẩy event `ACCESS_REVOKED`. Mọi request gửi tin trùng thời điểm mất quyền bị REST chặn `403`/`404`. |
| **D13** | Giới hạn & lưu trữ | **A** | V1 chỉ hỗ trợ **Text + Emoji Unicode** (Ảnh/File đẩy v2); tối đa **5.000 ký tự**, `pageSize` mặc định **20** / tối đa **50**; giữ tin **1 năm** (chưa bật TTL tự xóa ở v1). **Backup/Restore MongoDB: `[TBD — tính sau]`**. |
| **D14** | Triển khai realtime | **A** | Chạy **1 instance backend Spring Boot** cho v1, tải mục tiêu **50–200 kết nối WS đồng thời**; bắt buộc log & đo 3 chỉ số: lỗi ghi MongoDB, lỗi phát WebSocket, tần suất reconnect. |
| **D15** | Channel là bảng tin bài đăng | **Chốt (cập nhật Default + Global)** | Channel giống Microsoft Teams: là **blog/bảng tin**, **không dùng để nhắn tin**. Hỗ trợ: (a) **1 Channel mặc định của Project** (`isDefault = true`, tự sinh khi tạo Project và tự đồng bộ toàn bộ thành viên `ACTIVE` của Project), (b) **Project Channel** (`/api/v1/projects/{projectId}/chat-channels`), và (c) **Global Channel không thuộc Project** (`projectId = null`, `/api/v1/chat/channels`). Riêng tư (chỉ member thấy, ngoài phòng `404`). Tên Channel **không trùng trong cùng Project** (kể cả đã lưu trữ; không ép unique tên toàn cục giữa các Global Channel). Bài lưu ở `chat_channel_posts`; `chat_messages` chỉ còn cho DM/Group. Danh sách bài mới nhất lên đầu, phân trang cursor (`20`/tối đa `50`). Tác giả sửa bài; tác giả hoặc `OWNER`/`ADMIN` xóa mềm. V1 không bình luận, không ghim, không badge chưa đọc. |
| **D16** | React & Chia sẻ bài | **Chốt (cập nhật Share Scope)** | **React**: 6 loại cố định (`LIKE`, `HEART`, `LAUGH`, `WOW`, `SAD`, `ANGRY`), mỗi người 1 react/bài (chọn loại khác thì thay, bấm lại thì gỡ); dữ liệu riêng `chat_channel_post_reactions`, **tách hẳn** với react tin nhắn của Khang. **Chia sẻ**: chỉ lưu tham chiếu `sharedPostId` (không copy nội dung), kèm lời nhắn tùy chọn. **Quy tắc phạm vi chia sẻ**: bài từ **Project Channel** (`projectId != null`) chỉ được chia sẻ sang **Channel hoặc Group cùng `projectId`** (chặn chia sẻ ra Global/DM/Project khác với `400 VALIDATION_FAILED`); bài từ **Global Channel** (`projectId = null`) chia sẻ tự do sang bất kỳ phòng nào người chia sẻ là member `ACTIVE`. Người có quyền vào Channel gốc thấy mini-post preview kèm `projectId`, `authorAvatarUrl`, `postCategory`, `createdAt`; người khác thấy "Bài viết không khả dụng"; bài gốc đã xóa thì mọi người thấy "Bài viết đã bị thu hồi". Không chia sẻ từ hoặc vào phòng đã lưu trữ. Gia làm API chia sẻ; đích Group/DM gọi hàm public của Khang. Thêm 4 event `POST_CREATED`, `POST_UPDATED`, `POST_DELETED`, `POST_REACTION_CHANGED`. |

### 1.2. Bảng Chốt Quyết Định Phiên 2 (`D17–D24`, chi tiết tại [chat-phase2-spec.md](./chat-phase2-spec.md))

| Mã | Chủ đề | Chốt cuối | Chi tiết quyết định & lý do |
|---|---|---|---|
| **D17** | Hạ tầng Media (AWS S3) | **AWS SDK v2 + Private Bucket + Presigned URL** | Dùng `software.amazon.awssdk:s3` với biến env `GO_AWS_S3_*` (hỗ trợ `GO_AWS_S3_ENDPOINT` tùy chọn cho LocalStack `*IT`; unit test `*Test` mock `ChatMediaStorage`). FE upload thẳng bằng Presigned PUT (`300s`), xem/tải bằng Presigned GET (`900s`). |
| **D17b** | Phạm vi, nén ảnh & vòng đời S3 | **DM + Group + Channel Post** | Client nén `JPG/PNG/WEBP >= 200KB` qua Canvas API thành `WebP` (`0.82`, max cạnh `1920px`); giữ nguyên `GIF` động và tài liệu. Hạn mức `5` file/tin DM-Group, `10` file/bài Channel; Ảnh `<= 10MB`, Tài liệu `<= 25MB` (chặn `svg/html/exe`); cho phép gửi chỉ có file không cần chữ. Quản lý qua collection `chat_attachments` (`PENDING` → `ATTACHED` → `DELETED`): dọn `PENDING` mồ côi sau `24h`, chặn GET ngay khi thu hồi/xóa bài. *(Chưa áp dụng Comment Channel.)* |
| **D18** | Ghim (`Pin`) | **Tối đa 5 mục/phòng** | **DM & Group:** mọi thành viên `ACTIVE` đều được ghim/bỏ ghim (`D-V2-03`). **Channel:** chỉ Project `OWNER` (Project Channel) hoặc `roomRole = ADMIN` (Global Channel) đang `ACTIVE` mới được ghim/bỏ ghim bài đăng. Vượt `5` trả `409 PIN_LIMIT_REACHED`; tự động gỡ ghim khi thu hồi tin / xóa mềm bài. |
| **D19** | Mention (`@`) | **`mentionedAccountIds` + `@all`** | Lưu `mentionedAccountIds: List<UUID>` và `mentionAll: boolean`. Thành viên `ACTIVE` trong Group & Channel được dùng `@all`/`@everyone`; **chặn `@all`/`@everyone` trong DM 1–1 và Self-Chat** (`D-V2-02`). |
| **D20** | Code block (`<>`) | **Markdown an toàn ở FE (Chặng 2A)** | Chặng 2A hỗ trợ inline code & fenced code block ở composer, render thuần React (`chat-code-text.tsx`, **không** lưu `HTML` và **không** dùng `dangerouslySetInnerHTML`), không thêm field DB. Phần `Rich Text` đầy đủ + `HTML sanitization` (`US-CHAT-V2-13`) chuyển sang **Chặng 2B**. |
| **D21** | Mute phòng | **`muted` trên `chat_room_members`** | Endpoint `PUT /api/v1/chat/rooms/{roomId}/mute` tắt chuông/SSE ngoài màn chat cho phòng đó (vẫn giữ badge chưa đọc). |
| **D22** | Channel Search & Badge | **Search bài + `lastSeq`/`lastReadSeq`** | Thêm `GET .../posts/search` (bỏ qua bài đã xóa) và bật `lastSeq`/`lastReadSeq` để hiện unread badge cho Channel (`mở rộng D15`). |
| **D23** | In-App Notification | **Flyway `V25` + `ChatNotificationRequestedEvent`** | Cho phép `notifications.project_id` nhận `NULL` (`V25`), bổ sung hàm ghi ngoài PG transaction trong `NotificationService`, module `notification` lắng nghe event từ `chat.contract` (đạt ArchUnit) cho `@mention`, `ANNOUNCEMENT`, `MEMBER_JOIN_REQUESTED`, tôn trọng `muted` (`mở rộng D07`). |
| **D24** | Hạ tầng Ops & Loại trừ | **TTL/Backup; Không Redis, Không `VIEWER`** | Bổ sung MongoDB TTL retention (tắt mặc định, bật qua env `GO_CHAT_RETENTION_*`, thay `[TBD]` ở `D13`) và script `mongodump`/`mongorestore`. Giữ WebSocket 1 instance; `VIEWER` (`D-V2-06`), Invitation Link (`D-V2-05`), Scheduled Post (`D-V2-10`), Presence/Typing (`D-V2-08`) & RabbitMQ/Redis (`D-V2-12`) chưa triển khai ở Phiên 2. |

### 1.3. Bảng Đồng Bộ Quyết Định Bổ Sung (`D-V2-01` – `D-V2-12`)

| Mã | Chủ đề | Trạng thái | Kết luận thống nhất áp dụng |
|---|---|---|---|
| **D-V2-01** | File attachment | **Đã chốt** | Cho phép ảnh (`image/jpeg`, `image/png`, `image/webp`, `image/gif`) và tài liệu (`pdf`, `doc/docx`, `xls/xlsx`, `ppt/pptx`, `txt`, `csv`, `zip`); chặn cứng `image/svg+xml`, `text/html`, `.exe`, `.bat`, `.sh`, `.js` (khớp `D17b`). |
| **D-V2-02** | `@everyone` permission | **Đã chốt** | Thành viên `ACTIVE` trong Group & Channel được dùng `@all`/`@everyone`; chặn `@all`/`@everyone` trong DM 1–1 và Self-Chat (khớp `D19`). |
| **D-V2-03** | Pin Message / Post | **Đã chốt (cập nhật)** | **DM & Group:** mọi thành viên `ACTIVE` đều được ghim/bỏ ghim. **Channel:** chỉ Project `OWNER` (Project Channel) hoặc `roomRole = ADMIN` (Global Channel) đang `ACTIVE` mới được ghim/bỏ ghim (tối đa 5 mục/phòng, khớp `D18`). |
| **D-V2-04** | Reply to revoked Message | **Đã chốt** | Không cho tạo Reply mới vào tin nhắn đã thu hồi (`409 MESSAGE_ALREADY_REVOKED`); Reply đã tồn tại vẫn giữ tham chiếu placeholder (đã có code ở `ChatMessageServiceImpl`). |
| **D-V2-05** | Invitation Link policy | **Không áp dụng** | Chưa áp dụng trong Phiên 2. Ghi nhận đề xuất cho pha sau: link sống tối đa 1 tuần, tối đa 100 người/nhóm, `requireApproval` cho phép duyệt hàng loạt. |
| **D-V2-06** | Viewer Blog interaction | **Không áp dụng** | Bỏ role `VIEWER` khỏi Sprint/Phiên 2 này (khớp `D24`). |
| **D-V2-07** | Moderation (`OWNER`/`ADMIN`) | **Đã thống nhất** | Quyền quản trị (`OWNER` / `ADMIN`) **chỉ được phép xóa mềm, thu hồi hoặc ẩn** tin nhắn / bài post của thành viên; **tuyệt đối không được phép sửa** nội dung bài viết/tin nhắn của người khác (chỉ tác giả được sửa). |
| **D-V2-08** | Presence privacy | **Đã chốt (Pha Redis)** | Chưa làm ở Phiên 2. Khi triển khai Redis ở pha sau: chỉ hiển thị Online/Last Seen cho thành viên cùng Project hoặc cùng Group/DM (không công khai toàn hệ thống) và hỗ trợ tùy chọn ẩn trạng thái cá nhân. |
| **D-V2-09** | Notification channels | **Đã chốt** | Phiên 2 chỉ triển khai **In-App Notification** (khớp `D23`); Email/Push tách sang pha mở rộng riêng. |
| **D-V2-10** | Scheduled Post ownership | **Không áp dụng** | Chưa áp dụng trong Phiên 2. Ghi nhận đề xuất nếu làm ở pha sau: hủy lịch tự động đăng bài nếu tác giả bị xóa khỏi Channel. |
| **D-V2-11** | Search technology | **Chờ xác nhận** | Bắt đầu bằng MongoDB index (`D22`) nếu đáp ứng yêu cầu; chỉ bổ sung search engine riêng sau khi đo hiệu năng/nhu cầu. |
| **D-V2-12** | Production HA (RabbitMQ/Redis) | **Chờ xác nhận** | Chưa dùng RabbitMQ/Redis ở Phiên 2 (`D24`). Khi triển khai ở pha sau: Local/Dev/Staging chạy single-node Docker; Production cấu hình HA, persistence và backup theo SLA cùng DevOps (anh Tiến). |

---

## 2. Ngoại Lệ Cần Đồng Bộ Vào Tài Liệu Gốc Khi Lead Duyệt

Sau khi `D05` (bỏ), `D06`, `D15`, `D16` được chốt, nhóm cập nhật đồng bộ theo `Definition of Done` (Mục 5 trong `be_go/docs/definition-of-done.md`) vào các file gốc:

1. **`SCOPE.md` & `FUNCTIONAL_REQUIREMENTS.md`**:
   * Bổ sung **Module Chat (`FR-CHAT-01`..`FR-CHAT-12`)** vào phạm vi phát triển và ghi rõ ngoại lệ `D01`: Chat 1–1 (`DM`) hoạt động xuyên Project trên toàn hệ thống Go, còn `Group Chat` và `Channel` gắn chặt theo `project_id`.
2. **`BUSINESS_RULES.md`**:
   * Bổ sung nhóm luật `BR-CHAT-01`..`BR-CHAT-14`, giải thích ngoại lệ `BR-PRJ-01` riêng cho `DM` (`projectId = null`), giữ nguyên `Project Isolation` cho `Group` và `Channel`.
   * Ghi rõ Project Role theo nhánh `develop` (`OWNER`, `ADMIN`, `MEMBER`, `VIEWER`) áp dụng cho phân quyền `Channel`.
3. **`CONSTRAINTS.md`**:
   * Bổ sung `CON-CHAT-01`..`CON-CHAT-08`: giữ nguyên baseline PostgreSQL (không tự ý sửa bảng PostgreSQL khi chưa có Flyway migration), MongoDB là kho lưu trữ riêng cho dữ liệu Chat, cấu hình qua biến môi trường riêng (`GO_MONGO_URI`).

---

## 3. Bộ Mã Chuẩn Yêu Cầu, Luật Nghiệp Vụ & Ràng Buộc (`FR` / `BR` / `CON`)

### 3.1. Yêu cầu chức năng (`FR-CHAT`)

| ID | Mảng | Yêu cầu chức năng (v1) |
|---|---|---|
| **FR-CHAT-01** | DM | Hai tài khoản active/enabled trên toàn Go mở lại đúng một phòng chat 1–1 duy nhất (`directKey`). |
| **FR-CHAT-02** | Group | Mỗi Project tự động có 1 Default Group (`isDefault = true`) đồng bộ thành viên Project (`GOP-19`). User tạo được nhiều Project Group (`/api/v1/projects/{projectId}/chat-groups`) và Global/Standalone Group (`/api/v1/chat/groups`, `projectId = null`) với tối thiểu `3` thành viên `ACTIVE`, chống trùng bằng `Idempotency-Key` (`GOP-18`). |
| **FR-CHAT-03** | Group | Thành viên `ACTIVE` trong Group thêm được thành viên hợp lệ (theo `requireApproval`); Admin duyệt yêu cầu, xóa thành viên, lưu trữ Group (`POST .../archive`) và chuyển quyền Admin trước khi rời (`GOP-20`, `GOP-21`). Không cho xóa hoặc rời Group nếu số thành viên `ACTIVE` còn lại `< 3`. |
| **FR-CHAT-04** | Channel | Mỗi Project tự động có sẵn 1 Channel mặc định chứa toàn bộ thành viên Project; `OWNER` tạo thêm Project Channel và xóa thành viên (`OWNER`/`ADMIN`/`MEMBER` thêm thành viên). Tài khoản enabled bất kỳ trên Go có thể tạo Global Channel không thuộc Project (`/api/v1/chat/channels`, người tạo là `ADMIN` quản trị thành viên). |
| **FR-CHAT-05** | Channel | Thành viên Channel đăng bài (`title` tùy chọn, `postCategory`, nội dung văn bản/Emoji), xem danh sách bài mới nhất trước, tác giả sửa bài, tác giả hoặc `OWNER` xóa mềm bài (`D15`). |
| **FR-CHAT-06** | Channel | `OWNER` lưu trữ / khôi phục Channel (`D06`): khi đã lưu trữ thì khóa mọi thao tác ghi, xem lại bài qua mục Lưu trữ. |
| **FR-CHAT-07** | Channel | Thành viên Channel thả 1 react (6 loại cố định) trên mỗi bài và chia sẻ bài sang Channel/Group/DM mình tham gia, kèm lời nhắn tùy chọn (`D16`). |
| **FR-CHAT-08** | Message | Tác giả sửa nội dung tin nhắn (`editedAt`); tác giả hoặc người có quyền quản trị phòng/Project thu hồi tin nhắn 2 phía (`revokedAt`). |
| **FR-CHAT-09** | History | Cuộn xem lịch sử tin nhắn theo cursor `beforeSeq` và tải bù nhiều trang sau mất mạng theo cursor `afterSeq`. |
| **FR-CHAT-10** | Retry | Gửi tin nhắn kèm `clientMessageId` (UUID) bảo đảm idempotency khi timeout hoặc retry mạng. |
| **FR-CHAT-11** | Badge | Theo dõi vị trí đã đọc (`lastReadSeq`) để tính và hiển thị số tin chưa đọc trên từng phòng chat. |
| **FR-CHAT-12** | Realtime | Đẩy các sự kiện tin nhắn, thành viên, trạng thái phòng và thu hồi quyền qua WebSocket tới đúng các phiên đang kết nối. |

### 3.2. Luật nghiệp vụ (`BR-CHAT`)

| ID | Luật nghiệp vụ |
|---|---|
| **BR-CHAT-01** | **Ranh giới phạm vi (`D01`)**: DM 1–1 & Self-Chat không thuộc Project (`projectId = null`). Project Group & Project Channel (`projectId != null`, gồm cả Default Group & Default Channel `isDefault = true`) thuộc đúng 1 Project (bắt buộc `ProjectMembership` `ACTIVE` + `is_enabled = true`). **Global Group & Global Channel** (`projectId = null`) tồn tại ngoài Project, mọi thành viên phải `is_enabled = true`. Tạo Group bắt buộc `>= 3` thành viên `ACTIVE`. |
| **BR-CHAT-02** | **Chính sách `404` vs `403` (`BR-AUTH-08`)**: Người gọi không phải active member của Project (đối với Group/Channel) hoặc không phải thành viên của phòng DM/Group/Channel trả **`404 RESOURCE_NOT_FOUND`** để không lộ sự tồn tại tài nguyên; thành viên hợp lệ nhưng thiếu quyền thực hiện hành động trả **`403 PROJECT_ACCESS_DENIED`**. |
| **BR-CHAT-03** | **Khóa ghi khi Archive (`BR-PRJ-07`)**: Project đã archive là read-only đối với toàn bộ Group và Channel thuộc Project đó; Channel đã archive là read-only. Mọi thao tác ghi đều trả **`409`**. |
| **BR-CHAT-04** | **Phân quyền Channel**: **Project Channel**: chỉ `OWNER` tạo Channel, lưu trữ/khôi phục Channel (trừ Channel mặc định không được archive độc lập), xóa member (không tự xóa `OWNER` hoặc xóa member `ACTIVE` khỏi Channel mặc định) và xóa bài người khác; `OWNER`/`ADMIN`/`MEMBER` thêm member cùng Project; `VIEWER` chỉ đọc (chưa dùng ở v1). **Global Channel (`projectId = null`)**: người tạo là `roomRole = ADMIN`; chỉ `ADMIN` xóa member (không tự xóa `ADMIN` cuối cùng), lưu trữ/khôi phục và xóa bài người khác; `ADMIN`/`MEMBER` thêm tài khoản enabled bất kỳ trên Go. |
| **BR-CHAT-05** | **Phê duyệt, Rời Group & Ngưỡng `>= 3` người**: Khi `requireApproval = true`, người được thành viên thường mời vào trạng thái `PENDING_APPROVAL` (`MEMBER_JOIN_REQUESTED` gửi tới Admin qua `/user/queue/chat.notifications`). Admin duy nhất không được rời Group nếu chưa chuyển quyền (`400 ADMIN_TRANSFER_REQUIRED`); không cho xóa thành viên hoặc rời Group thường nếu làm số thành viên `ACTIVE` còn lại `< 3` (`409 RESOURCE_CONFLICT`), Group `ADMIN` có thể lưu trữ nhóm (`POST .../archive`); Default Group tự chuyển `SUSPENDED_MIN_MEMBERS` khi `< 3` người và tự kích hoạt lại khi đủ `>= 3`. |
| **BR-CHAT-06** | **Lịch sử thành viên mới & Re-join (`D03`, `GOP-22`)**: Thành viên mới lần đầu được duyệt/thêm vào Group hay Channel xem toàn bộ lịch sử hiện có (`visibleFromSeq = null`). Riêng với Group, thành viên từng bị xóa rồi được thêm/duyệt lại chỉ xem tin nhắn từ mốc vào lại (`seq > visibleFromSeq`). |
| **BR-CHAT-07** | **Thứ tự & Idempotency tin nhắn**: Mỗi tin nhắn trong cùng `roomId` nhận một số `seq` duy nhất tăng dần nguyên tử (`1, 2, 3...`). Cặp `(roomId, clientMessageId)` là duy nhất; retry cùng `clientMessageId` trả về bản ghi đã lưu (`200 OK`), không tạo tin trùng. |
| **BR-CHAT-08** | **Sửa & Thu hồi tin nhắn (`BR-ARC-01`, `D-V2-04`, `D-V2-07`)**: Chỉ tác giả mới được sửa nội dung tin nhắn chưa bị thu hồi; `OWNER` / `ADMIN` chỉ có quyền xóa mềm, thu hồi hoặc ẩn tin nhắn/bài viết của thành viên, **không được sửa nội dung của người khác**. Không cho tạo Reply mới vào tin nhắn đã thu hồi (`409 MESSAGE_ALREADY_REVOKED`), Reply đã tồn tại giữ tham chiếu placeholder. Thu hồi tin nhắn là soft-delete (`revokedAt`, `revokedBy`), xóa/che nội dung hiển thị ở API trả về nhưng giữ nguyên bản ghi và `seq` để bảo toàn tính liên tục của cursor. Không hard delete tin nhắn. |
| **BR-CHAT-09** | **Channel mặc định, Global Channel, Bài đăng, React & Chia sẻ (`D15`, `D16`)**: Mỗi Project có duy nhất 1 Channel mặc định (`isDefault = true`) tự động đồng bộ toàn bộ thành viên `ACTIVE` của Project. Tên Project Channel duy nhất trong cùng Project (không phân biệt hoa thường, tính cả Channel đã lưu trữ; Global Channel không ép unique tên toàn cục). Cặp `(channelId, clientPostId)` duy nhất; mỗi tài khoản tối đa 1 react/bài. Bài xóa mềm (`deletedAt`), không sửa/react/chia sẻ được (`409 CHANNEL_POST_DELETED`). Chia sẻ chỉ lưu `sharedPostId`; bài trong Project Channel chỉ chia sẻ sang Channel/Group cùng `projectId` (`400 VALIDATION_FAILED` nếu ra Global/DM/Project khác), bài trong Global Channel chia sẻ tự do tới phòng caller tham gia; preview tính theo quyền người xem vào Channel gốc; không chia sẻ từ/vào phòng đã lưu trữ. |
| **BR-CHAT-10** | **Thu hồi quyền tức thì (`D12`)**: Ngay khi user bị xóa khỏi Group, bị `OWNER` xóa khỏi Channel, bị loại khỏi Project hoặc bị disable tài khoản, backend hủy đăng ký WebSocket của các kết nối thuộc user đó ở các phòng liên quan và phát `ACCESS_REVOKED`. |
| **BR-CHAT-11** | **Kiểm tra quyền tập trung (`BR-AUTH-04`)**: Mọi kiểm tra quyền thực hiện tại policy/service trong `com.go.go.chat.policy`, không kiểm tra rời rạc trong controller. Caller luôn lấy từ `AuthenticatedAccountResolver`. |
| **BR-CHAT-12** | **Badge chưa đọc**: `unreadCount = max(0, room.lastSeq - member.lastReadSeq)`. Chỉ cập nhật `lastReadSeq` tiến lên (`max(current, requestedSeq)`), không cho phép lùi `lastReadSeq`. |
| **BR-CHAT-13** | **Ngôn ngữ & Giới hạn nội dung (`D13`)**: Nội dung tin nhắn dạng plain text (hỗ trợ Emoji Unicode), sau khi trim phải đạt `1..5000` Unicode code points. |
| **BR-CHAT-14** | **Bảo toàn dữ liệu & Log (`BR-AUDIT-05`)**: Tuyệt đối không ghi nội dung JWT, token, password hoặc secret vào log hay event payload. |

### 3.3. Ràng buộc kỹ thuật (`CON-CHAT`)

| ID | Ràng buộc |
|---|---|
| **CON-CHAT-01** | **Modular Monolith**: Code nằm trong package `com.go.go.chat`; module khác chỉ giao tiếp qua public interface/DTO ở root của module; module Chat không truy cập trực tiếp JPA Repository của `auth` hay `project`, chỉ gọi `ProjectAccessService`, `AuthenticatedAccountResolver` và public service interface. |
| **CON-CHAT-02** | **Database kép**: PostgreSQL (Flyway + Hibernate `ddl-auto=validate`) giữ nguyên 11+ bảng hiện có; toàn bộ dữ liệu phòng chat, thành viên phòng và tin nhắn lưu trên MongoDB. |
| **CON-CHAT-03** | **Cấu hình môi trường (`testing.md`)**: Kết nối MongoDB dùng biến env riêng (vd: `GO_MONGO_URI`, `GO_MONGO_DATABASE`); **tuyệt đối không** khai báo `SPRING_*` trong `.env` để bảo vệ `@ActiveProfiles("test")`. |
| **CON-CHAT-04** | **Chuẩn RESTful & DTO**: Endpoint bắt đầu bằng `/api/v1/...`, danh từ số nhiều `kebab-case`, không chứa động từ trong URI; toàn bộ Request/Response DTO là Java Record gắn Jakarta `@Valid`; DI qua `@RequiredArgsConstructor` + `private final`. |
| **CON-CHAT-05** | **Định dạng code**: Tuân thủ Google Java Style (Spotless) và quy tắc Lombok (không dùng `@Data` trên Document/Entity). |
| **CON-CHAT-06** | **Giới hạn tải & lưu trữ (`D13`)**: `pageSize` mặc định `20`, tối đa `50`; retention `1 năm` (chưa chạy job tự xóa ở v1). Backup/Restore MongoDB: `[TBD — tính sau]`. |
| **CON-CHAT-07** | **Vận hành WebSocket (`D14`)**: V1 chạy 1 instance Spring Boot (in-memory simple broker / session registry), tải mục tiêu `50–200` kết nối WS đồng thời; có structured log & metrics cho lỗi ghi MongoDB, lỗi phát WS và sự kiện reconnect. |
| **CON-CHAT-08** | **Kiểm thử bắt buộc**: Logic phân quyền/policy test bằng `*Test` (Unit); REST contract test bằng `@WebMvcTest`; isolation, concurrency `seq`, duplicate `clientMessageId` và MongoDB index test bằng `*IT` với **Testcontainers** (PostgreSQL + MongoDB). |

---

## 4. Tham Chiếu Nhanh Shared Contract (Dùng Chung Cho Cả 3 Thành Viên)

| Thành phần | Quy ước thống nhất |
|---|---|
| **9 Collections MongoDB** | `chat_rooms`, `chat_room_members`, `chat_messages`, `chat_room_counters`, `chat_channel_posts`, `chat_channel_post_reactions`, `chat_channel_post_comments`, `chat_message_reactions`, `chat_attachments` |
| **REST — DM (Khang)** | `/api/v1/chat/direct-messages` |
| **REST — Group (Luân)** | `/api/v1/projects/{projectId}/chat-groups` *(Project Group & Default Group)* và `/api/v1/chat/groups` *(Global Group)* (+ `/members`, `/join-requests`, `/admin-transfers`) |
| **REST — Channel (Gia)** | `/api/v1/projects/{projectId}/chat-channels` *(Project Channel & Default Channel)* và `/api/v1/chat/channels` *(Global Channel)* (+ `/members`, `/archive`, `/posts`, `/posts/{postId}/comments`, `/posts/{postId}/reactions/me`, `/posts/{postId}/shares`) |
| **REST — Messages, Badge & Attachments** | `/api/v1/chat/rooms/{roomId}/messages`, `/api/v1/chat/rooms/{roomId}/read-state`, `/api/v1/chat/rooms/{roomId}/attachments` |
| **27 WebSocket Events (`ChatEventType`)** | `MESSAGE_CREATED`, `MESSAGE_UPDATED`, `MESSAGE_REVOKED`, `MESSAGE_HIDDEN_FOR_ME`, `READ_STATE_UPDATED`, `MEMBER_ADDED`, `MEMBER_JOIN_REQUESTED`, `MEMBER_REMOVED`, `GROUP_ADMIN_TRANSFERRED`, `CHANNEL_ARCHIVED`, `CHANNEL_UNARCHIVED`, `CHANNEL_UPDATED`, `ACCESS_REVOKED`, `POST_CREATED`, `POST_UPDATED`, `POST_DELETED`, `POST_REACTION_CHANGED`, `POST_COMMENT_CREATED`, `POST_COMMENT_UPDATED`, `POST_COMMENT_DELETED`, `MESSAGE_REACTION_CHANGED`, `MESSAGE_PINNED`, `MESSAGE_UNPINNED`, `POST_PINNED`, `POST_UNPINNED`, `CHANNEL_READ_STATE_UPDATED`, `ROOM_MUTE_UPDATED` |
