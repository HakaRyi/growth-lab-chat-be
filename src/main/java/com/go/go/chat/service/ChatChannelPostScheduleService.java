package com.go.go.chat.service;

/** Scheduled post processor contract for {@code chat_channel_posts} ({@code US-CHAT-V2-19}). */
public interface ChatChannelPostScheduleService {

    /**
     * Claims and processes up to {@code app.chat.channel.schedule.batch-size} due scheduled posts.
     *
     * @return count of posts published during this batch
     */
    int processDueScheduledPosts();
}
