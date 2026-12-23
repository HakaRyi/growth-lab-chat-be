package com.go.go.chat.contract;

import java.util.UUID;

public record ChatUnreadSummaryResponse(
        UUID accountId,
        long totalUnreadCount,
        int unreadRoomCount) {
}
