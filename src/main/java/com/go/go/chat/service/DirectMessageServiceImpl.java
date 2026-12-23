package com.go.go.chat.service;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.contract.ChatRoomLastActivityResponse;
import com.go.go.chat.dto.ChatRoomPageResponse;
import com.go.go.chat.dto.DirectMessageOpenRequest;
import com.go.go.chat.dto.DirectMessageRoomResponse;
import com.go.go.chat.entities.ChatRoomCounterDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.common.ErrorCode;
import com.go.go.exception.FieldValidationException;
import com.go.go.exception.ResourceNotFoundException;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

/** Manages idempotent creation and lookup of 1:1 direct message and self-chat rooms. */
@Slf4j
@Service
@RequiredArgsConstructor
public class DirectMessageServiceImpl implements DirectMessageService {

    private static final int MIN_LIST_SIZE = 1;
    private static final int MAX_LIST_SIZE = 50;
    private static final int MAX_CANDIDATE_LIMIT = 20;

    private final ChatAccessPolicy chatAccessPolicy;
    private final AccountQueryService accountQueryService;
    private final ChatRoomRepository chatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final ChatLastActivityService chatLastActivityService;
    private final MongoTemplate mongoTemplate;
    private final ChatMetrics chatMetrics;

    /**
     * Opens an existing 1:1 DM or self-chat room, or creates one atomically on first access.
     * Handles concurrent open calls on the same pair via the partial unique {@code directKey} index.
     */
    @Override
    public OpenDirectMessageResult openOrCreateDirectMessage(
            UUID callerAccountId, DirectMessageOpenRequest request) {
        chatAccessPolicy.requireEnabledCaller(callerAccountId);

        UUID effectiveTargetId = (request == null || request.targetAccountId() == null)
                ? callerAccountId
                : request.targetAccountId();
        boolean isSelfChat = effectiveTargetId.equals(callerAccountId);
        if (!isSelfChat) {
            chatAccessPolicy.requireEnabledDmTarget(effectiveTargetId);
        }

        AccountSummary peerAccount = accountQueryService
                .findEnabledAccount(effectiveTargetId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.ACCOUNT_NOT_FOUND, "Target account was not found"));

        String directKey = ChatRoomDocument.buildDirectKey(callerAccountId, effectiveTargetId);
        Optional<ChatRoomDocument> existingOpt = chatRoomRepository.findByDirectKey(directKey);
        if (existingOpt.isPresent()) {
            ChatRoomDocument existingRoom = existingOpt.get();
            ChatRoomMemberDocument callerMember = ensureActiveMember(
                    existingRoom.getId(), callerAccountId, callerAccountId, existingRoom.getCreatedAt());
            long peerLastReadSeq = resolvePeerLastReadSeq(
                    existingRoom.getId(), effectiveTargetId, callerMember, isSelfChat);
            Map<UUID, ChatRoomDocument.LastActivity> visibleActivities =
                    chatLastActivityService.resolveVisibleLastActivities(
                            List.of(existingRoom), Map.of(existingRoom.getId(), callerMember), callerAccountId);
            ChatRoomDocument.LastActivity visibleActivity = visibleActivities.get(existingRoom.getId());
            Map<UUID, AccountSummary> accountsById = new HashMap<>();
            if (peerAccount != null) {
                accountsById.put(peerAccount.accountId(), peerAccount);
            }
            if (visibleActivity != null
                    && visibleActivity.getSenderAccountId() != null
                    && !accountsById.containsKey(visibleActivity.getSenderAccountId())) {
                accountsById.putAll(
                        accountQueryService.findAccountSummariesByIds(Set.of(visibleActivity.getSenderAccountId())));
            }
            return new OpenDirectMessageResult(
                    toResponse(
                            existingRoom,
                            callerMember,
                            isSelfChat,
                            peerAccount,
                            peerLastReadSeq,
                            accountsById,
                            visibleActivity),
                    false);
        }

        return createNewRoomWithRaceFallback(
                callerAccountId, effectiveTargetId, isSelfChat, directKey, peerAccount);
    }

    /**
     * Lists the caller's active 1:1 DM and self-chat rooms ordered by most recent activity
     * ({@code updatedAt DESC}), resolving peer account summaries in a single batch query.
     */
    @Override
    public ChatRoomPageResponse<DirectMessageRoomResponse> listDirectMessages(
            UUID callerAccountId, int page, int size) {
        chatAccessPolicy.requireEnabledCaller(callerAccountId);
        if (page < 0) {
            throw new FieldValidationException("page", "page must be greater than or equal to 0");
        }
        if (size < MIN_LIST_SIZE || size > MAX_LIST_SIZE) {
            throw new FieldValidationException("size", "size must be between 1 and 50");
        }

        List<ChatRoomMemberDocument> callerMembers = chatRoomMemberRepository
                .findByAccountIdAndStatusAndProjectId(callerAccountId, ChatMemberStatus.ACTIVE, null);
        if (callerMembers.isEmpty()) {
            return emptyPage(page, size, 0L);
        }

        Map<UUID, ChatRoomMemberDocument> callerMemberByRoomId = callerMembers.stream()
                .collect(Collectors.toMap(ChatRoomMemberDocument::getRoomId, Function.identity(), (a, b) -> a));
        Criteria dmRoomCriteria = Criteria.where("_id")
                .in(callerMemberByRoomId.keySet())
                .and("roomType")
                .is(ChatRoomType.DM);

        long totalElements = mongoTemplate.count(Query.query(dmRoomCriteria), ChatRoomDocument.class);
        if (totalElements == 0 || (long) page * size >= totalElements) {
            return emptyPage(page, size, totalElements);
        }

        Query pageQuery = Query.query(dmRoomCriteria)
                .with(Sort.by(Sort.Order.desc("updatedAt"), Sort.Order.desc("_id")))
                .with(PageRequest.of(page, size));
        List<ChatRoomDocument> pageRooms = mongoTemplate.find(pageQuery, ChatRoomDocument.class);
        if (pageRooms.isEmpty()) {
            return emptyPage(page, size, totalElements);
        }

        List<UUID> pageRoomIds = pageRooms.stream().map(ChatRoomDocument::getId).toList();
        List<ChatRoomMemberDocument> pageMembers = mongoTemplate.find(
                Query.query(Criteria.where("roomId").in(pageRoomIds).and("status").is(ChatMemberStatus.ACTIVE)),
                ChatRoomMemberDocument.class);
        Map<UUID, List<ChatRoomMemberDocument>> membersByRoomId = pageMembers.stream()
                .collect(Collectors.groupingBy(ChatRoomMemberDocument::getRoomId));

        Map<UUID, UUID> peerIdByRoomId = new HashMap<>(pageRooms.size());
        Set<UUID> peerAccountIds = new HashSet<>(pageRooms.size());
        for (ChatRoomDocument room : pageRooms) {
            UUID peerId = resolvePeerAccountId(
                    callerAccountId, membersByRoomId.getOrDefault(room.getId(), List.of()));
            peerIdByRoomId.put(room.getId(), peerId);
            peerAccountIds.add(peerId);
        }

        Map<UUID, ChatRoomDocument.LastActivity> visibleActivities =
                chatLastActivityService.resolveVisibleLastActivities(
                        pageRooms, callerMemberByRoomId, callerAccountId);
        peerAccountIds.addAll(
                ChatLastActivityService.collectLastActivitySenderIdsFromActivities(visibleActivities.values()));
        Map<UUID, AccountSummary> summariesById = accountQueryService.findAccountSummariesByIds(peerAccountIds);
        List<DirectMessageRoomResponse> items = pageRooms.stream()
                .map(room -> {
                    UUID peerId = peerIdByRoomId.get(room.getId());
                    boolean isSelfChat = callerAccountId.equals(peerId);
                    ChatRoomMemberDocument callerMember = callerMemberByRoomId.get(room.getId());
                    long peerLastReadSeq = isSelfChat
                            ? callerMember.getLastReadSeq()
                            : membersByRoomId.getOrDefault(room.getId(), List.of()).stream()
                                    .filter(m -> peerId.equals(m.getAccountId()))
                                    .mapToLong(ChatRoomMemberDocument::getLastReadSeq)
                                    .findFirst()
                                    .orElse(0L);
                    return toResponse(
                            room,
                            callerMember,
                            isSelfChat,
                            summariesById.get(peerId),
                            peerLastReadSeq,
                            summariesById,
                            visibleActivities.get(room.getId()));
                })
                .toList();

        int totalPages = computeTotalPages(totalElements, size);
        return new ChatRoomPageResponse<>(
                items, page, size, totalElements, totalPages, page == 0, page >= totalPages - 1);
    }

    /**
     * Searches enabled accounts across the entire system that the caller can start a 1:1 DM with,
     * independent of project membership.
     */
    @Override
    public List<AccountSummary> searchDirectMessageTargets(
            UUID callerAccountId, String query, int limit) {
        chatAccessPolicy.requireEnabledCaller(callerAccountId);
        if (limit < MIN_LIST_SIZE || limit > MAX_CANDIDATE_LIMIT) {
            throw new FieldValidationException("limit", "limit must be between 1 and 20");
        }
        return accountQueryService.searchEnabledAccounts(query, callerAccountId, limit);
    }

    private UUID resolvePeerAccountId(UUID callerAccountId, List<ChatRoomMemberDocument> members) {
        return members.stream()
                .map(ChatRoomMemberDocument::getAccountId)
                .filter(accountId -> accountId != null && !accountId.equals(callerAccountId))
                .findFirst()
                .orElse(callerAccountId);
    }

    private ChatRoomPageResponse<DirectMessageRoomResponse> emptyPage(int page, int size, long totalElements) {
        int totalPages = computeTotalPages(totalElements, size);
        boolean first = page == 0;
        boolean last = totalPages == 0 || page >= totalPages - 1;
        return new ChatRoomPageResponse<>(List.of(), page, size, totalElements, totalPages, first, last);
    }

    private int computeTotalPages(long totalElements, int size) {
        return totalElements == 0 ? 0 : (int) ((totalElements + size - 1) / size);
    }

    private OpenDirectMessageResult createNewRoomWithRaceFallback(
            UUID callerAccountId,
            UUID effectiveTargetId,
            boolean isSelfChat,
            String directKey,
            AccountSummary peerAccount) {
        Instant now = Instant.now();
        ChatRoomDocument newRoom = buildNewDmRoom(callerAccountId, directKey, now);
        try {
            ChatRoomDocument savedRoom = chatRoomRepository.save(newRoom);
            ensureCounterInitialized(savedRoom.getId());
            ChatRoomMemberDocument callerMember = ensureActiveMember(
                    savedRoom.getId(), callerAccountId, callerAccountId, now);
            if (!isSelfChat) {
                ensureActiveMember(savedRoom.getId(), effectiveTargetId, callerAccountId, now);
            }
            long peerLastReadSeq = isSelfChat ? callerMember.getLastReadSeq() : 0L;
            return new OpenDirectMessageResult(
                    toResponse(savedRoom, callerMember, isSelfChat, peerAccount, peerLastReadSeq), true);
        } catch (DuplicateKeyException ex) {
            log.debug("Concurrent DM room creation detected for directKey={}, returning existing room", directKey);
            ChatRoomDocument existingRoom = chatRoomRepository
                    .findByDirectKey(directKey)
                    .orElseThrow(() -> ex);
            ChatRoomMemberDocument callerMember = ensureActiveMember(
                    existingRoom.getId(), callerAccountId, callerAccountId, existingRoom.getCreatedAt());
            long peerLastReadSeq = resolvePeerLastReadSeq(
                    existingRoom.getId(), effectiveTargetId, callerMember, isSelfChat);
            Map<UUID, ChatRoomDocument.LastActivity> visibleActivities =
                    chatLastActivityService.resolveVisibleLastActivities(
                            List.of(existingRoom), Map.of(existingRoom.getId(), callerMember), callerAccountId);
            ChatRoomDocument.LastActivity visibleActivity = visibleActivities.get(existingRoom.getId());
            Map<UUID, AccountSummary> accountsById = new HashMap<>();
            if (peerAccount != null) {
                accountsById.put(peerAccount.accountId(), peerAccount);
            }
            if (visibleActivity != null
                    && visibleActivity.getSenderAccountId() != null
                    && !accountsById.containsKey(visibleActivity.getSenderAccountId())) {
                accountsById.putAll(
                        accountQueryService.findAccountSummariesByIds(Set.of(visibleActivity.getSenderAccountId())));
            }
            return new OpenDirectMessageResult(
                    toResponse(
                            existingRoom,
                            callerMember,
                            isSelfChat,
                            peerAccount,
                            peerLastReadSeq,
                            accountsById,
                            visibleActivity),
                    false);
        } catch (DataAccessException ex) {
            chatMetrics.incrementDbWriteError("dm_open");
            throw ex;
        }
    }

    private ChatRoomDocument buildNewDmRoom(UUID callerAccountId, String directKey, Instant now) {
        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(UUID.randomUUID());
        room.setRoomType(ChatRoomType.DM);
        room.setProjectId(null);
        room.setDirectKey(directKey);
        room.setRequireApproval(false);
        room.setLastSeq(0L);
        room.setCreatedBy(callerAccountId);
        room.setCreatedAt(now);
        room.setUpdatedAt(now);
        return room;
    }

    private void ensureCounterInitialized(UUID roomId) {
        ChatRoomCounterDocument counter = new ChatRoomCounterDocument();
        counter.setRoomId(roomId);
        counter.setLastSeq(0L);
        try {
            mongoTemplate.insert(counter);
        } catch (DuplicateKeyException ignored) {
            // Concurrent initializer or sequence allocator already created the counter document.
        }
    }

    private ChatRoomMemberDocument ensureActiveMember(
            UUID roomId, UUID accountId, UUID addedBy, Instant joinedAt) {
        Optional<ChatRoomMemberDocument> existing = chatRoomMemberRepository.findByRoomIdAndAccountId(roomId, accountId);
        if (existing.isPresent()) {
            return existing.get();
        }
        ChatRoomMemberDocument member = new ChatRoomMemberDocument();
        member.setId(UUID.randomUUID());
        member.setRoomId(roomId);
        member.setProjectId(null);
        member.setAccountId(accountId);
        member.setRoomRole(ChatRoomRole.MEMBER);
        member.setStatus(ChatMemberStatus.ACTIVE);
        member.setAddedBy(addedBy);
        member.setLastReadSeq(0L);
        member.setJoinedAt(joinedAt != null ? joinedAt : Instant.now());
        try {
            return chatRoomMemberRepository.save(member);
        } catch (DuplicateKeyException ex) {
            return chatRoomMemberRepository
                    .findByRoomIdAndAccountId(roomId, accountId)
                    .orElseThrow(() -> ex);
        }
    }

    private long resolvePeerLastReadSeq(
            UUID roomId, UUID effectiveTargetId, ChatRoomMemberDocument callerMember, boolean isSelfChat) {
        if (isSelfChat) {
            return callerMember.getLastReadSeq();
        }
        return chatRoomMemberRepository
                .findByRoomIdAndAccountId(roomId, effectiveTargetId)
                .map(ChatRoomMemberDocument::getLastReadSeq)
                .orElse(0L);
    }

    private DirectMessageRoomResponse toResponse(
            ChatRoomDocument room,
            ChatRoomMemberDocument callerMember,
            boolean isSelfChat,
            AccountSummary peerAccount,
            long peerLastReadSeq) {
        Map<UUID, AccountSummary> accountsById =
                peerAccount != null ? Map.of(peerAccount.accountId(), peerAccount) : Map.of();
        return toResponse(
                room,
                callerMember,
                isSelfChat,
                peerAccount,
                peerLastReadSeq,
                accountsById,
                room.getLastActivity());
    }

    private DirectMessageRoomResponse toResponse(
            ChatRoomDocument room,
            ChatRoomMemberDocument callerMember,
            boolean isSelfChat,
            AccountSummary peerAccount,
            long peerLastReadSeq,
            Map<UUID, AccountSummary> accountsById,
            ChatRoomDocument.LastActivity visibleLastActivity) {
        return new DirectMessageRoomResponse(
                room.getId(),
                room.getRoomType().name(),
                isSelfChat,
                room.getDirectKey(),
                peerAccount,
                room.getLastSeq(),
                callerMember.getLastReadSeq(),
                peerLastReadSeq,
                callerMember.computeUnreadCount(room.getLastSeq()),
                room.getCreatedAt(),
                room.getUpdatedAt(),
                ChatLastActivityService.toLastActivityResponse(visibleLastActivity, accountsById),
                callerMember.isMuted());
    }
}
