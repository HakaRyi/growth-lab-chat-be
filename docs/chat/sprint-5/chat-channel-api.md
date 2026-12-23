# Đặc Tả API & Phân Quyền Channel (`F03`, `F04`, `F05`)

> **Phụ trách**: Gia (TV3) · **Reviewer**: Khang (`F03`, `F05` phần chia sẻ vào Group/DM), Luân (`F04`, 5 WebSocket event mới)  
> **Quyết định liên quan**: `D01, D04, D05 (đã bỏ), D06, D09, D12, D13, D15, D16`  
> **Trạng thái**: Đã cập nhật bổ sung **Channel mặc định của Project** và **Global Channel (`projectId = null`)**; tiếp tục **bỏ hẳn `D05`** (không tạo Channel từ Group kể cả Group ngoài Project).

---

## 0. Channel Là Gì (giống Microsoft Teams)

* Channel là **blog / bảng tin bài đăng**, **không dùng để nhắn tin**: thành viên **đăng bài**, **thả react** vào bài và **chia sẻ bài** sang Channel/Group/DM khác.
* Hỗ trợ **3 dạng Channel**:
  1. **Project Default Channel (`projectId != null`, `isDefault = true`)**: mỗi Project tự động có sẵn **1 Channel mặc định** (tạo tự động khi tạo Project), luôn chứa toàn bộ thành viên `ACTIVE` của Project.
  2. **Project Custom Channel (`projectId != null`, `isDefault = false`)**: do Project `OWNER` tạo thêm trong phạm vi Project.
  3. **Global Channel (`projectId = null`, `isDefault = false`)**: do bất kỳ tài khoản enabled nào trên Go tạo ngoài Project (quản trị theo `roomRole` `ADMIN` / `MEMBER` giống Group Chat).
* **Không có `D05`**: không có tính năng tạo Channel từ Group Chat (kể cả Group ngoài Project).
* Ở code hiện tại **đã triển khai bình luận/trả lời dưới bài** (`POST/GET/PATCH/DELETE .../posts/{postId}/comments`, `ChatChannelPostCommentDocument`); sang **Phiên 2** mở khóa thêm **ghim bài** tối đa 5 bài/Channel (`D18`: chỉ Project `OWNER` với Project Channel hoặc `roomRole = ADMIN` với Global Channel) và **badge số bài chưa đọc** (`D22`, `lastSeq`/`lastReadSeq`).
* Bài đăng lưu ở collection riêng `chat_channel_posts`, **không** dùng `chat_messages`, `seq`, `read-state` hay API `/api/v1/chat/rooms/{roomId}/messages` (các API đó chỉ dành cho DM/Group). Gọi API messages với `roomId` là Channel trả `404 RESOURCE_NOT_FOUND`.

---

## 1. Xác Thực, Phạm Vi & Quy Chuẩn Phản Hồi

* **Xác thực**: JWT Bearer. Caller lấy từ `AuthenticatedAccountResolver.requireAccountId(authentication)` — **không** nhận ID người thực hiện từ body/query.
* **Với Project Channel (`projectId != null`)**: kiểm tra qua `ProjectAccessService.findProjectAccessSnapshot(...)`:
  * Tài khoản `is_enabled = true`; caller có `ProjectMembership` `ACTIVE` trong `projectId` trên URL.
  * Người ngoài Project → **`404 RESOURCE_NOT_FOUND`** (`BR-AUTH-08`).
  * Project đã archive → chỉ đọc; mọi thao tác ghi → **`409 PROJECT_ARCHIVED`**.
* **Với Global Channel (`projectId = null`)**: kiểm tra qua `AccountQueryService.isAccountEnabled(callerAccountId)` và `chat_room_members.status == ACTIVE` (nếu truyền nhầm `channelId` thuộc một Project vào endpoint Global hoặc ngược lại → **`404 RESOURCE_NOT_FOUND`**).
* **Channel riêng tư**: chỉ thành viên `ACTIVE` của Channel mới thấy Channel và đọc bài. Người chưa vào Channel gọi tới → **`404 RESOURCE_NOT_FOUND`**.
* Phản hồi thành công bọc `ApiResponse<T>`; lỗi trả `ErrorResponse` (khớp [ApiResponse.java](../../src/main/java/com/go/go/common/ApiResponse.java), [ErrorResponse.java](../../src/main/java/com/go/go/common/ErrorResponse.java)).

---

## 2. Ma Trận Phân Quyền Channel (`D04`, `D06`, `D16`)

### 2.1. Project Channel (`projectId != null`) — Phân quyền theo `ProjectRole`

| Thao tác | Project `OWNER` *(trong Channel)* | Project `ADMIN` / `MEMBER` *(trong Channel)* | Member Project **chưa vào Channel** | Ngoài Project / Disabled |
|---|---|---|---|---|
| Tạo Channel mới | **Được** *(không cần là member Channel)* | `403` | `403` | `404` |
| Xem danh sách Channel mình tham gia | **Được** *(luôn gồm Channel mặc định)* | **Được** *(luôn gồm Channel mặc định)* | Chỉ thấy Channel của mình | `404` |
| Xem chi tiết Channel & danh sách bài | **Được** | **Được** | `404` | `404` |
| Thêm member cùng Project vào Channel | **Được** | **Được** | `404` | `404` |
| Xóa member khỏi Channel | **Được** *(không tự xóa mình; không xóa member `ACTIVE` khỏi Channel mặc định -> `400`)* | `403` | `404` | `404` |
| Lưu trữ / Khôi phục Channel | **Được** *(riêng Channel mặc định không archive độc lập -> `409`)* | `403` | `404` | `404` |
| Đăng bài | **Được** | **Được** | `404` | `404` |
| Sửa bài của chính mình | **Được** | **Được** | `404` | `404` |
| Xóa bài của chính mình | **Được** | **Được** | `404` | `404` |
| Xóa bài của người khác | **Được** | `403` | `404` | `404` |
| Thả / đổi / gỡ react | **Được** | **Được** | `404` | `404` |
| Chia sẻ bài | **Được** *(chỉ sang Channel/Group thuộc **cùng Project**, phải là member phòng đích)* | **Được** *(chỉ sang Channel/Group thuộc **cùng Project**, phải là member phòng đích)* | `404` | `404` |

### 2.2. Global Channel (`projectId = null`) — Phân quyền theo `roomRole` (`ADMIN` / `MEMBER`)

| Thao tác | Channel `ADMIN` *(trong Channel)* | Channel `MEMBER` *(trong Channel)* | Tài khoản Go **chưa vào Channel** | Tài khoản bị disabled |
|---|---|---|---|---|
| Tạo Global Channel mới | **Được** *(người tạo thành `ADMIN`)* | **Được** | **Được** | `401` |
| Xem danh sách Global Channel mình tham gia | **Được** | **Được** | Chỉ thấy Channel của mình | `401` |
| Xem chi tiết Channel & danh sách bài | **Được** | **Được** | `404` | `401` |
| Thêm tài khoản Go (`is_enabled = true`) vào Channel | **Được** *(vào với `roomRole = MEMBER`)* | **Được** *(vào với `roomRole = MEMBER`)* | `404` | `401` |
| Xóa member khỏi Channel | **Được** *(không tự xóa `ADMIN` cuối cùng)* | `403` | `404` | `401` |
| Lưu trữ / Khôi phục Channel | **Được** | `403` | `404` | `401` |
| Đăng bài | **Được** | **Được** | `404` | `401` |
| Sửa bài / Xóa bài của chính mình | **Được** | **Được** | `404` | `401` |
| Xóa bài của người khác | **Được** | `403` | `404` | `401` |
| Thả / đổi / gỡ react | **Được** | **Được** | `404` | `401` |
| Chia sẻ bài | **Được** *(sang bất kỳ Channel/Group/DM nào mình là member `ACTIVE`)* | **Được** *(sang bất kỳ Channel/Group/DM nào mình là member `ACTIVE`)* | `404` | `401` |

> **Ghi chú**:
> * Project `OWNER` khi tạo Project Channel tự động là thành viên `ACTIVE` của Channel.
> * Role `VIEWER` hiện **chưa dùng** trong dự án nên tạm bỏ qua ở v1. Nếu sau này bật, mặc định theo `D04`: chỉ xem (đăng bài, react, chia sẻ → `403`).
> * Không thêm được tài khoản không thuộc Project (với Project Channel) hoặc bị disabled / không tồn tại → `404 RESOURCE_NOT_FOUND`.

---

## 3. Danh Sách Endpoints (`/api/v1`)

* **Project Channel Base**: `/api/v1/projects/{projectId}/chat-channels`
* **Global Channel Base**: `/api/v1/chat/channels` *(dùng chung toàn bộ sub-path, DTO Request/Response và WS events; WebSocket topic là `/topic/rooms.{roomId}` cho Global Channel và `/topic/projects.{projectId}.rooms.{roomId}` cho Project Channel)*.

| Method | Endpoint (sau base) | Mô tả | Thành công | WS Event |
|---|---|---|---|---|
| `POST` | `` | Tạo Channel *(header tùy chọn `Idempotency-Key`)* | `201` (`200` nếu retry trùng key) | `MEMBER_ADDED` |
| `GET` | `?archived=false&page=0&size=20` | Danh sách Channel caller tham gia trong phạm vi tương ứng | `200` | — |
| `GET` | `/{channelId}` | Chi tiết Channel + thành viên `ACTIVE` | `200` | — |
| `POST` | `/{channelId}/members` | Thêm thành viên | `201` | `MEMBER_ADDED` |
| `DELETE` | `/{channelId}/members/{accountId}` | Xóa thành viên | `204` | `MEMBER_REMOVED`, `ACCESS_REVOKED` |
| `POST` | `/{channelId}/archive` | Lưu trữ Channel | `200` | `CHANNEL_ARCHIVED` |
| `DELETE` | `/{channelId}/archive` | Khôi phục Channel | `200` | `CHANNEL_UNARCHIVED` |
| `POST` | `/{channelId}/posts` | Đăng bài | `201` (`200` nếu retry trùng `clientPostId`) | `POST_CREATED` |
| `GET` | `/{channelId}/posts?before=<cursor>&size=20` | Danh sách bài, mới nhất lên đầu | `200` | — |
| `GET` | `/{channelId}/posts/{postId}` | Chi tiết 1 bài | `200` | — |
| `PATCH` | `/{channelId}/posts/{postId}` | Sửa bài của mình | `200` | `POST_UPDATED` |
| `DELETE` | `/{channelId}/posts/{postId}` | Xóa mềm bài | `200` | `POST_DELETED` |
| `PUT` | `/{channelId}/posts/{postId}/reactions/me` | Thả hoặc đổi react của mình | `200` | `POST_REACTION_CHANGED` |
| `DELETE` | `/{channelId}/posts/{postId}/reactions/me` | Gỡ react của mình | `204` | `POST_REACTION_CHANGED` |
| `POST` | `/{channelId}/posts/{postId}/shares` | Chia sẻ bài sang Channel/Group/DM | `201` (`200` nếu retry trùng `clientShareId`) | `POST_CREATED` *(đích Channel)* / `MESSAGE_CREATED` *(đích Group/DM)* |

> Tuân thủ [rest-database.md](../conventions/rest-database.md): danh từ số nhiều `kebab-case`; `/archive` đồng bộ với `ProjectController`; "bấm lại để gỡ react" là việc của FE (gọi `DELETE .../reactions/me`).

---

## 4. Chi Tiết Từng Nghiệp Vụ

### 4.1. Tạo Channel & Channel Mặc Định của Project (`F03`)

**A. Tạo Channel mới (`POST /api/v1/projects/{projectId}/chat-channels` hoặc `POST /api/v1/chat/channels`)** · Header tùy chọn `Idempotency-Key: <uuid>`

```json
{
  "name": "backend-announcements",
  "description": "Thông báo triển khai và API backend",
  "memberAccountIds": ["3b922f69-b07a-432a-9693-d9eb427a3fa2"]
}
```

* **Project Channel**: chỉ Project `OWNER`; Project phải chưa archive; `name` **không trùng trong cùng Project** (so sánh không phân biệt hoa thường sau khi trim, **tính cả Channel mặc định và Channel đã lưu trữ** → trùng trả **`409 RESOURCE_CONFLICT`**). `memberAccountIds` phải là member `ACTIVE` + enabled của Project (`404` nếu không). `OWNER` luôn được thêm.
* **Global Channel**: bất kỳ tài khoản enabled nào trên Go đều tạo được (`projectId = null`, người tạo có `roomRole = ADMIN`); không ép unique tên toàn cục giữa các Global Channel; `memberAccountIds` phải là tài khoản tồn tại & `is_enabled = true` (`404` nếu không).
* `name`: trim, `1..120` ký tự.
* Retry cùng `Idempotency-Key` (cùng caller) → trả Channel đã tạo `200 OK`.

**Response `201`** (`ChatChannelDetailResponse`):
```json
{
  "roomId": "7f4e9a10-2b88-4c11-9d2a-111111111111",
  "roomType": "CHANNEL",
  "projectId": "8507b3af-ded2-4e95-91a5-ebff980279e4",
  "defaultChannel": false,
  "name": "backend-announcements",
  "description": "Thông báo triển khai và API backend",
  "archivedAt": null,
  "archivedBy": null,
  "createdBy": "984f1171-0a47-4f48-8867-8b0eb6514d47",
  "createdAt": "2026-11-30T07:00:00Z",
  "members": []
}
```
*(Với Global Channel: `"projectId": null`, `"defaultChannel": false`.)*

**B. Channel Mặc Định của Project (`isDefault = true`)**
* Khi Core tạo Project (`ProjectCreatedEvent`), `ChatCoreEventListener` tự động tạo **1 Channel mặc định** (`isDefault = true`, `uq_chat_rooms_project_default` bảo đảm tối đa 1 Channel mặc định trên mỗi Project) và thêm toàn bộ thành viên ban đầu vào.
* Khi Project thêm/kích hoạt thành viên mới (`ProjectMemberAddedEvent`), listener tự động thêm (hoặc tái kích hoạt từ `REMOVED` về `ACTIVE`) thành viên đó vào Channel mặc định và phát `MEMBER_ADDED`.
* Khi thành viên rời hoặc bị loại khỏi Project (`ProjectMembershipRevokedEvent`), listener đánh dấu `REMOVED` trên toàn bộ Channel thuộc Project (gồm cả Channel mặc định) và thu hồi WS `ACCESS_REVOKED`.
* **Ràng buộc bảo vệ**: không được lưu trữ Channel mặc định độc lập (`409 RESOURCE_CONFLICT`) và không được xóa thủ công một thành viên đang còn `ACTIVE` trong Project khỏi Channel mặc định (`400 VALIDATION_FAILED`).

### 4.2. Thêm / Xóa thành viên (`F03`)

* **Thêm**: `POST .../{channelId}/members` body `{ "accountId": "..." }` — Project `OWNER`, `ADMIN`, `MEMBER` (với Project Channel) hoặc Global `ADMIN`, `MEMBER` (với Global Channel). Trả `201` `ChatRoomMemberResponse`. Đã `ACTIVE` → `409 RESOURCE_CONFLICT`; từng `REMOVED` → kích hoạt lại thành `ACTIVE`.
* **Xóa**: `DELETE .../{channelId}/members/{accountId}` — Project `OWNER` (Project Channel) hoặc Global `ADMIN` (Global Channel):
  * Không tự xóa chính mình (Project Channel `OWNER`) hoặc `ADMIN` duy nhất (Global Channel) → `400 VALIDATION_FAILED`.
  * Không xóa thành viên đang `ACTIVE` trong Project khỏi Channel mặc định (`isDefault = true`) → `400 VALIDATION_FAILED`.
  * Đánh dấu `REMOVED`, gọi `ChatSessionRegistry.revokeRoomAccess(accountId, channelId, ...)`, phát `ACCESS_REVOKED` tới target và `MEMBER_REMOVED` tới phòng (`D12`).

### 4.3. Lưu trữ / Khôi phục Channel (`F04`, `D06`)

* **Ai**: Project `OWNER` đang là member `ACTIVE` (Project Channel); Global `ADMIN` đang là member `ACTIVE` (Global Channel).
* **Channel mặc định (`isDefault = true`)**: từ chối lưu trữ độc lập → `409 RESOURCE_CONFLICT` (Channel mặc định chỉ chuyển read-only khi toàn bộ Project bị archive).
* **Lưu trữ** `POST .../{channelId}/archive`: đặt `archivedAt = now()`, `archivedBy = caller`; phát `CHANNEL_ARCHIVED`.
* **Khôi phục** `DELETE .../{channelId}/archive`: với Project Channel chỉ khi Project **chưa** archive (`409 PROJECT_ARCHIVED`); đặt `archivedAt = null`, `archivedBy = null`; phát `CHANNEL_UNARCHIVED`.
* **Gọi lặp**: lưu trữ Channel đã lưu trữ / khôi phục Channel đang mở → **`200 OK` trả trạng thái hiện tại, không phát event lần 2**.
* **Khi Channel đã lưu trữ**:
  * Ẩn khỏi `GET .../chat-channels?archived=false` (hoặc `/api/v1/chat/channels?archived=false`), xem ở `?archived=true`.
  * Vẫn xem được chi tiết và danh sách bài.
  * **Khóa** (`409 CHANNEL_ARCHIVED`): đăng/sửa/xóa bài, thả/gỡ react, thêm/xóa thành viên, chia sẻ bài **từ** Channel này, chia sẻ bài **vào** Channel này.
* Project bị archive **không** ghi đè `archivedAt` của từng Channel (`BR-CHAT-03`); khi Project được khôi phục, Channel nào trước đó đang mở thì vẫn mở.

### 4.4. Bài đăng (`F05`, `D15`)

**Đăng bài** `POST .../{channelId}/posts`:
```json
{
  "clientPostId": "99999999-aaaa-4bbb-8ccc-555555555555",
  "title": "Chốt phạm vi Sprint 3",
  "postCategory": "ANNOUNCEMENT",
  "content": "Sprint 3 đã sẵn sàng để review ✅"
}
```
* `clientPostId` (UUID, bắt buộc) chống trùng khi retry: cặp `(channelId, clientPostId)` duy nhất; retry → `200 OK` trả bài đã lưu.
* `title` tùy chọn, trim `1..200` code points. `postCategory`: `ANNOUNCEMENT` | `GENERAL` (mặc định `GENERAL`, chỉ là nhãn hiển thị). `content` trim `1..5000` code points, plain text + Emoji (`D13`).

**Response** (`ChatChannelPostResponse`):
```json
{
  "postId": "a1b2c3d4-e5f6-4789-9012-444444444444",
  "channelId": "7f4e9a10-2b88-4c11-9d2a-111111111111",
  "projectId": "8507b3af-ded2-4e95-91a5-ebff980279e4",
  "authorAccountId": "3b922f69-b07a-432a-9693-d9eb427a3fa2",
  "authorDisplayName": "Gia Nguyen",
  "authorAvatarUrl": "https://example.com/avatars/gia.png",
  "clientPostId": "99999999-aaaa-4bbb-8ccc-555555555555",
  "title": "Chốt phạm vi Sprint 3",
  "postCategory": "ANNOUNCEMENT",
  "content": "Sprint 3 đã sẵn sàng để review ✅",
  "sharedPost": null,
  "reactionCounts": { "LIKE": 3, "HEART": 1 },
  "myReaction": "LIKE",
  "deleted": false,
  "editedAt": null,
  "deletedAt": null,
  "deletedBy": null,
  "createdAt": "2026-11-30T07:30:00Z"
}
```

**Danh sách bài** `GET .../{channelId}/posts?before=<cursor>&size=20`:
* Sắp xếp `createdAt DESC, postId DESC`. `size` mặc định `20`, tối đa `50`.
* `before` là cursor mờ (Base64 của `createdAt` + `postId` của bài cuối trang trước); bỏ trống = trang đầu.
* Response `ChatChannelPostPageResponse(List<ChatChannelPostResponse> items, String nextCursor)`; `nextCursor = null` khi hết.
* Bài đã xóa vẫn nằm trong danh sách dưới dạng "Bài viết đã bị thu hồi" (`deleted: true`, `title`/`postCategory`/`content`/`sharedPost` = `null`, `reactionCounts` rỗng).

**Sửa bài** `PATCH .../posts/{postId}` body `{ "title", "postCategory", "content" }` — chỉ tác giả; bài đã xóa → `409 CHANNEL_POST_DELETED`; đặt `editedAt`.

**Xóa bài** `DELETE .../posts/{postId}` — tác giả hoặc `OWNER` (Project Channel) / `ADMIN` (Global Channel). **Xóa mềm**: đặt `deletedAt`, `deletedBy`, giữ bản ghi. Trả `200` bản ghi dạng đã xóa. Xóa lại bài đã xóa → `200` idempotent.

### 4.5. React (`D16`)

* 6 loại cố định (`ChatPostReactionType`): `LIKE`, `HEART`, `LAUGH`, `WOW`, `SAD`, `ANGRY`.
* **Mỗi người 1 react trên 1 bài.** `PUT .../reactions/me` body `{ "reactionType": "HEART" }`: chưa có → tạo; có loại khác → thay; cùng loại → giữ nguyên (`200`). `DELETE .../reactions/me` → gỡ (`204`, không có cũng `204`).
* Không react được bài đã xóa (`409 CHANNEL_POST_DELETED`) hoặc Channel đã lưu trữ (`409 CHANNEL_ARCHIVED`).
* Response của `PUT` trả `{ "postId", "reactionCounts", "myReaction" }`.
* React tin nhắn DM/Group là phần **riêng của Khang**, không dùng chung dữ liệu, enum hay API với react bài.

### 4.6. Chia sẻ bài (`D16`)

`POST .../{channelId}/posts/{postId}/shares`:
```json
{
  "clientShareId": "bbbbbbbb-1111-4222-8333-444444444444",
  "targetRoomId": "c0ffee00-1111-4222-8333-555555555555",
  "comment": "Mọi người đọc bài này trước buổi review nhé"
}
```
* **Điều kiện & Quy tắc phạm vi chia sẻ (`Project` vs `Global`)**:
  * Caller phải là member `ACTIVE` của Channel gốc **và** của phòng đích. Không phải → `404 RESOURCE_NOT_FOUND`.
  * **Bài từ Project Channel (`projectId != null`)**: chỉ được chia sẻ sang **Channel hoặc Group thuộc cùng `projectId`**. Chia sẻ ra Global Channel, Global Group, DM hoặc Project khác bị chặn → **`400 VALIDATION_FAILED`**.
  * **Bài từ Global Channel (`projectId = null`)**: chia sẻ tự do tới bất kỳ phòng active nào caller là thành viên (Global/Project Channel, Global/Project Group, DM).
  * Bài gốc đã xóa → `409 CHANNEL_POST_DELETED`. Channel gốc đã lưu trữ → `409 CHANNEL_ARCHIVED`. Phòng đích đã lưu trữ → `409 CHANNEL_ARCHIVED` / `409 GROUP_ARCHIVED`. Project (gốc hoặc đích, nếu có) đã archive → `409 PROJECT_ARCHIVED`. Phòng đích là chính Channel gốc → `400 VALIDATION_FAILED`.
* `comment` tùy chọn, trim `0..5000` code points.
* **Không copy nội dung**, chỉ lưu tham chiếu `sharedPostId`:
  * Đích là **Channel** (Project hoặc Global) → Gia tạo bài mới trong `chat_channel_posts` với `sharedPostId = postId`, `content = comment` (được rỗng khi có `sharedPostId`), `clientPostId = clientShareId`.
  * Đích là **Group/DM** → Gia gọi hàm public của Khang `ChatMessageService.createSharedPostMessage(roomId, senderAccountId, clientMessageId = clientShareId, sharedPostId, comment)` để tạo tin trong `chat_messages` có `sharedPostId`.
* **Hiển thị bản xem trước** (`sharedPost`, tính theo **người xem**) do Gia cung cấp qua `ChatChannelPostPreviewQuery.resolvePreviews(Set<UUID> postIds, UUID viewerAccountId)`:
  * `AVAILABLE`: người xem là member `ACTIVE` của Channel gốc (và Project gốc nếu là Project Channel) → trả đầy đủ `channelId`, `projectId`, `channelName`, `authorDisplayName`, `authorAvatarUrl`, `postCategory`, `title`, `contentPreview` (`200` code points đầu), `createdAt` để FE dựng mini-post card kèm liên kết nhảy tới bài viết gốc.
  * `UNAVAILABLE`: người xem không có quyền vào Channel gốc → FE hiện "Bài viết không khả dụng"; mọi trường khác `null`.
  * `DELETED`: bài gốc đã xóa → **mọi người** thấy "Bài viết đã bị thu hồi"; mọi trường khác `null`.

---

## 5. Bảng Mã Lỗi

| HTTP | `errorCode` | Tình huống |
|---|---|---|
| `400` | `VALIDATION_FAILED` | Tên Channel rỗng/quá dài; `content`/`title`/`comment` sai độ dài; `clientPostId`/`clientShareId` không phải UUID; `size` ngoài `1..50`; cursor sai; tự xóa `OWNER`/`ADMIN` cuối cùng; xóa member Project đang `ACTIVE` khỏi Channel mặc định; chia sẻ vào chính Channel gốc; chia sẻ bài từ Project Channel ra ngoài Project hoặc sang DM. |
| `401` | `UNAUTHENTICATED` | Thiếu/hết hạn JWT hoặc tài khoản bị disabled. |
| `403` | `PROJECT_ACCESS_DENIED` | Thiếu quyền quản trị Channel (không phải `OWNER` ở Project Channel hoặc không phải `ADMIN` ở Global Channel khi tạo/xóa member/lưu trữ/xóa bài người khác); sửa bài của người khác. |
| `404` | `RESOURCE_NOT_FOUND` | Ngoài Project; chưa vào Channel; gọi nhầm Global Channel qua URL Project hoặc ngược lại; `channelId`/`postId`/`targetRoomId` không tồn tại hoặc caller không có quyền; thêm tài khoản ngoài Project hoặc bị disabled. |
| `409` | `PROJECT_ARCHIVED` | Project đã archive (mọi thao tác ghi trong Project Channel, kể cả khôi phục Channel). |
| `409` | `CHANNEL_ARCHIVED` / `GROUP_ARCHIVED` | Ghi vào Channel đã lưu trữ; chia sẻ từ/vào phòng đã lưu trữ. |
| `409` | `CHANNEL_POST_DELETED` | Sửa, react hoặc chia sẻ bài đã xóa. |
| `409` | `RESOURCE_CONFLICT` | Trùng tên Project Channel; cố lưu trữ Channel mặc định của Project; thêm member đã `ACTIVE`. |

---

## 6. Đồng Bộ Nền Tảng Dùng Chung Cho Default Channel & Global Channel

*(Các thay đổi bổ sung cần cập nhật tiếp vào Pha 0.5 / đầu Pha 1 sau khi duyệt docs này)*:
* **`project.contract` & `ProjectService`**: thêm `ProjectCreatedEvent` (khi tạo Project) và `ProjectMemberAddedEvent` (khi thêm/duyệt thành viên vào Project) để `ChatCoreEventListener` tự tạo & đồng bộ **Project Default Channel** (`isDefault = true`).
* **`ChatRoomDocument` & `ChatChannelDetailResponse`**: thêm `isDefault` (`defaultChannel` trên DTO); giữ `projectId` nullable cho Global Channel.
* **MongoDB Schema & Index**:
  * Thêm index `uq_chat_rooms_project_default` (`{ projectId: 1, roomType: 1 }`, partial `isDefault: true, projectId: { $type: "binData" }`).
  * Cập nhật `uq_chat_rooms_channel_name` partial filter thành `{ roomType: "CHANNEL", projectId: { $type: "binData" }, nameKey: { $type: "string" } }` để không chặn Global Channel đặt tên tự do.
  * Cho phép `projectId` nullable trong `$jsonSchema` của `chat_channel_posts` và `chat_channel_post_reactions`.
* **`ChatAccessPolicy`**: bổ sung kiểm tra quyền cho Global Channel (`requireGlobalChannelMember`, `requireGlobalChannelAdmin`) dựa theo `roomRole` trong `chat_room_members`.

---

## 7. Checklist Kiểm Thử

* **Unit / WebMvc (`*Test`)**:
  * [x] `ChatChannelPostValidatorTest`: trim, rỗng, `5.000` / `5.001` code points, `title` `200` / `201`, comment chia sẻ rỗng hợp lệ, cursor lỗi → `400`.
  * [x] `ChatChannelControllerTest`, `GlobalChatChannelControllerTest`, `ChatChannelPostControllerTest` (`standaloneSetup` MockMvc + `GlobalExceptionHandler`): status, `ErrorResponse`, validation, JWT principal.
* **Integration (`*IT`, PostgreSQL + MongoDB Testcontainers)**:
  * [x] `ChatChannelApiIT` (`F03`, `F04`) — Default Channel tự sync thành viên Project, chặn archive (`409`) & xóa tay member active (`400`), Project/Global Channel CRUD, phân quyền `OWNER`/`ADMIN`/`MEMBER`, lưu trữ/khôi phục idempotent, `409 PROJECT_ARCHIVED`.
  * [x] `ChatChannelPostApiIT` (`F05`) — Đăng bài, retry `clientPostId`, phân trang cursor, sửa/xóa mềm, 6 react, kiểm soát phạm vi chia sẻ (bài Project Channel chặn share ra Global/DM `400 VALIDATION_FAILED`; bài Global Channel share tự do vào Project Channel/DM) & preview `AVAILABLE` (`projectId`, `authorAvatarUrl`, `postCategory`, `createdAt`) / `UNAVAILABLE` / `DELETED` theo quyền người xem.
