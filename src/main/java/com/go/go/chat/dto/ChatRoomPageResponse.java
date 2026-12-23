package com.go.go.chat.dto;

import java.util.List;

public record ChatRoomPageResponse<T>(
        List<T> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean first,
        boolean last) {
}
