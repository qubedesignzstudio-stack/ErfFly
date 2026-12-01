const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const DATABASE_ID = "ai-studio-android-erfmappe-3d327d13-65de-476c-9b6d-ad887e559761";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validErfPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    erfNumber: "ERF 1042",
    suburbOrLocation: "Bryanston Ext 7",
    notes: "Corner pegs verified",
    pins: [
      { label: "P1", latitude: -26.058, longitude: 28.021, accuracyMeters: 2.5, orderIndex: 0 },
      { label: "P2", latitude: -26.058, longitude: 28.0214, accuracyMeters: 3.1, orderIndex: 1 },
      { label: "P3", latitude: -26.0584, longitude: 28.0214, accuracyMeters: 2.8, orderIndex: 2 },
      { label: "P4", latitude: -26.0584, longitude: 28.021, accuracyMeters: 3.0, orderIndex: 3 },
    ],
    areaSqMeters: 1775.4,
    perimeterMeters: 168.8,
    pinCount: 4,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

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

test("Unauthenticated user cannot read or write ERF surveys", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore(DATABASE_ID);
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("erfs").get());
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("erfs")
      .doc("erf_1")
      .set(validErfPayload(ALICE_UID))
  );
});

test("Owner can create, list, update, and delete valid ERF surveys", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore(DATABASE_ID);
  const col = aliceDb.collection("users").doc(ALICE_UID).collection("erfs");

  await assertSucceeds(col.doc("erf_1").set(validErfPayload(ALICE_UID)));
  await assertSucceeds(col.get());
  await assertSucceeds(col.doc("erf_1").get());

  // Partial update mirroring ErfRepository.saveErf / updateErf
  await assertSucceeds(
    col.doc("erf_1").update({
      erfNumber: "ERF 1042-A",
      notes: "Updated north boundary peg",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(col.doc("erf_1").delete());
});

test("Rejects cross-user access, ghost fields, @DocumentId id field, immutable mutations, and future timestamps", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore(DATABASE_ID);
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore(DATABASE_ID);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("erfs").doc("erf_1").set(validErfPayload(ALICE_UID))
  );

  // Cross-user read/list/write/delete denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("erfs").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("erfs").doc("erf_1").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("erfs").doc("erf_1").update({ erfNumber: "HIJACKED" })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("erfs").doc("erf_1").delete());

  // Ghost field & DocumentId `id` field rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("erfs")
      .doc("erf_ghost")
      .set(validErfPayload(ALICE_UID, { isVerified: true }))
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("erfs")
      .doc("erf_with_id")
      .set(validErfPayload(ALICE_UID, { id: "erf_with_id" }))
  );

  // Immutable createdAt mutation rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("erfs")
      .doc("erf_1")
      .update({
        createdAt: new Date(Date.now() - 100),
        updatedAt: new Date(Date.now() - 100),
      })
  );

  // Future timestamp rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("erfs")
      .doc("erf_future")
      .set(validErfPayload(ALICE_UID, { createdAt: new Date(Date.now() + 60000) }))
  );

  // Mismatched pinCount rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("erfs")
      .doc("erf_mismatch")
      .set(validErfPayload(ALICE_UID, { pinCount: 2 }))
  );
});
