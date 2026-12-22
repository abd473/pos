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

const validProduct = (uid, now) => ({
  userId: uid,
  name: "قهوة عربية فاخرة",
  sku: "COF-001",
  category: "مشروبات",
  unit: "علبة",
  price: 45.0,
  cost: 28.0,
  stockQty: 25,
  lowStockThreshold: 5,
  active: true,
  createdAt: now,
  updatedAt: now,
});

const validSale = (uid, now) => ({
  userId: uid,
  invoiceNumber: "INV-0001",
  items: [
    {
      productId: "prod_1",
      name: "قهوة عربية فاخرة",
      sku: "COF-001",
      unit: "علبة",
      unitPrice: 45.0,
      unitCost: 28.0,
      qty: 2,
      lineTotal: 90.0,
    },
  ],
  subtotal: 90.0,
  discountAmount: 5.0,
  taxRate: 15.0,
  taxAmount: 12.75,
  total: 97.75,
  costTotal: 56.0,
  paidAmount: 100.0,
  changeAmount: 2.25,
  paymentMethod: "CASH",
  status: "COMPLETED",
  customerName: "أحمد",
  createdAt: now,
  updatedAt: now,
});

const validSettings = (uid, now) => ({
  userId: uid,
  storeName: "متجر نقطة برو",
  storeTagline: "أفضل جودة وأسرع خدمة",
  currency: "ر.س",
  defaultTaxRate: 15.0,
  paperWidthMm: 80,
  nextInvoiceSeq: 1,
  receiptFooter: "شكراً لزيارتكم!",
  createdAt: now,
  updatedAt: now,
});

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/products`).get());
  await assertFails(unauthDb.doc(`users/${ALICE_UID}/products/p1`).set(validProduct(ALICE_UID, now)));
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/sales`).get());
  await assertFails(unauthDb.doc(`users/${ALICE_UID}/settings/store`).get());
});

test("Owner can CRUD products; cross-user and shadow fields denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(aliceDb.doc(`users/${ALICE_UID}/products/prod_1`).set(validProduct(ALICE_UID, now)));
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/products`).get());

  // Cross-user read & write denied
  await assertFails(bobDb.doc(`users/${ALICE_UID}/products/prod_1`).get());
  await assertFails(bobDb.doc(`users/${ALICE_UID}/products/prod_1`).update({ stockQty: 0, updatedAt: now }));

  // Partial update allowed
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/products/prod_1`).update({
      stockQty: 20,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject negative stockQty, extra @DocumentId id key, future timestamp, immutable createdAt change
  await assertFails(aliceDb.doc(`users/${ALICE_UID}/products/prod_1`).update({ stockQty: -1, updatedAt: new Date(Date.now() - 500) }));
  await assertFails(aliceDb.doc(`users/${ALICE_UID}/products/prod_2`).set({ ...validProduct(ALICE_UID, now), id: "prod_2" }));
  await assertFails(aliceDb.doc(`users/${ALICE_UID}/products/prod_3`).set(validProduct(ALICE_UID, new Date(Date.now() + 60000))));
  await assertFails(aliceDb.doc(`users/${ALICE_UID}/products/prod_1`).update({ createdAt: new Date(Date.now() - 500), updatedAt: new Date(Date.now() - 500) }));

  await assertSucceeds(aliceDb.doc(`users/${ALICE_UID}/products/prod_1`).delete());
});

test("Sales create, terminal refund lock, and delete denial", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(aliceDb.doc(`users/${ALICE_UID}/sales/sale_1`).set(validSale(ALICE_UID, now)));
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/sales`).get());

  // Refund transition allowed
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/sales/sale_1`).update({
      status: "REFUNDED",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Terminal state lock: cannot revert REFUNDED -> COMPLETED
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/sales/sale_1`).update({
      status: "COMPLETED",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Sales cannot be deleted
  await assertFails(aliceDb.doc(`users/${ALICE_UID}/sales/sale_1`).delete());

  // Invalid payment method or empty items rejected
  await assertFails(aliceDb.doc(`users/${ALICE_UID}/sales/sale_2`).set({ ...validSale(ALICE_UID, now), paymentMethod: "CRYPTO" }));
  await assertFails(aliceDb.doc(`users/${ALICE_UID}/sales/sale_3`).set({ ...validSale(ALICE_UID, now), items: [] }));
});

test("Store settings doc strictly scoped to store ID and valid paper width", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(aliceDb.doc(`users/${ALICE_UID}/settings/store`).set(validSettings(ALICE_UID, now)));
  await assertFails(aliceDb.doc(`users/${ALICE_UID}/settings/other`).set(validSettings(ALICE_UID, now)));
  await assertFails(aliceDb.doc(`users/${ALICE_UID}/settings/store`).update({ paperWidthMm: 42, updatedAt: new Date(Date.now() - 500) }));
  await assertFails(bobDb.doc(`users/${ALICE_UID}/settings/store`).get());
  await assertSucceeds(aliceDb.doc(`users/${ALICE_UID}/settings/store`).update({ nextInvoiceSeq: 2, paperWidthMm: 58, updatedAt: new Date(Date.now() - 500) }));
  await assertFails(aliceDb.doc(`users/${ALICE_UID}/settings/store`).delete());
});
