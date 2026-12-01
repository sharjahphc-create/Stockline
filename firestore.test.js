const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const BIZ_A = "biz_alpha_01";
const BIZ_B = "biz_beta_02";
const OWNER_UID = "owner_001";
const ADMIN_UID = "admin_002";
const USER_UID = "user_003";
const DEACTIVATED_UID = "deact_004";
const OUTSIDER_UID = "outsider_005";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(offsetMs = 5000) {
  return new Date(Date.now() - offsetMs);
}

function makeBusinessPayload(ownerUid, name = "Metro Fresh Distributors") {
  const now = pastDate();
  return {
    name,
    ownerUid,
    ownerEmail: "owner@metrofresh.ph",
    country: "Philippines",
    currencyCode: "PHP",
    currencySymbol: "₱",
    address: "123 Logistics Blvd, Manila",
    phone: "+639171234567",
    email: "billing@metrofresh.ph",
    taxRegistrationNumber: "TIN-123-456-789",
    taxEnabled: true,
    taxName: "VAT",
    taxRateBps: 500,
    customTaxRateBps: 0,
    taxInclusive: false,
    invoicePrefix: "INV",
    deliveryPrefix: "DN",
    creditNotePrefix: "CN",
    poPrefix: "PO",
    nextInvoiceSeq: 1,
    nextDeliverySeq: 1,
    nextCreditNoteSeq: 1,
    nextPoSeq: 1,
    dateFormat: "yyyy-MM-dd",
    timeZone: "Asia/Dubai",
    language: "en",
    defaultUnit: "case",
    invoiceFooter: "Thank you for your business.",
    status: "ACTIVE",
    demoWorkspace: false,
    createdAt: now,
    updatedAt: now,
  };
}

function makeMemberPayload(businessId, userId, role, status = "ACTIVE", createdByUid = OWNER_UID) {
  const now = pastDate();
  return {
    businessId,
    userId,
    displayName: `Staff ${userId}`,
    email: `${userId}@metrofresh.ph`,
    role,
    status,
    createdByUid,
    createdAt: now,
    updatedAt: now,
  };
}

function makeProductPayload(businessId, createdByUid = OWNER_UID, currentStock = 0) {
  const now = pastDate();
  return {
    businessId,
    sku: "BEV-001",
    barcode: "4800012345678",
    name: "Spring Water 24x500ml",
    description: "Purified bottled water case",
    category: "Beverages",
    unit: "case",
    purchaseCostMinor: 18500,
    sellingPriceMinor: 24000,
    minStockLevel: 20,
    currentStock,
    lastMovementId: "",
    taxCategory: "STANDARD",
    customTaxRateBps: 0,
    taxExempt: false,
    imageUrl: "",
    archived: false,
    createdByUid,
    createdAt: now,
    updatedAt: now,
  };
}

function makeCustomerPayload(businessId, createdByUid = OWNER_UID) {
  const now = pastDate();
  return {
    businessId,
    name: "Sunrise Mart",
    contactPerson: "Maria Santos",
    phone: "+639181112222",
    email: "maria@sunrisemart.ph",
    address: "45 Quezon Ave",
    creditLimitMinor: 5000000,
    outstandingBalanceMinor: 0,
    customDiscountBps: 0,
    priceTier: "STANDARD",
    paymentTermsDays: 15,
    archived: false,
    lastActivityEpochMillis: Date.now(),
    createdByUid,
    createdAt: now,
    updatedAt: now,
  };
}

async function seedTenantFixtures() {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("businesses").doc(BIZ_A).set(makeBusinessPayload(OWNER_UID));
    await db.collection("businesses").doc(BIZ_A).collection("members").doc(OWNER_UID).set(makeMemberPayload(BIZ_A, OWNER_UID, "OWNER"));
    await db.collection("businesses").doc(BIZ_A).collection("members").doc(ADMIN_UID).set(makeMemberPayload(BIZ_A, ADMIN_UID, "ADMIN"));
    await db.collection("businesses").doc(BIZ_A).collection("members").doc(USER_UID).set(makeMemberPayload(BIZ_A, USER_UID, "USER"));
    await db.collection("businesses").doc(BIZ_A).collection("members").doc(DEACTIVATED_UID).set(makeMemberPayload(BIZ_A, DEACTIVATED_UID, "USER", "DEACTIVATED"));
    await db.collection("businesses").doc(BIZ_A).collection("products").doc("prod_1").set(makeProductPayload(BIZ_A, OWNER_UID, 50));
    await db.collection("businesses").doc(BIZ_A).collection("customers").doc("cust_1").set(makeCustomerPayload(BIZ_A, OWNER_UID));

    await db.collection("businesses").doc(BIZ_B).set(makeBusinessPayload(OUTSIDER_UID, "Rival Trading"));
    await db.collection("businesses").doc(BIZ_B).collection("members").doc(OUTSIDER_UID).set(makeMemberPayload(BIZ_B, OUTSIDER_UID, "OWNER", "ACTIVE", OUTSIDER_UID));
    await db.collection("businesses").doc(BIZ_B).collection("products").doc("prod_b").set(makeProductPayload(BIZ_B, OUTSIDER_UID, 10));
  });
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

test("Unauthenticated users are blocked from all collections", async () => {
  await seedTenantFixtures();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("businesses").doc(BIZ_A).get());
  await assertFails(unauthDb.collection("businesses").doc(BIZ_A).collection("products").get());
  await assertFails(unauthDb.collection("users").doc(OWNER_UID).get());
});

test("Strict multi-tenant isolation prevents cross-business reads and writes", async () => {
  await seedTenantFixtures();
  const outsiderDb = testEnv.authenticatedContext(OUTSIDER_UID).firestore();
  const ownerADb = testEnv.authenticatedContext(OWNER_UID).firestore();

  await assertSucceeds(outsiderDb.collection("businesses").doc(BIZ_B).collection("products").get());
  await assertFails(outsiderDb.collection("businesses").doc(BIZ_A).get());
  await assertFails(outsiderDb.collection("businesses").doc(BIZ_A).collection("products").get());
  await assertFails(outsiderDb.collection("businesses").doc(BIZ_A).collection("customers").get());
  await assertFails(ownerADb.collection("businesses").doc(BIZ_B).collection("products").get());
  await assertFails(ownerADb.collection("businesses").get()); // Global listing blocked
});

test("Deactivated employee immediately loses all access to business data", async () => {
  await seedTenantFixtures();
  const deactDb = testEnv.authenticatedContext(DEACTIVATED_UID).firestore();

  await assertFails(deactDb.collection("businesses").doc(BIZ_A).get());
  await assertFails(deactDb.collection("businesses").doc(BIZ_A).collection("products").get());
  await assertFails(deactDb.collection("businesses").doc(BIZ_A).collection("customers").get());
  // Can read own member record to detect deactivated status gracefully in UI
  await assertSucceeds(deactDb.collection("businesses").doc(BIZ_A).collection("members").doc(DEACTIVATED_UID).get());
});

test("Owner bootstrap creates business and OWNER member atomically", async () => {
  const newOwnerDb = testEnv.authenticatedContext("fresh_owner").firestore();
  const batch = newOwnerDb.batch();
  batch.set(newOwnerDb.collection("businesses").doc("biz_new"), makeBusinessPayload("fresh_owner", "Fresh Wholesale"));
  batch.set(
    newOwnerDb.collection("businesses").doc("biz_new").collection("members").doc("fresh_owner"),
    makeMemberPayload("biz_new", "fresh_owner", "OWNER", "ACTIVE", "fresh_owner")
  );
  await assertSucceeds(batch.commit());
});

test("USER role permissions: allowed operations vs restricted admin/owner collections", async () => {
  await seedTenantFixtures();
  const userDb = testEnv.authenticatedContext(USER_UID).firestore();

  // Allowed: view products, customers, create delivery + DELIVERY stock movement + payment
  await assertSucceeds(userDb.collection("businesses").doc(BIZ_A).collection("products").get());
  await assertSucceeds(userDb.collection("businesses").doc(BIZ_A).collection("customers").get());

  const now = pastDate();
  await assertSucceeds(
    userDb.collection("businesses").doc(BIZ_A).collection("deliveries").doc("del_1").set({
      businessId: BIZ_A,
      deliveryNumber: "DN-0001",
      invoiceNumber: "INV-0001",
      customerId: "cust_1",
      customerName: "Sunrise Mart",
      customerPhone: "+639181112222",
      customerAddress: "45 Quezon Ave",
      deliveryEpochMillis: Date.now(),
      dueEpochMillis: Date.now() + 86400000 * 15,
      status: "DELIVERED",
      paymentStatus: "UNPAID",
      subtotalMinor: 24000,
      discountMinor: 0,
      taxMinor: 2880,
      totalMinor: 26880,
      cogsMinor: 18500,
      paidAmountMinor: 0,
      creditedAmountMinor: 0,
      balanceDueMinor: 26880,
      taxName: "VAT",
      taxRateBps: 1200,
      taxInclusive: false,
      currencyCode: "PHP",
      notes: "Delivered to front desk",
      items: [{ productId: "prod_1", quantity: 1, unitPriceMinor: 24000 }],
      idempotencyKey: "idem_del_1",
      createdByUid: USER_UID,
      createdByName: "Staff user_003",
      createdAt: now,
      updatedAt: now,
    })
  );

  // USER allowed to append DELIVERY negative stock movement
  await assertSucceeds(
    userDb.collection("businesses").doc(BIZ_A).collection("stock_movements").doc("mov_1").set({
      businessId: BIZ_A,
      productId: "prod_1",
      productName: "Spring Water 24x500ml",
      batchId: "batch_1",
      batchNumber: "B-2026-01",
      movementType: "DELIVERY",
      quantityDelta: -1,
      balanceAfter: 49,
      unitCostMinor: 18500,
      referenceType: "DELIVERY",
      referenceId: "del_1",
      reason: "Delivery DN-0001",
      actorUid: USER_UID,
      actorName: "Staff user_003",
      createdAt: now,
    })
  );

  // USER denied: arbitrary ADJUSTMENT stock movement, creating products, reading suppliers/audit/backups, listing members
  await assertFails(
    userDb.collection("businesses").doc(BIZ_A).collection("stock_movements").doc("mov_adj").set({
      businessId: BIZ_A,
      productId: "prod_1",
      productName: "Spring Water 24x500ml",
      batchId: "batch_1",
      batchNumber: "B-2026-01",
      movementType: "ADJUSTMENT",
      quantityDelta: 10,
      balanceAfter: 60,
      unitCostMinor: 18500,
      referenceType: "ADJUSTMENT",
      referenceId: "adj_1",
      reason: "Manual tweak",
      actorUid: USER_UID,
      actorName: "Staff user_003",
      createdAt: now,
    })
  );
  await assertFails(userDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_new").set(makeProductPayload(BIZ_A, USER_UID, 0)));
  await assertFails(userDb.collection("businesses").doc(BIZ_A).collection("suppliers").get());
  await assertFails(userDb.collection("businesses").doc(BIZ_A).collection("audit_logs").get());
  await assertFails(userDb.collection("businesses").doc(BIZ_A).collection("backups").get());
  await assertFails(userDb.collection("businesses").doc(BIZ_A).collection("members").get());
  await assertFails(userDb.collection("businesses").doc(BIZ_A).update({ name: "Hijacked", updatedAt: now }));
  // USER CAN atomically increment delivery/invoice sequence numbers
  await assertSucceeds(
    userDb.collection("businesses").doc(BIZ_A).update({
      nextDeliverySeq: 2,
      nextInvoiceSeq: 2,
      updatedAt: now,
    })
  );
});

test("ADMIN permissions: operational management allowed, owner-only settings/backups/ownership blocked", async () => {
  await seedTenantFixtures();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();
  const now = pastDate();

  // Admin can create products (with currentStock == 0), read audit logs, manage suppliers, deactivate USER
  await assertSucceeds(adminDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_2").set(makeProductPayload(BIZ_A, ADMIN_UID, 0)));
  await assertSucceeds(adminDb.collection("businesses").doc(BIZ_A).collection("audit_logs").get());
  await assertSucceeds(adminDb.collection("businesses").doc(BIZ_A).collection("suppliers").get());
  await assertSucceeds(
    adminDb.collection("businesses").doc(BIZ_A).collection("members").doc(USER_UID).update({
      status: "DEACTIVATED",
      updatedAt: now,
    })
  );

  // Admin CANNOT create product with non-zero initial stock (must use ledger)
  await assertFails(adminDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_bad").set(makeProductPayload(BIZ_A, ADMIN_UID, 100)));
  // Admin CANNOT access backups, edit business settings, or touch OWNER
  await assertFails(adminDb.collection("businesses").doc(BIZ_A).collection("backups").get());
  await assertFails(adminDb.collection("businesses").doc(BIZ_A).update({ currencyCode: "USD", updatedAt: now }));
  await assertFails(adminDb.collection("businesses").doc(BIZ_A).collection("members").doc(OWNER_UID).update({ status: "DEACTIVATED", updatedAt: now }));
});

test("OWNER permissions: settings, backups, and atomic ownership transfer", async () => {
  await seedTenantFixtures();
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const now = pastDate();

  // Owner updates business settings
  await assertSucceeds(
    ownerDb.collection("businesses").doc(BIZ_A).update({
      currencyCode: "USD",
      currencySymbol: "$",
      updatedAt: now,
    })
  );

  // Owner creates backup record
  await assertSucceeds(
    ownerDb.collection("businesses").doc(BIZ_A).collection("backups").doc("bkp_1").set({
      businessId: BIZ_A,
      backupType: "MANUAL",
      destination: "Google Drive / Local SAF",
      status: "VERIFIED",
      encrypted: true,
      sha256Checksum: "abc123def456",
      recordCount: 15,
      sizeBytes: 4096,
      notes: "Encrypted AES-256-GCM snapshot",
      createdByUid: OWNER_UID,
      createdByName: "Owner",
      createdAt: now,
    })
  );

  // Non-atomic owner promotion fails (prevents two owners!)
  await assertFails(
    ownerDb.collection("businesses").doc(BIZ_A).collection("members").doc(ADMIN_UID).update({
      role: "OWNER",
      updatedAt: now,
    })
  );

  // Atomic ownership transfer succeeds (new owner promoted, old owner demoted to ADMIN, business.ownerUid updated)
  const transferBatch = ownerDb.batch();
  transferBatch.update(ownerDb.collection("businesses").doc(BIZ_A), {
    ownerUid: ADMIN_UID,
    ownerEmail: "admin_002@metrofresh.ph",
    updatedAt: now,
  });
  transferBatch.update(ownerDb.collection("businesses").doc(BIZ_A).collection("members").doc(ADMIN_UID), {
    role: "OWNER",
    updatedAt: now,
  });
  transferBatch.update(ownerDb.collection("businesses").doc(BIZ_A).collection("members").doc(OWNER_UID), {
    role: "ADMIN",
    updatedAt: now,
  });
  await assertSucceeds(transferBatch.commit());
});

test("Append-only audit logs and stock movements cannot be updated or deleted; ghost fields blocked", async () => {
  await seedTenantFixtures();
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const now = pastDate();

  await assertSucceeds(
    ownerDb.collection("businesses").doc(BIZ_A).collection("audit_logs").doc("aud_1").set({
      businessId: BIZ_A,
      actorUid: OWNER_UID,
      actorName: "Owner",
      actorRole: "OWNER",
      action: "CREATE_PRODUCT",
      entityType: "PRODUCT",
      entityId: "prod_1",
      summary: "Created Spring Water",
      beforeSummary: "",
      afterSummary: "SKU BEV-001",
      referenceId: "prod_1",
      createdAt: now,
    })
  );

  await assertFails(ownerDb.collection("businesses").doc(BIZ_A).collection("audit_logs").doc("aud_1").update({ summary: "Tampered" }));
  await assertFails(ownerDb.collection("businesses").doc(BIZ_A).collection("audit_logs").doc("aud_1").delete());

  // Ghost field & @DocumentId 'id' rejection
  const ghostProduct = makeProductPayload(BIZ_A, OWNER_UID, 0);
  ghostProduct.id = "prod_ghost";
  await assertFails(ownerDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_ghost").set(ghostProduct));

  // Future timestamp rejected
  const futureProduct = makeProductPayload(BIZ_A, OWNER_UID, 0);
  futureProduct.createdAt = new Date(Date.now() + 60000);
  await assertFails(ownerDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_future").set(futureProduct));
});

test("FIX 3: USER and ADMIN cannot edit Product.currentStock directly; atomic delivery with matching stock_movement succeeds", async () => {
  await seedTenantFixtures();
  const userDb = testEnv.authenticatedContext(USER_UID).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();
  const now = pastDate();

  // Direct currentStock edits without a newly created matching stock_movements doc MUST FAIL
  await assertFails(
    userDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_1").update({
      currentStock: 999,
      updatedAt: now,
    })
  );
  await assertFails(
    userDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_1").update({
      currentStock: 40,
      lastMovementId: "nonexistent_mov",
      updatedAt: now,
    })
  );
  await assertFails(
    adminDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_1").update({
      currentStock: 999,
      updatedAt: now,
    })
  );

  // USER trying to INCREASE stock even with a fake movement MUST FAIL
  const badUserBatch = userDb.batch();
  badUserBatch.set(userDb.collection("businesses").doc(BIZ_A).collection("stock_movements").doc("mov_bad_inc"), {
    businessId: BIZ_A,
    productId: "prod_1",
    productName: "Spring Water 24x500ml",
    batchId: "batch_1",
    batchNumber: "B-2026-01",
    movementType: "DELIVERY",
    quantityDelta: -5,
    balanceAfter: 55,
    unitCostMinor: 18500,
    referenceType: "DELIVERY",
    referenceId: "del_bad",
    reason: "Tampered increase",
    actorUid: USER_UID,
    actorName: "Staff user_003",
    createdAt: now,
  });
  badUserBatch.update(userDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_1"), {
    currentStock: 55,
    lastMovementId: "mov_bad_inc",
    updatedAt: now,
  });
  await assertFails(badUserBatch.commit());

  // Valid atomic delivery batch by USER (delivery + invoice + DELIVERY stock_movement + product currentStock/lastMovementId) MUST SUCCEED
  const delBatch = userDb.batch();
  delBatch.set(userDb.collection("businesses").doc(BIZ_A).collection("deliveries").doc("del_atomic_1"), {
    businessId: BIZ_A,
    deliveryNumber: "DN-0002",
    invoiceNumber: "INV-0002",
    invoiceId: "inv_atomic_1",
    customerId: "cust_1",
    customerName: "Sunrise Mart",
    customerPhone: "+971501112222",
    customerAddress: "Dubai",
    deliveryEpochMillis: Date.now(),
    dueEpochMillis: Date.now() + 86400000 * 15,
    status: "DELIVERED",
    paymentStatus: "UNPAID",
    subtotalMinor: 48000,
    discountMinor: 0,
    taxMinor: 2400,
    totalMinor: 50400,
    cogsMinor: 37000,
    paidAmountMinor: 0,
    creditedAmountMinor: 0,
    balanceDueMinor: 50400,
    taxName: "VAT",
    taxRateBps: 500,
    taxInclusive: false,
    currencyCode: "AED",
    notes: "Atomic delivery test",
    items: [{ productId: "prod_1", quantity: 2, unitPriceMinor: 24000, taxCategory: "STANDARD", taxRateBps: 500 }],
    idempotencyKey: "idem_atomic_1",
    createdByUid: USER_UID,
    createdByName: "Staff user_003",
    createdAt: now,
    updatedAt: now,
  });
  delBatch.set(userDb.collection("businesses").doc(BIZ_A).collection("invoices").doc("inv_atomic_1"), {
    businessId: BIZ_A,
    invoiceNumber: "INV-0002",
    deliveryId: "del_atomic_1",
    deliveryNumber: "DN-0002",
    customerId: "cust_1",
    customerName: "Sunrise Mart",
    issueEpochMillis: Date.now(),
    dueEpochMillis: Date.now() + 86400000 * 15,
    status: "OPEN",
    paymentStatus: "UNPAID",
    subtotalMinor: 48000,
    discountMinor: 0,
    taxMinor: 2400,
    totalMinor: 50400,
    paidAmountMinor: 0,
    creditedAmountMinor: 0,
    balanceDueMinor: 50400,
    currencyCode: "AED",
    createdByUid: USER_UID,
    createdAt: now,
    updatedAt: now,
  });
  delBatch.set(userDb.collection("businesses").doc(BIZ_A).collection("stock_movements").doc("mov_atomic_1"), {
    businessId: BIZ_A,
    productId: "prod_1",
    productName: "Spring Water 24x500ml",
    batchId: "batch_1",
    batchNumber: "B-2026-01",
    movementType: "DELIVERY",
    quantityDelta: -2,
    balanceAfter: 48,
    unitCostMinor: 18500,
    referenceType: "DELIVERY",
    referenceId: "del_atomic_1",
    reason: "Delivery DN-0002",
    actorUid: USER_UID,
    actorName: "Staff user_003",
    createdAt: now,
  });
  delBatch.update(userDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_1"), {
    currentStock: 48,
    lastMovementId: "mov_atomic_1",
    updatedAt: now,
  });
  await assertSucceeds(delBatch.commit());

  // Replaying the already-existing movement ID MUST FAIL
  await assertFails(
    userDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_1").update({
      currentStock: 46,
      lastMovementId: "mov_atomic_1",
      updatedAt: now,
    })
  );
});

test("FIX 6: Multi-invoice payment creates immutable payment_allocations and updates multiple invoices", async () => {
  await seedTenantFixtures();
  const userDb = testEnv.authenticatedContext(USER_UID).firestore();
  const now = pastDate();

  // Seed two open invoices
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    const baseInv = {
      businessId: BIZ_A,
      deliveryId: "del_1",
      deliveryNumber: "DN-0001",
      customerId: "cust_1",
      customerName: "Sunrise Mart",
      issueEpochMillis: Date.now(),
      dueEpochMillis: Date.now() + 86400000 * 15,
      status: "OPEN",
      paymentStatus: "UNPAID",
      subtotalMinor: 10000,
      discountMinor: 0,
      taxMinor: 500,
      totalMinor: 10500,
      paidAmountMinor: 0,
      creditedAmountMinor: 0,
      balanceDueMinor: 10500,
      currencyCode: "AED",
      createdByUid: USER_UID,
      createdAt: now,
      updatedAt: now,
    };
    await db.collection("businesses").doc(BIZ_A).collection("invoices").doc("inv_1").set({ ...baseInv, invoiceNumber: "INV-0001" });
    await db.collection("businesses").doc(BIZ_A).collection("invoices").doc("inv_2").set({ ...baseInv, invoiceNumber: "INV-0002", deliveryId: "del_2", deliveryNumber: "DN-0002" });
  });

  // One payment of 15000 split across INV-0001 (10500 -> PAID) and INV-0002 (4500 -> PARTIAL)
  const payBatch = userDb.batch();
  payBatch.set(userDb.collection("businesses").doc(BIZ_A).collection("payments").doc("pay_multi_1"), {
    businessId: BIZ_A,
    customerId: "cust_1",
    customerName: "Sunrise Mart",
    deliveryId: "",
    invoiceNumber: "MULTI (2)",
    amountMinor: 15000,
    unallocatedMinor: 0,
    method: "BANK_TRANSFER",
    reference: "TRF-9988",
    notes: "Split across 2 invoices",
    paymentEpochMillis: Date.now(),
    status: "POSTED",
    idempotencyKey: "idem_pay_multi_1",
    recordedByUid: USER_UID,
    recordedByName: "Staff user_003",
    createdAt: now,
    updatedAt: now,
  });
  payBatch.set(userDb.collection("businesses").doc(BIZ_A).collection("payment_allocations").doc("alloc_1"), {
    businessId: BIZ_A,
    paymentId: "pay_multi_1",
    invoiceId: "inv_1",
    deliveryId: "del_1",
    invoiceNumber: "INV-0001",
    customerId: "cust_1",
    allocatedAmountMinor: 10500,
    actorUid: USER_UID,
    createdAt: now,
  });
  payBatch.set(userDb.collection("businesses").doc(BIZ_A).collection("payment_allocations").doc("alloc_2"), {
    businessId: BIZ_A,
    paymentId: "pay_multi_1",
    invoiceId: "inv_2",
    deliveryId: "del_2",
    invoiceNumber: "INV-0002",
    customerId: "cust_1",
    allocatedAmountMinor: 4500,
    actorUid: USER_UID,
    createdAt: now,
  });
  payBatch.update(userDb.collection("businesses").doc(BIZ_A).collection("invoices").doc("inv_1"), {
    paidAmountMinor: 10500,
    balanceDueMinor: 0,
    paymentStatus: "PAID",
    status: "PAID",
    updatedAt: now,
  });
  payBatch.update(userDb.collection("businesses").doc(BIZ_A).collection("invoices").doc("inv_2"), {
    paidAmountMinor: 4500,
    balanceDueMinor: 6000,
    paymentStatus: "PARTIAL",
    status: "OPEN",
    updatedAt: now,
  });
  await assertSucceeds(payBatch.commit());

  // Payment allocations are append-only immutable
  await assertFails(
    userDb.collection("businesses").doc(BIZ_A).collection("payment_allocations").doc("alloc_1").update({
      allocatedAmountMinor: 1,
    })
  );
  await assertFails(
    userDb.collection("businesses").doc(BIZ_A).collection("payment_allocations").doc("alloc_1").delete()
  );
});

test("Product packUnit & unitsPerPack rules: valid pairs, both-or-neither, ranges, length, and RBAC", async () => {
  await seedTenantFixtures();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();
  const userDb = testEnv.authenticatedContext(USER_UID).firestore();
  const now = pastDate();

  // Valid empty/0 pair (omitted or explicit) succeeds for Admin
  await assertSucceeds(
    adminDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_pack_none").set({
      ...makeProductPayload(BIZ_A, ADMIN_UID, 0),
      packUnit: "",
      unitsPerPack: 0,
    })
  );

  // Valid populated pair (Pack / 12) succeeds for Admin
  await assertSucceeds(
    adminDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_pack_ok").set({
      ...makeProductPayload(BIZ_A, ADMIN_UID, 0),
      packUnit: "Pack",
      unitsPerPack: 12,
    })
  );

  // Admin can update packUnit & unitsPerPack on an existing product without modifying currentStock
  await assertSucceeds(
    adminDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_pack_ok").update({
      packUnit: "Carton",
      unitsPerPack: 24,
      updatedAt: now,
    })
  );

  // USER still cannot create or update pack settings
  await assertFails(
    userDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_pack_user").set({
      ...makeProductPayload(BIZ_A, USER_UID, 0),
      packUnit: "Pack",
      unitsPerPack: 12,
    })
  );
  await assertFails(
    userDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_pack_ok").update({
      packUnit: "Box",
      unitsPerPack: 6,
      updatedAt: now,
    })
  );

  // Both-or-neither: packUnit set with unitsPerPack == 0 fails
  await assertFails(
    adminDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_half_1").set({
      ...makeProductPayload(BIZ_A, ADMIN_UID, 0),
      packUnit: "Pack",
      unitsPerPack: 0,
    })
  );

  // Both-or-neither: empty packUnit with unitsPerPack == 12 fails
  await assertFails(
    adminDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_half_2").set({
      ...makeProductPayload(BIZ_A, ADMIN_UID, 0),
      packUnit: "",
      unitsPerPack: 12,
    })
  );

  // Out-of-range unitsPerPack (1, -5, 10001) fails
  for (const badUnits of [1, -5, 10001]) {
    await assertFails(
      adminDb.collection("businesses").doc(BIZ_A).collection("products").doc(`prod_bad_units_${badUnits}`).set({
        ...makeProductPayload(BIZ_A, ADMIN_UID, 0),
        packUnit: "Pack",
        unitsPerPack: badUnits,
      })
    );
  }

  // Over-length packUnit (>30 chars) fails
  await assertFails(
    adminDb.collection("businesses").doc(BIZ_A).collection("products").doc("prod_long_pack").set({
      ...makeProductPayload(BIZ_A, ADMIN_UID, 0),
      packUnit: "A".repeat(31),
      unitsPerPack: 10,
    })
  );
});


