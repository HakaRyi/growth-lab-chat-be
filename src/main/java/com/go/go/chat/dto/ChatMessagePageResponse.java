package com.go.go.chat.dto;

import com.go.go.chat.contract.ChatMessageResponse;
import java.util.List;

public record ChatMessagePageResponse(
        List<ChatMessageResponse> items,
        Long nextBeforeSeq,
        Long lastSeqInPage,
        boolean hasMore) {
}
