const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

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

test("Unauthenticated user cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("thoughts").get()
  );
  await assertFails(
    unauthDb.collection("community_posts").where("visibility", "==", "public").get()
  );
  await assertFails(
    unauthDb.collection("community_posts").doc("post_1").set({
      authorId: ALICE_UID,
      anonymousAlias: "Quiet Owl",
      title: "Unauth",
      content: "Should fail",
      tag: "mind",
      visibility: "public",
      resonanceCount: 0,
      commentCount: 0,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can create, update, list, and delete private thoughts; cross-user access denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  // Create profile
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      anonymousAlias: "Stoic Traveler",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Create thought mirroring Kotlin payload (no @DocumentId `id`, no null values)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("thoughts").doc("thought_1").set({
      userId: ALICE_UID,
      title: "Embracing uncertainty",
      content: "Listening to Marcus Aurelius while walking.",
      tag: "mind",
      mood: "calm",
      sharedAnonymously: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // List own thoughts (unfiltered subcollection query)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("thoughts").get()
  );

  // Update thought with Gemini analysis fields
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("thoughts").doc("thought_1").update({
      analysisTradition: "Stoicism",
      analysisInsight: "Acceptance aligns action with nature.",
      analysisQuestion: "What lies within your control today?",
      analysisPractice: "Take three quiet breaths before reacting.",
      analysisResources: ["Meditations - Marcus Aurelius"],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field / shadow update
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("thoughts").doc("thought_1").update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject immutable createdAt modification
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("thoughts").doc("thought_1").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject tampered future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("thoughts").doc("thought_2").set({
      userId: ALICE_UID,
      title: "Future thought",
      content: "Invalid timestamp",
      tag: "mind",
      sharedAnonymously: false,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Bob cannot read, list, update, or delete Alice's thoughts
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("thoughts").doc("thought_1").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("thoughts").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("thoughts").doc("thought_1").update({
      title: "Hijacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("thoughts").doc("thought_1").delete()
  );
});

test("Owner can manage personalized growth plans with milestones; cross-user access denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  const sampleMilestones = [
    {
      id: "milestone_0",
      phaseNumber: 1,
      phaseTitle: "Phase 1: Foundation",
      milestoneTitle: "Establish Morning Stillness",
      description: "Dedicate 5 minutes to mindful breathing before checking screens.",
      associatedPractice: "Morning 5-minute observation",
      completed: false,
    },
  ];

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("growth_plans").doc("current").set({
      userId: ALICE_UID,
      focusTheme: "Intentional Stillness",
      tradition: "Phenomenology & Mindfulness",
      synthesis: "You are noticing how attention shapes lived reality.",
      milestones: sampleMilestones,
      practiceTitles: ["Morning 5-minute observation", "Evening gratitude journal"],
      completedPractices: [],
      resources: ["The Phenomenology of Spirit | Hegel | Phenomenology | Deepens perception"],
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("growth_plans").doc("current").update({
      milestones: [
        {
          id: "milestone_0",
          phaseNumber: 1,
          phaseTitle: "Phase 1: Foundation",
          milestoneTitle: "Establish Morning Stillness",
          description: "Dedicate 5 minutes to mindful breathing before checking screens.",
          associatedPractice: "Morning 5-minute observation",
          completed: true,
        },
      ],
      completedPractices: ["Morning 5-minute observation"],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("growth_plans").doc("current").get()
  );
});

test("Community posts enforce visibility query, resonance, comments, and author-only delete", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("community_posts").doc("post_1").set({
      authorId: ALICE_UID,
      anonymousAlias: "Quiet Observer",
      title: "What you call delusion might be vision",
      content: "Exploring Schopenhauer on perception.",
      tag: "mind",
      analysisSnippet: "Schopenhauer reminds us each person's vision limits their world.",
      visibility: "public",
      resonanceCount: 0,
      commentCount: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Filtered query matching rule succeeds
  await assertSucceeds(
    bobDb.collection("community_posts").where("visibility", "==", "public").get()
  );

  // Unfiltered query on community_posts fails
  await assertFails(bobDb.collection("community_posts").get());

  // Bob can resonate (+1) and record resonance marker
  await assertSucceeds(
    bobDb.collection("community_posts").doc("post_1").collection("resonances").doc(BOB_UID).set({
      userId: BOB_UID,
      createdAt: new Date(Date.now() - 2000),
    })
  );
  await assertSucceeds(
    bobDb.collection("community_posts").doc("post_1").update({
      resonanceCount: 1,
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Bob cannot jump resonanceCount by +10 or edit Alice's content
  await assertFails(
    bobDb.collection("community_posts").doc("post_1").update({
      resonanceCount: 10,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    bobDb.collection("community_posts").doc("post_1").update({
      title: "Vandalized",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Bob can comment and increment commentCount
  await assertSucceeds(
    bobDb.collection("community_posts").doc("post_1").collection("comments").doc("comment_1").set({
      postId: "post_1",
      authorId: BOB_UID,
      anonymousAlias: "Athenian Pilgrim",
      body: "This resonates deeply with my morning walks.",
      visibility: "public",
      createdAt: new Date(Date.now() - 1500),
      updatedAt: new Date(Date.now() - 1500),
    })
  );
  await assertSucceeds(
    bobDb.collection("community_posts").doc("post_1").update({
      commentCount: 1,
      updatedAt: new Date(Date.now() - 1500),
    })
  );

  // Filtered comment query succeeds; unfiltered fails
  await assertSucceeds(
    aliceDb.collection("community_posts").doc("post_1").collection("comments").where("visibility", "==", "public").get()
  );
  await assertFails(
    aliceDb.collection("community_posts").doc("post_1").collection("comments").get()
  );

  // Bob cannot delete Alice's post; Alice can delete her own post
  await assertFails(bobDb.collection("community_posts").doc("post_1").delete());
  await assertSucceeds(aliceDb.collection("community_posts").doc("post_1").delete());
});
