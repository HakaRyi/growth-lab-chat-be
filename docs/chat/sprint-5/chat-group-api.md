# Đặc Tả API & Phân Quyền Group Chat (`F02` — `GOP-18..22`)

> **Phụ trách:** Luân (TV2) · **Reviewer:** Gia (TV3)  
> **Quyết định liên quan:** `D01, D02, D03, D07, D08, D09, D10, D11, D12, D13`  
> **Tham chiếu Shared Contract:** `chat-decisions-adr.md`, `chat-mongodb-schema.md`, `chat-rest-api-and-dto-contract.md`, `chat-dev-rules.md`

---

## 1. Phạm Vi & 3 Loại Group Chat (`GOP-18`, `GOP-19`)

Module hỗ trợ đầy đủ cả **Project Group** lẫn **Global / Standalone Group**, dùng chung cấu trúc API với 2 base path:

| Loại Group | Base URI | `projectId` | `isDefault` | Quy tắc thành viên |
| :--- | :--- | :---: | :---: | :--- |
| **Project Group** | `/api/v1/projects/{projectId}/chat-groups` | UUID Project | `false` | Tất cả thành viên phải là `ProjectMembership` `ACTIVE` & account `is_enabled = true` trong Project đó. |
| **Default Project Group** (`GOP-19`) | `/api/v1/projects/{projectId}/chat-groups` | UUID Project | `true` | Mỗi Project có đúng **1 Default Group** tự tạo khi Project khởi tạo, tự đồng bộ toàn bộ thành viên `ACTIVE` của Project (`Project OWNER` -> `Group ADMIN`). Không cho tự xóa thành viên còn `ACTIVE` trong Project. |
| **Global / Standalone Group** (`GOP-18`) | `/api/v1/chat/groups` | `null` | `false` | Thành viên là các account `is_enabled = true` bất kỳ trên toàn hệ thống Go. |

---

## 2. Xác Thực, Cô Lập Project & Quy Chuẩn Phản Hồi

* **Xác thực:** Yêu cầu JWT Bearer token hợp lệ. Backend lấy `actorAccountId` từ `AuthenticatedAccountResolver.requireAccountId(authentication)` — **tuyệt đối không** nhận ID người gọi từ body hay query parameter.
* **Kiểm tra Project & Account (`BR-CHAT-01`, `BR-CHAT-02`):**
  * Tài khoản phải đang `is_enabled = true` (`BR-ACC-03`).
  * Với **Project Group** (`projectId != null`): dùng `ProjectAccessService` kiểm tra caller có `ProjectMembership` trạng thái `ACTIVE`. Người ngoài Project hoặc không thuộc Group gọi vào trả **`404 RESOURCE_NOT_FOUND`** (`BR-AUTH-08`).
  * Với **Global Group** (`projectId == null`): không gắn Project; caller không phải thành viên `ACTIVE` của Group trả **`404 RESOURCE_NOT_FOUND`**.
  * Project đã archive (`projects.archived_at != null`) chỉ cho xem danh sách/lịch sử, mọi thao tác ghi trả **`409 PROJECT_ARCHIVED`**.
* **Định dạng thành công (`ApiResponse<T>`) & Lỗi (`ErrorResponse`):** Theo chuẩn thống nhất tại [chat-rest-api-and-dto-contract.md](./chat-rest-api-and-dto-contract.md) Mục 1.2 (`errorCode`).

---

## 3. Quy Tắc Nghiệp Vụ & Vòng Đời Group Chat (`BR-CHAT-05..08`, `GOP-18..22`)

### 3.1. Các quy tắc cốt lõi
1. **Số lượng thành viên tối thiểu `>= 3` khi tạo Group (`GOP-18`):**
   * Khi tạo Group mới (cả Project Group lẫn Global Group), tổng số thành viên `ACTIVE` ban đầu (bao gồm người tạo + `memberAccountIds` hợp lệ, đã loại trùng) **bắt buộc `>= 3`** (không cho tạo Group 2 người để không xung đột với DM 1:1). Nếu `< 3` -> trả **`400 VALIDATION_FAILED`**.
   * Một Project (hoặc cùng tập user ở Global) được phép tạo nhiều Group có cùng danh sách thành viên; mỗi Group có `roomId`, lịch sử và membership riêng (không dùng danh sách thành viên làm Unique Key).
   * Dùng header tùy chọn **`Idempotency-Key`** (lưu ở `chat_rooms.idempotencyKey`, khóa bởi `uq_chat_rooms_idempotency`) để chống tạo trùng khi client retry (`201 Created` lần đầu / `200 OK` nếu retry).
2. **Default Project Group & Trạng thái kích hoạt (`GOP-19`):**
   * Tự tạo đồng bộ khi Project mới được tạo (`ProjectCreatedEvent`) với `isDefault = true`, thêm toàn bộ `ProjectMembership` `ACTIVE` hiện có; khi có người mới vào Project (`ProjectMemberAddedEvent`) tự động thêm vào Default Group; khi bị xóa khỏi Project hoặc bị disable tài khoản thì thu hồi tương ứng.
   * **Trạng thái vòng đời (`ChatRoomStatus`):**
     * Dưới `3` thành viên `ACTIVE` lúc mới tạo -> `PENDING_ACTIVATION` (chưa mở gửi tin, chỉ đọc/xem thông tin phòng).
     * Đang `ACTIVE` mà số thành viên tụt xuống `< 3` (do xóa khỏi Project / disable tài khoản) -> `SUSPENDED_MIN_MEMBERS` (tạm khóa gửi tin, trả `409 RESOURCE_CONFLICT`).
     * Khi đủ `>= 3` thành viên `ACTIVE` trở lại -> hệ thống tự kích hoạt về `ACTIVE`.
   * Không cho người dùng tự xóa thành viên vẫn đang `ACTIVE` trong Project khỏi Default Group (`403` / `409`).
3. **Thêm thành viên & Chế độ phê duyệt (`GOP-20`, `D02`, `BR-CHAT-05`):**
   * Mọi thành viên `ACTIVE` trong Group đều thêm được người hợp lệ (cùng Project với Project Group; enabled bất kỳ với Global Group).
   * Group Admin có quyền bật/tắt `requireApproval` (mặc định `false`).
   * `requireApproval = false`: vào thẳng `status = ACTIVE`, phát WS `MEMBER_ADDED` tới phòng.
   * `requireApproval = true` (và người mời là `MEMBER` thường): vào `PENDING_APPROVAL`, phát WS `MEMBER_JOIN_REQUESTED` qua `/user/queue/chat.notifications` (`publishToUser`) tới các Group Admin đang `ACTIVE`. Thành viên `PENDING_APPROVAL` không được đọc lịch sử, gửi tin hay nhận event phòng. Chỉ Group Admin được `APPROVE` / `REJECT`.
4. **Quản trị Admin, Rời nhóm, Ngưỡng tối thiểu `>= 3` người & Lưu trữ Group (`GOP-21`, `D02`):**
   * Chỉ Group Admin (`roomRole = ADMIN`) được xóa thành viên khác (`403 PROJECT_ACCESS_DENIED` nếu thành viên thường gọi).
   * Nếu Admin duy nhất muốn rời nhóm (`members/me`) khi sau khi rời vẫn còn `>= 3` người -> bắt buộc gọi `POST .../admin-transfers` chuyển quyền trước (`400 ADMIN_TRANSFER_REQUIRED`).
   * **Chặn xóa/rời khi còn `< 3` thành viên `ACTIVE` (`GOP-21` AC 4):** Nếu xóa thành viên hoặc tự rời nhóm làm số thành viên `ACTIVE` còn lại `< 3` (tức nhóm đang có đúng `3` thành viên), hệ thống **từ chối thao tác** và trả **`409 RESOURCE_CONFLICT`**.
   * **Lưu trữ Group (`POST .../archive`):** Nếu không còn nhu cầu sử dụng nhóm 3 người, Group Admin gọi `POST .../archive` để chuyển Group thường sang **`ARCHIVED`** (`status = ARCHIVED`, `archivedAt = now()`, `archivedBy = actorAccountId`). Phòng giữ nguyên lịch sử trong DB ở chế độ chỉ đọc và khóa mọi thao tác ghi (`409 GROUP_ARCHIVED`). Default Project Group (`isDefault = true`) không được archive độc lập (`409 RESOURCE_CONFLICT`).
5. **Mất quyền & Lịch sử khi Re-join (`GOP-22`, `D03`, `D12`):**
   * Bị xóa khỏi Group (hoặc mất quyền Project): thu hồi WebSocket tức thì (`ACCESS_REVOKED`), mọi API lịch sử/tải bù trả `404 RESOURCE_NOT_FOUND`, dữ liệu lịch sử trong DB vẫn giữ nguyên.
   * **Vào Group lần đầu hoặc quay lại Group (`visibleFromSeq = null`):** theo `D03 = B`, mọi thành viên đã được mời/duyệt vào trạng thái `ACTIVE` đều **xem được toàn bộ lịch sử tin nhắn hiện có của nhóm**, kể cả khi rời nhóm / bị gỡ rồi vào lại nhiều lần (`REMOVED` -> `ACTIVE`). Trong lúc đang `REMOVED` hoặc `PENDING_APPROVAL` vẫn bị chặn hoàn toàn (`404`).
   * **Thu hồi tin nhắn (`GOP-21` / `GOP-23`):** Cả tác giả tin nhắn (`isOwn`) lẫn **Group Admin** (`ADMIN`) đều có quyền thu hồi tin nhắn trong Group Chat (`MESSAGE_REVOKED`).
   * **Thông báo sự kiện hệ thống trong luồng Group Chat:** Các thao tác `MEMBER_ADDED`, `MEMBER_JOINED_BY_LINK`, `MEMBER_APPROVED`, `MEMBER_LEFT`, `MEMBER_REMOVED`, `ADMIN_TRANSFERRED`, `GROUP_ARCHIVED` tự động ghi bản ghi hệ thống (`systemEventType`, `systemTargetAccountId`) vào `chat_messages` (migration Flamingock `_0004__AddSystemEventToMessagesChange`) và phát WS `MESSAGE_CREATED` để hiển thị dạng pill căn giữa theo ngôn ngữ `VI` ↔ `EN` (không cho sửa/thu hồi/trả lời/thả cảm xúc vào tin hệ thống).
6. **Badge chưa đọc & Tin nhắn (`D07`, `D13`, `BR-CHAT-08`, `BR-CHAT-12`):**
   * Thành viên mới vào phòng đã có sẵn lịch sử được khởi tạo `lastReadSeq = room.lastSeq`.
   * Sửa/thu hồi tin nhắn qua `/api/v1/chat/rooms/{roomId}/messages/**` giữ nguyên `seq`, soft-delete (`revoked: true`, `content: null`, `sharedPost: null`).

### 3.2. Ma trận phân quyền

| Thao tác | Group `ADMIN` | Group `MEMBER` | Member hợp lệ chưa vào Group | Ngoài Project / Disabled / Bị xóa |
|---|---|---|---|---|
| Tạo Group mới (`>= 3` member, `Idempotency-Key`) | **Được** (tự thành `ADMIN`) | **Được** (tự thành `ADMIN`) | **Được** | `404` *(Project Group)* / `401` |
| Xem danh sách Group mình tham gia | **Được** | **Được** | Chỉ thấy DS Group của mình | `404` *(Project Group)* |
| Xem chi tiết Group & lịch sử tin (`> visibleFromSeq`) | **Được** | **Được** | `404` | `404` |
| Đổi tên / mô tả / bật tắt `requireApproval` | **Được** | `403` | `404` | `404` |
| Thêm thành viên hợp lệ vào Group | **Được** | **Được** | `404` | `404` |
| Xem & Duyệt / Từ chối `join-requests` | **Được** | `403` | `404` | `404` |
| Xóa thành viên khác khỏi Group *(trừ Default Group; chặn `< 3` người)* | **Được** *(khi còn `>= 3` -> `204`; `< 3` -> `409`)* | `403` | `404` | `404` |
| Chuyển quyền Admin (`admin-transfers`) | **Được** | `403` | `404` | `404` |
| Tự rời Group (`members/me`) *(chặn `< 3` người -> `409`)* | **Được** *(ép transfer nếu là admin duy nhất & còn `>= 3`)* | **Được** *(khi còn `>= 3` -> `204`; `< 3` -> `409`)* | `404` | `404` |
| Lưu trữ Group (`archive`) *(trừ Default Group -> `409`)* | **Được** (`200`) | `403` | `404` | `404` |
| Gửi / Sửa / Thu hồi tin của chính mình | **Được** *(khi `ACTIVE`)* | **Được** *(khi `ACTIVE`)* | `404` | `404` |

---

## 4. Danh Sách Endpoints RESTful (`/api/v1`)

*(Thay `{base}` bằng `/api/v1/projects/{projectId}/chat-groups` cho **Project Group & Default Group**, hoặc `/api/v1/chat/groups` cho **Global / Standalone Group** `projectId = null`.)*

| Method | Endpoint | Mô tả | Status Thành công | WS Event phát ra |
|---|---|---|---|---|
| `POST` | `{base}` *(header tùy chọn `Idempotency-Key`)* | Tạo Group Chat mới (`>= 3` member `ACTIVE`) | `201` *(mới)* / `200` *(retry)* | `MEMBER_ADDED` |
| `GET` | `{base}?archived=false&page=0&size=20` | Danh sách Group của caller (`ChatRoomPageResponse`) | `200 OK` | — |
| `GET` | `{base}/{groupId}` | Chi tiết Group, trạng thái, danh sách thành viên `ACTIVE` & `unreadCount` | `200 OK` | — |
| `PATCH` | `{base}/{groupId}` | Đổi tên, mô tả hoặc bật/tắt `requireApproval` (Admin) | `200 OK` | — |
| `GET` | `{base}/{groupId}/join-preview` | Xem trước thông tin nhóm qua liên kết mời (không lộ tin nhắn) | `200 OK` | — |
| `POST` | `{base}/{groupId}/join` | Tự tham gia nhóm qua liên kết mời (`ACTIVE` nếu tắt duyệt; `PENDING_APPROVAL` nếu bật duyệt) | `201` / `202` | `MEMBER_ADDED` / `MEMBER_JOIN_REQUESTED` |
| `POST` | `{base}/{groupId}/members` | Thêm thành viên hợp lệ vào Group | `201 Created` / `202 Accepted` | `MEMBER_ADDED` / `MEMBER_JOIN_REQUESTED` |
| `GET` | `{base}/{groupId}/join-requests` | Xem danh sách chờ duyệt `PENDING_APPROVAL` (Admin) | `200 OK` | — |
| `PATCH` | `{base}/{groupId}/join-requests/{requestId}` | Duyệt (`APPROVE`) hoặc từ chối (`REJECT`) yêu cầu tham gia (Admin) | `200 OK` | `MEMBER_ADDED` *(nếu APPROVE)* |
| `DELETE` | `{base}/{groupId}/members/{accountId}` | Xóa thành viên khỏi Group (Admin; chặn `409` nếu còn `< 3`) | `204 No Content` | `MEMBER_REMOVED`, `ACCESS_REVOKED` |
| `POST` | `{base}/{groupId}/admin-transfers` | Chuyển quyền Group Admin cho thành viên `ACTIVE` khác | `200 OK` | `GROUP_ADMIN_TRANSFERRED` |
| `DELETE` | `{base}/{groupId}/members/me` | Tự rời khỏi Group Chat (chặn `409` nếu còn `< 3`) | `204 No Content` | `MEMBER_REMOVED`, `ACCESS_REVOKED` |
| `POST` | `{base}/{groupId}/archive` | Lưu trữ Group Chat sang chỉ đọc (`ARCHIVED`, Admin, trừ Default Group) | `200 OK` | — |
| `POST` | `/api/v1/chat/rooms/{roomId}/messages` | Gửi tin nhắn mới (kèm `clientMessageId` chống trùng) | `201` *(mới)* / `200` *(retry)* | `MESSAGE_CREATED` |
| `GET` | `/api/v1/chat/rooms/{roomId}/messages` | Đọc lịch sử (`?beforeSeq=...&limit=20`) hoặc tải bù (`?afterSeq=...&limit=20`), lọc `seq > visibleFromSeq` | `200 OK` | — |
| `GET` | `/api/v1/chat/rooms/{roomId}/messages/search` | Tìm kiếm tin nhắn chưa thu hồi theo từ khóa (`?q=...&limit=20`), lọc `seq > visibleFromSeq` | `200 OK` | — |
| `GET` | `/api/v1/chat/rooms/{roomId}/messages/links` | Danh sách link HTTP/HTTPS đã gửi trong phòng (`?limit=50`), bỏ qua tin đã thu hồi và lọc `seq > visibleFromSeq` | `200 OK` | — |
| `PATCH` | `/api/v1/chat/rooms/{roomId}/messages/{messageId}` | Sửa tin nhắn của chính mình | `200 OK` | `MESSAGE_UPDATED` |
| `DELETE` | `/api/v1/chat/rooms/{roomId}/messages/{messageId}` | Thu hồi tin nhắn 2 phía (soft-delete) | `200 OK` | `MESSAGE_REVOKED` |
| `PUT` | `/api/v1/chat/rooms/{roomId}/read-state` | Cập nhật `lastReadSeq` để xóa Badge chưa đọc & cập nhật trạng thái Đã xem | `200 OK` | `READ_STATE_UPDATED` |

---

## 5. Chi Tiết Request / Response Mẫu

### 5.1. Tạo Group Chat mới (`>= 3` thành viên tính cả người tạo)
* **Endpoint:** `POST /api/v1/projects/{projectId}/chat-groups` *(hoặc `POST /api/v1/chat/groups` cho Global Group)*
* **Header tùy chọn:** `Idempotency-Key: c8b2c4e1-51a0-4e33-b811-222222222222`
* **Request:**
```json
{
  "name": "Đội Backend Growth Lab",
  "description": "Nhóm trao đổi kỹ thuật Backend & MongoDB",
  "memberAccountIds": [
    "3b922f69-b07a-432a-9693-d9eb427a3fa2",
    "7c811e50-a112-4d90-8c12-4a8c129e01b5"
  ],
  "requireApproval": false
}
```
* **Response (`201 Created`, hoặc `200 OK` khi retry trùng `Idempotency-Key`):**
```json
{
  "success": true,
  "message": "Group created",
  "data": {
    "roomId": "7f4e9a10-2b88-4c11-9d2a-111111111111",
    "roomType": "GROUP",
    "projectId": "8507b3af-ded2-4e95-91a5-ebff980279e4",
    "defaultGroup": false,
    "status": "ACTIVE",
    "name": "Đội Backend Growth Lab",
    "description": "Nhóm trao đổi kỹ thuật Backend & MongoDB",
    "requireApproval": false,
    "lastSeq": 0,
    "lastReadSeq": 0,
    "unreadCount": 0,
    "archivedAt": null,
    "createdBy": "984f1171-0a47-4f48-8867-8b0eb6514d47",
    "createdAt": "2026-11-30T07:00:00Z",
    "members": []
  },
  "timestamp": "2026-11-30T07:00:00Z"
}
```

### 5.2. Thêm thành viên, Duyệt join-request, Chuyển quyền Admin, Rời nhóm & Lưu trữ
* **Thêm thành viên:** `POST {base}/{groupId}/members` -> `{ "accountId": "..." }` -> `201 Created` (`ACTIVE`) hoặc `202 Accepted` (`PENDING_APPROVAL`, gửi `MEMBER_JOIN_REQUESTED` tới Admin qua `/user/queue/chat.notifications`).
* **Duyệt / Từ chối:** `PATCH {base}/{groupId}/join-requests/{requestId}` -> `{ "decision": "APPROVE" | "REJECT" }` -> `200 OK`.
* **Chuyển quyền Admin:** `POST {base}/{groupId}/admin-transfers` -> `{ "newAdminAccountId": "..." }` -> `200 OK` (`ChatGroupDetailResponse`).
* **Rời nhóm:** `DELETE {base}/{groupId}/members/me` -> `204 No Content`. Nếu rời/xóa làm số thành viên `ACTIVE` còn lại `< 3` -> trả `409 RESOURCE_CONFLICT`; nếu là Admin duy nhất và sau khi rời vẫn còn `>= 3` người -> `400 ADMIN_TRANSFER_REQUIRED`.
* **Lưu trữ nhóm:** `POST {base}/{groupId}/archive` -> `200 OK` (`ChatGroupDetailResponse` với `status: "ARCHIVED"`). Chỉ Group Admin gọi được; Default Group trả `409 RESOURCE_CONFLICT`.

---

## 6. Bảng Mã Lỗi Chuẩn (`ErrorCode`)

| HTTP Status | `errorCode` | Tình huống phát sinh |
|---|---|---|
| `400` | `VALIDATION_FAILED` | Tạo Group có `< 3` thành viên `ACTIVE`, tên Group rỗng hoặc > `120` ký tự, mô tả > `500` ký tự, tin nhắn > `5.000` code points, `limit` ngoài `1..50`. |
| `400` | `ADMIN_TRANSFER_REQUIRED` | Group Admin duy nhất cố rời nhóm mà chưa chuyển quyền. |
| `401` | `UNAUTHENTICATED` | Thiếu hoặc JWT access token hết hạn / không hợp lệ. |
| `403` | `PROJECT_ACCESS_DENIED` | Thành viên thường cố đổi cấu hình Group, duyệt join-request, xóa thành viên khác, lưu trữ nhóm, hoặc sửa/thu hồi tin nhắn người khác; cố xóa thành viên `ACTIVE` khỏi Default Group. |
| `404` | `RESOURCE_NOT_FOUND` | Người gọi không phải active member của Project (với Project Group) hoặc chưa thuộc Group (bao gồm `REMOVED` / `PENDING_APPROVAL`). |
| `409` | `PROJECT_ARCHIVED` / `GROUP_ARCHIVED` / `RESOURCE_CONFLICT` | Project hoặc Group đã archive (read-only); xóa/rời làm nhóm còn `< 3` thành viên `ACTIVE` hoặc archive Default Group; Group đang `PENDING_ACTIVATION` / `SUSPENDED_MIN_MEMBERS`; thành viên đã `ACTIVE`/`PENDING_APPROVAL`; sửa/thu hồi tin nhắn đã thu hồi. |

---

## 7. Sơ Đồ Tuần Tự Minh Họa (Sequence Diagrams)

Các bản xuất `.pdf` lưu tại `docs/diagram/sequence_diagram/chat/`:
* `group_create_and_add_member_approval.pdf`
* `group_admin_transfer_and_leave.pdf`
* `ws_realtime_and_instant_revoke.pdf`
