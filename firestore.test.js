const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";
const CHARLIE_UID = "charlie_uid_789";
const CHAT_ALICE_BOB = "alice_uid_123_bob_uid_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

function buildValidProfile(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    mataanId: "MT-ALICE123",
    displayName: "MATAAN User",
    username: "",
    email: "amina@example.com",
    bio: "Salam!",
    online: true,
    lastSeen: now,
    profileCompleted: false,
    showOnlineStatus: true,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function buildValidPublicProfile(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    mataanId: "MT-ALICE123",
    displayName: "MATAAN User",
    username: "",
    bio: "Salam!",
    online: true,
    lastSeen: now,
    showOnlineStatus: true,
    discoverable: true,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function buildValidChat(overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    participantIds: [ALICE_UID, BOB_UID],
    participantNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
    participantPhotos: { [ALICE_UID]: "", [BOB_UID]: "" },
    lastMessageText: "",
    lastMessageType: "NONE",
    lastMessageSenderId: "",
    unreadCounts: { [ALICE_UID]: 0, [BOB_UID]: 0 },
    typing: { [ALICE_UID]: false, [BOB_UID]: false },
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function buildValidMessage(senderId, overrides = {}) {
  const now = new Date(Date.now() - 1000);
  return {
    chatId: CHAT_ALICE_BOB,
    participantIds: [ALICE_UID, BOB_UID],
    senderId,
    messageType: "TEXT",
    text: "Salaam Bob!",
    deliveryState: "SENT",
    readBy: [senderId],
    reactions: {},
    deleted: false,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

test("Unauthenticated user cannot read or write users, publicProfiles, or chats", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("publicProfiles").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("chats").doc(CHAT_ALICE_BOB).get());
  await assertFails(unauthDb.collection("chats").doc(CHAT_ALICE_BOB).set(buildValidChat()));
});

test("Optional profile setup allows skipping username and setting default displayName", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(
      buildValidProfile(ALICE_UID, { createdAt: created, updatedAt: created, lastSeen: created })
    )
  );
  await assertSucceeds(
    aliceDb.collection("publicProfiles").doc(ALICE_UID).set(
      buildValidPublicProfile(ALICE_UID, { createdAt: created, updatedAt: created, lastSeen: created })
    )
  );

  // Skip username and keep default MATAAN User
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "MATAAN User",
      username: "",
      profileCompleted: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Bob can get Alice's publicProfile & mataanId reservation, cannot read private /users/Alice
  await assertSucceeds(
    aliceDb.collection("mataanIds").doc("MT-ALICE123").set({
      userId: ALICE_UID,
      mataanId: "MT-ALICE123",
      createdAt: created,
    })
  );
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertSucceeds(bobDb.collection("mataanIds").doc("MT-ALICE123").get());
  await assertSucceeds(bobDb.collection("publicProfiles").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
});

test("1-to-1 chat creation enforces stable chatId, participant membership, and blocks outsiders", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();

  // Bad chatId rejected (prevents duplicate mismatched conversations)
  await assertFails(
    aliceDb.collection("chats").doc("random_chat_id").set(buildValidChat())
  );

  // Valid deterministic chatId succeeds
  await assertSucceeds(
    aliceDb.collection("chats").doc(CHAT_ALICE_BOB).set(buildValidChat())
  );

  // Charlie cannot read, list, or update Alice & Bob's chat
  await assertFails(charlieDb.collection("chats").doc(CHAT_ALICE_BOB).get());
  await assertFails(
    charlieDb.collection("chats").where("participantIds", "array-contains", ALICE_UID).get()
  );
  await assertFails(
    charlieDb.collection("chats").doc(CHAT_ALICE_BOB).update({
      lastMessageText: "Intruder",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Alice and Bob can list their own chats
  await assertSucceeds(
    aliceDb.collection("chats").where("participantIds", "array-contains", ALICE_UID).get()
  );
  await assertSucceeds(
    bobDb.collection("chats").where("participantIds", "array-contains", BOB_UID).get()
  );
});

test("Messages enforce sender authenticity, participant queries, receipts, reactions, and own deletion", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();

  await assertSucceeds(aliceDb.collection("chats").doc(CHAT_ALICE_BOB).set(buildValidChat()));

  // Alice cannot impersonate Bob as senderId
  await assertFails(
    aliceDb
      .collection("chats")
      .doc(CHAT_ALICE_BOB)
      .collection("messages")
      .doc("msg_spoof")
      .set(buildValidMessage(BOB_UID))
  );

  // Charlie cannot inject message into Alice & Bob's chat
  await assertFails(
    charlieDb
      .collection("chats")
      .doc(CHAT_ALICE_BOB)
      .collection("messages")
      .doc("msg_charlie")
      .set(buildValidMessage(CHARLIE_UID))
  );

  // Alice sends a valid text message
  await assertSucceeds(
    aliceDb
      .collection("chats")
      .doc(CHAT_ALICE_BOB)
      .collection("messages")
      .doc("msg_1")
      .set(buildValidMessage(ALICE_UID))
  );

  // Bob queries messages with participantIds filter (unfiltered query rejected)
  await assertSucceeds(
    bobDb
      .collection("chats")
      .doc(CHAT_ALICE_BOB)
      .collection("messages")
      .where("participantIds", "array-contains", BOB_UID)
      .get()
  );
  await assertFails(
    bobDb.collection("chats").doc(CHAT_ALICE_BOB).collection("messages").get()
  );

  // Bob marks Alice's message as READ
  await assertSucceeds(
    bobDb
      .collection("chats")
      .doc(CHAT_ALICE_BOB)
      .collection("messages")
      .doc("msg_1")
      .update({
        deliveryState: "READ",
        readBy: [ALICE_UID, BOB_UID],
        updatedAt: new Date(Date.now() - 500),
      })
  );

  // Bob adds reaction
  await assertSucceeds(
    bobDb
      .collection("chats")
      .doc(CHAT_ALICE_BOB)
      .collection("messages")
      .doc("msg_1")
      .update({
        reactions: { [BOB_UID]: "👍" },
        updatedAt: new Date(Date.now() - 400),
      })
  );

  // Bob cannot delete Alice's message; Alice can soft-delete her own message
  await assertFails(
    bobDb
      .collection("chats")
      .doc(CHAT_ALICE_BOB)
      .collection("messages")
      .doc("msg_1")
      .delete()
  );
  await assertSucceeds(
    aliceDb
      .collection("chats")
      .doc(CHAT_ALICE_BOB)
      .collection("messages")
      .doc("msg_1")
      .update({
        deleted: true,
        text: "",
        updatedAt: new Date(Date.now() - 300),
      })
  );
});

test("Phone number registration allows exact lookup, blocks listing and hijacking", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(
      buildValidProfile(ALICE_UID, {
        phoneNumber: "+252615551234",
        createdAt: created,
        updatedAt: created,
        lastSeen: created,
      })
    )
  );

  await assertSucceeds(
    aliceDb.collection("phoneNumbers").doc("252615551234").set({
      userId: ALICE_UID,
      phoneDigits: "252615551234",
      createdAt: created,
    })
  );

  // Bob can look up Alice's UID by exact phone digits
  await assertSucceeds(bobDb.collection("phoneNumbers").doc("252615551234").get());

  // Bob cannot list/scrape all phoneNumbers or overwrite Alice's number
  await assertFails(bobDb.collection("phoneNumbers").get());
  await assertFails(bobDb.collection("phoneNumbers").doc("252615551234").delete());
});

