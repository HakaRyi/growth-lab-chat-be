package com.go.go.chat.service;

import com.go.go.chat.dto.ChatGifPageResponse;

/** Fetches trending and searched GIFs from GIPHY without exposing the server API key to clients. */
public interface ChatGifService {

    ChatGifPageResponse getTrending(Integer limit, Integer offset);

    ChatGifPageResponse search(String query, Integer limit, Integer offset);
}
