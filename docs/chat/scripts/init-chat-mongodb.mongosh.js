// =============================================================================
// Project Go — Chat Module MongoDB Initialization Script (MongoDB Compass / mongosh)
// =============================================================================
// Cách chạy trên MongoDB Compass:
//   1. Mở MongoDB Compass -> Connect vào cluster/local MongoDB của bạn.
//   2. Nhấn tab ">_MONGOSH" ở thanh dưới cùng của MongoDB Compass.
//   3. Paste toàn bộ nội dung file này vào shell và nhấn Enter (hoặc load('<path>')).
//   4. Nhấn nút Refresh (F5) ở sidebar bên trái để thấy database "growth_lab_chat"
//      cùng 6 collections, Validation rules ($jsonSchema) và 15 custom indexes (21 tổng gồm _id_).
//
// Script hoàn toàn idempotent: chạy lại nhiều lần không xóa dữ liệu hiện có.
// Khớp 100% với ChatMongoSchemaDefinitions.java & ChatMongoIndexInitializer.java.
// =============================================================================

const DB_NAME = "growth_lab_chat";
const chatDb = db.getSiblingDB(DB_NAME);

const contentOrSharedPostAnyOf = [
  {
    required: ["content"],
    properties: {
      content: { bsonType: "string", minLength: 1 }
    }
  },
  {
    required: ["sharedPostId"],
    properties: {
      sharedPostId: { bsonType: "binData" }
    }
  }
];

const validators = {
  chat_rooms: {
    $jsonSchema: {
      bsonType: "object",
      required: [
        "_id",
        "roomType",
        "isDefault",
        "requireApproval",
        "lastSeq",
        "createdBy",
        "createdAt",
        "updatedAt"
      ],
      properties: {
        _id: { bsonType: "binData" },
        roomType: { bsonType: "string", enum: ["DM", "GROUP", "CHANNEL"] },
        projectId: { bsonType: ["binData", "null"] },
        isDefault: { bsonType: "bool" },
        status: {
          bsonType: ["string", "null"],
          enum: ["ACTIVE", "PENDING_ACTIVATION", "SUSPENDED_MIN_MEMBERS", "ARCHIVED", null]
        },
        name: { bsonType: ["string", "null"], maxLength: 120 },
        nameKey: { bsonType: ["string", "null"], maxLength: 120 },
        description: { bsonType: ["string", "null"], maxLength: 500 },
        directKey: { bsonType: ["string", "null"] },
        requireApproval: { bsonType: "bool" },
        lastSeq: { bsonType: "number", minimum: 0 },
        idempotencyKey: { bsonType: ["string", "null"] },
        createdBy: { bsonType: "binData" },
        archivedAt: { bsonType: ["date", "null"] },
        archivedBy: { bsonType: ["binData", "null"] },
        createdAt: { bsonType: "date" },
        updatedAt: { bsonType: "date" }
      }
    }
  },
  chat_room_members: {
    $jsonSchema: {
      bsonType: "object",
      required: [
        "_id",
        "roomId",
        "accountId",
        "roomRole",
        "status",
        "addedBy",
        "lastReadSeq"
      ],
      properties: {
        _id: { bsonType: "binData" },
        roomId: { bsonType: "binData" },
        projectId: { bsonType: ["binData", "null"] },
        accountId: { bsonType: "binData" },
        roomRole: { bsonType: "string", enum: ["ADMIN", "MEMBER"] },
        status: { bsonType: "string", enum: ["ACTIVE", "PENDING_APPROVAL", "REMOVED"] },
        addedBy: { bsonType: "binData" },
        approvedBy: { bsonType: ["binData", "null"] },
        lastReadSeq: { bsonType: "number", minimum: 0 },
        visibleFromSeq: { bsonType: ["number", "null"], minimum: 0 },
        joinedAt: { bsonType: ["date", "null"] },
        removedAt: { bsonType: ["date", "null"] },
        removedBy: { bsonType: ["binData", "null"] }
      }
    }
  },
  chat_messages: {
    $jsonSchema: {
      bsonType: "object",
      required: [
        "_id",
        "roomId",
        "senderAccountId",
        "seq",
        "clientMessageId",
        "createdAt"
      ],
      properties: {
        _id: { bsonType: "binData" },
        roomId: { bsonType: "binData" },
        projectId: { bsonType: ["binData", "null"] },
        senderAccountId: { bsonType: "binData" },
        seq: { bsonType: "number", minimum: 1 },
        clientMessageId: { bsonType: "binData" },
        content: { bsonType: ["string", "null"] },
        sharedPostId: { bsonType: ["binData", "null"] },
        editedAt: { bsonType: ["date", "null"] },
        revokedAt: { bsonType: ["date", "null"] },
        revokedBy: { bsonType: ["binData", "null"] },
        createdAt: { bsonType: "date" }
      },
      anyOf: contentOrSharedPostAnyOf
    }
  },
  chat_room_counters: {
    $jsonSchema: {
      bsonType: "object",
      required: ["_id", "lastSeq"],
      properties: {
        _id: { bsonType: "binData" },
        lastSeq: { bsonType: "number", minimum: 0 }
      }
    }
  },
  chat_channel_posts: {
    $jsonSchema: {
      bsonType: "object",
      required: [
        "_id",
        "channelId",
        "authorAccountId",
        "clientPostId",
        "postCategory",
        "createdAt"
      ],
      properties: {
        _id: { bsonType: "binData" },
        channelId: { bsonType: "binData" },
        projectId: { bsonType: ["binData", "null"] },
        authorAccountId: { bsonType: "binData" },
        clientPostId: { bsonType: "binData" },
        title: { bsonType: ["string", "null"], maxLength: 200 },
        postCategory: { bsonType: "string", enum: ["ANNOUNCEMENT", "GENERAL"] },
        content: { bsonType: ["string", "null"] },
        sharedPostId: { bsonType: ["binData", "null"] },
        editedAt: { bsonType: ["date", "null"] },
        deletedAt: { bsonType: ["date", "null"] },
        deletedBy: { bsonType: ["binData", "null"] },
        createdAt: { bsonType: "date" }
      },
      anyOf: contentOrSharedPostAnyOf
    }
  },
  chat_channel_post_reactions: {
    $jsonSchema: {
      bsonType: "object",
      required: [
        "_id",
        "postId",
        "channelId",
        "accountId",
        "reactionType",
        "createdAt",
        "updatedAt"
      ],
      properties: {
        _id: { bsonType: "binData" },
        postId: { bsonType: "binData" },
        channelId: { bsonType: "binData" },
        projectId: { bsonType: ["binData", "null"] },
        accountId: { bsonType: "binData" },
        reactionType: {
          bsonType: "string",
          enum: ["LIKE", "HEART", "LAUGH", "WOW", "SAD", "ANGRY"]
        },
        createdAt: { bsonType: "date" },
        updatedAt: { bsonType: "date" }
      }
    }
  }
};

const existingCollections = new Set(chatDb.getCollectionNames());

for (const [collectionName, validator] of Object.entries(validators)) {
  if (!existingCollections.has(collectionName)) {
    chatDb.createCollection(collectionName, {
      validator,
      validationLevel: "strict",
      validationAction: "error"
    });
    print(`[CREATED] Collection '${collectionName}' with $jsonSchema validator.`);
  } else {
    try {
      chatDb.runCommand({
        collMod: collectionName,
        validator,
        validationLevel: "strict",
        validationAction: "error"
      });
      print(`[UPDATED] Collection '${collectionName}' validator refreshed via collMod.`);
    } catch (err) {
      print(`[WARN] Skipped collMod on '${collectionName}': ${err.message}`);
    }
  }
}

// Migrate legacy/outdated partial indexes on chat_rooms when upgrading an existing local/dev DB
try {
  const existingRoomIndexes = chatDb.chat_rooms.getIndexes();
  for (const idx of existingRoomIndexes) {
    if (idx.name === "uq_chat_rooms_channel_source_group") {
      chatDb.chat_rooms.dropIndex(idx.name);
      print("[MIGRATED] Dropped legacy index 'uq_chat_rooms_channel_source_group' from 'chat_rooms'.");
    } else if (
      idx.name === "uq_chat_rooms_channel_name" &&
      (!idx.partialFilterExpression || !idx.partialFilterExpression.projectId)
    ) {
      chatDb.chat_rooms.dropIndex(idx.name);
      print("[MIGRATED] Dropped previous 'uq_chat_rooms_channel_name' index to scope uniqueness by projectId.");
    }
  }
} catch (err) {
  print(`[WARN] Could not check/drop outdated room indexes: ${err.message}`);
}

// -----------------------------------------------------------------------------
// 15 Mandatory Custom Indexes (synced identically with ChatMongoIndexInitializer.java)
// -----------------------------------------------------------------------------

// 1-5: chat_rooms
chatDb.chat_rooms.createIndex(
  { directKey: 1 },
  {
    name: "uq_chat_rooms_dm_direct_key",
    unique: true,
    partialFilterExpression: { roomType: "DM" }
  }
);

chatDb.chat_rooms.createIndex(
  { projectId: 1, nameKey: 1 },
  {
    name: "uq_chat_rooms_channel_name",
    unique: true,
    partialFilterExpression: {
      roomType: "CHANNEL",
      projectId: { $type: "binData" },
      nameKey: { $type: "string" }
    }
  }
);

chatDb.chat_rooms.createIndex(
  { projectId: 1, roomType: 1 },
  {
    name: "uq_chat_rooms_project_default",
    unique: true,
    partialFilterExpression: {
      isDefault: true,
      projectId: { $type: "binData" }
    }
  }
);

chatDb.chat_rooms.createIndex(
  { createdBy: 1, idempotencyKey: 1 },
  {
    name: "uq_chat_rooms_idempotency",
    unique: true,
    partialFilterExpression: {
      idempotencyKey: { $type: "string" }
    }
  }
);

chatDb.chat_rooms.createIndex(
  { projectId: 1, roomType: 1, archivedAt: 1, updatedAt: -1 },
  { name: "ix_chat_rooms_project_type_archived" }
);

// 6-8: chat_room_members
chatDb.chat_room_members.createIndex(
  { roomId: 1, accountId: 1 },
  {
    name: "uq_chat_room_members_room_account",
    unique: true
  }
);

chatDb.chat_room_members.createIndex(
  { accountId: 1, status: 1, projectId: 1 },
  { name: "ix_chat_room_members_account_status" }
);

chatDb.chat_room_members.createIndex(
  { roomId: 1, status: 1 },
  { name: "ix_chat_room_members_room_status" }
);

// 9-11: chat_messages
chatDb.chat_messages.createIndex(
  { roomId: 1, seq: 1 },
  {
    name: "uq_chat_messages_room_seq",
    unique: true
  }
);

chatDb.chat_messages.createIndex(
  { roomId: 1, clientMessageId: 1 },
  {
    name: "uq_chat_messages_room_client_msg",
    unique: true
  }
);

chatDb.chat_messages.createIndex(
  { roomId: 1, seq: -1 },
  { name: "ix_chat_messages_room_seq_desc" }
);

// 12-13: chat_channel_posts
chatDb.chat_channel_posts.createIndex(
  { channelId: 1, clientPostId: 1 },
  {
    name: "uq_chat_channel_posts_client_post",
    unique: true
  }
);

chatDb.chat_channel_posts.createIndex(
  { channelId: 1, createdAt: -1, _id: -1 },
  { name: "ix_chat_channel_posts_channel_created_desc" }
);

// 14-15: chat_channel_post_reactions
chatDb.chat_channel_post_reactions.createIndex(
  { postId: 1, accountId: 1 },
  {
    name: "uq_chat_channel_post_reactions_post_account",
    unique: true
  }
);

chatDb.chat_channel_post_reactions.createIndex(
  { postId: 1, reactionType: 1 },
  { name: "ix_chat_channel_post_reactions_post_type" }
);

// Verification Summary
print("\n=== Chat MongoDB Schema Verification ===");
for (const name of Object.keys(validators)) {
  const indexes = chatDb.getCollection(name).getIndexes().map((i) => i.name);
  print(`- ${DB_NAME}.${name}: indexes=${indexes.length} -> [${indexes.join(", ")}]`);
}
