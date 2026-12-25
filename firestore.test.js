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
const ALICE_EMAIL = "alice@example.com";
const ALICE_WALLET_ID = "alice_wallet_auto_123";
const BOB_UID = "bob_uid_456";
const BOB_EMAIL = "bob@example.com";
const BOB_WALLET_ID = "bob_wallet_auto_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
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

test("Unauthenticated user cannot read or write any wallet collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("wallet").doc(ALICE_UID).collection("expenses").get());
  await assertFails(
    unauthDb.collection("wallet").doc(ALICE_UID).collection("expenses").doc("exp-1").set({
      category: "Groceries",
      name: "Indomaret",
      quantity: 1,
      unit: "pcs",
      amount: 47500,
      description: "",
      date: past,
      yearMonth: "2026-12",
      day: 6,
      updatedAt: past,
    })
  );
  await assertFails(unauthDb.collection("wallet").doc(ALICE_UID).collection("rules").get());
  await assertFails(unauthDb.collection("wallet").doc(ALICE_UID).collection("captures").get());
});

test("Authenticated user cannot read or write another user's wallet data", async () => {
  const past = new Date(Date.now() - 5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("wallet").doc(BOB_WALLET_ID).set({
      email: BOB_EMAIL,
      created_at: past.toISOString(),
    });
    await ctx.firestore().collection("wallet").doc(BOB_WALLET_ID).collection("expenses").doc("bob-exp").set({
      category: "Dining",
      name: "Warung",
      quantity: 1,
      unit: "pcs",
      amount: 25000,
      description: "",
      date: past,
      yearMonth: "2026-12",
      day: 6,
      type: "expense",
      status: "confirmed",
      source: "notif",
      updatedAt: past,
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true }).firestore();
  await assertFails(aliceDb.collection("wallet").doc(BOB_WALLET_ID).get());
  await assertFails(aliceDb.collection("wallet").where("email", "==", BOB_EMAIL).get());
  await assertFails(aliceDb.collection("wallet").doc(BOB_WALLET_ID).collection("expenses").get());
  await assertFails(aliceDb.collection("wallet").doc(BOB_WALLET_ID).collection("expenses").doc("bob-exp").get());
  await assertFails(
    aliceDb.collection("wallet").doc(BOB_WALLET_ID).collection("expenses").doc("bob-exp").update({
      category: "Hacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(aliceDb.collection("wallet").doc(BOB_WALLET_ID).collection("expenses").doc("bob-exp").delete());
});

test("Owner can create, list, partially update, and delete expenses and summaries", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true }).firestore();
  const past = new Date(Date.now() - 5000);
  await assertSucceeds(
    aliceDb.collection("wallet").doc(ALICE_WALLET_ID).set({
      email: ALICE_EMAIL,
      created_at: past.toISOString(),
    })
  );
  await assertSucceeds(aliceDb.collection("wallet").where("email", "==", ALICE_EMAIL).get());
  const expRef = aliceDb.collection("wallet").doc(ALICE_WALLET_ID).collection("expenses").doc("exp-uuid-1");
  const sumRef = aliceDb.collection("wallet").doc(ALICE_WALLET_ID).collection("summaries").doc("2026-12");

  await assertSucceeds(
    expRef.set({
      category: "Groceries",
      name: "Indomaret",
      quantity: 1,
      unit: "pcs",
      amount: 47500,
      description: "Milk and bread",
      date: past,
      yearMonth: "2026-12",
      day: 6,
      type: "expense",
      status: "pending",
      source: "notif",
      merchant: "Indomaret",
      paymentApp: "mybca",
      paymentId: "exp-uuid-1",
      captureId: "cap-uuid-1",
      updatedAt: past,
    })
  );

  await assertSucceeds(
    sumRef.set({
      totalAmount: 47500,
      categoryBreakdown: { Groceries: 47500 },
      expenseCount: 1,
      avgPerDay: 7916.67,
      updatedAt: past,
    })
  );

  // List queries matching Kotlin repositories succeed (including empty subcollection lists)
  await assertSucceeds(
    aliceDb.collection("wallet").doc(ALICE_WALLET_ID).collection("expenses").where("yearMonth", "==", "2026-12").get()
  );
  await assertSucceeds(
    aliceDb.collection("wallet").doc(ALICE_WALLET_ID).collection("expenses").where("status", "==", "pending").get()
  );

  // Partial update on category & status
  await assertSucceeds(
    expRef.update({
      category: "Snacks",
      status: "confirmed",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject shadow field injection & @DocumentId 'id' field
  await assertFails(
    expRef.update({
      ghostAdminFlag: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb.collection("wallet").doc(ALICE_WALLET_ID).collection("expenses").doc("exp-uuid-2").set({
      id: "exp-uuid-2",
      category: "Groceries",
      name: "Indomaret",
      quantity: 1,
      unit: "pcs",
      amount: 10000,
      description: "",
      date: past,
      yearMonth: "2026-12",
      day: 6,
      updatedAt: past,
    })
  );

  // Reject future updatedAt timestamp
  await assertFails(
    expRef.update({
      category: "Dining",
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  await assertSucceeds(expRef.delete());
});

test("Owner can manage captures, merchantMemory, rules, and places with immutability guards", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true }).firestore();
  const past = new Date(Date.now() - 5000);
  await assertSucceeds(
    aliceDb.collection("wallet").doc(ALICE_WALLET_ID).set({
      email: ALICE_EMAIL,
      created_at: past.toISOString(),
    })
  );

  const capRef = aliceDb.collection("wallet").doc(ALICE_WALLET_ID).collection("captures").doc("cap-uuid-1");
  await assertSucceeds(
    capRef.set({
      sourcePackage: "com.bca.mybca.omni.android",
      sbnKey: "0|com.bca.mybca.omni.android|101|null|1000",
      rawTitle: "myBCA",
      rawText: "You spent IDR 50,415.00 at account transfer",
      postedAt: past,
      createdAt: past,
      parserVersion: 1,
      parsedBy: "regex",
      parsed: {
        amount: 50415,
        currency: "IDR",
        merchantRaw: "account transfer",
        type: "transfer",
        confidence: 0.9,
      },
      status: "linked",
      expenseId: "exp-uuid-1",
    })
  );

  // Reject modifying immutable rawText on capture
  await assertFails(
    capRef.update({
      rawText: "Tampered text",
    })
  );

  // Valid capture status update
  await assertSucceeds(
    capRef.update({
      status: "duplicate",
      duplicateOf: "cap-uuid-0",
    })
  );

  const memRef = aliceDb.collection("wallet").doc(ALICE_WALLET_ID).collection("merchantMemory").doc("indomaret");
  await assertSucceeds(
    memRef.set({
      displayName: "Indomaret",
      category: "Groceries",
      count: 2,
      lastAmount: 47500,
      medianAmount: 45000,
      updatedAt: past,
    })
  );

  const ruleRef = aliceDb.collection("wallet").doc(ALICE_WALLET_ID).collection("rules").doc("rule-1");
  await assertSucceeds(
    ruleRef.set({
      name: "Haircut at Alfa Barbershop",
      enabled: true,
      priority: 1,
      stop: true,
      when: { merchantContains: "alfa barbershop" },
      then: { category: "Grooming", name: "Haircut", confirm: true },
      createdAt: past,
      updatedAt: past,
    })
  );

  // Reject mutating createdAt on rule update
  await assertFails(
    ruleRef.update({
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  const placeRef = aliceDb.collection("wallet").doc(ALICE_WALLET_ID).collection("places").doc("place-1");
  await assertSucceeds(
    placeRef.set({
      name: "Office Parking",
      lat: -6.2088,
      lng: 106.8456,
      radiusM: 80,
      defaultCategory: "Transport",
      createdAt: past,
      updatedAt: past,
    })
  );
});
