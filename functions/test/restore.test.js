const { test, before, after, beforeEach } = require("node:test");
const assert = require("node:assert/strict");
const crypto = require("node:crypto");
const fs = require("node:fs");
const path = require("node:path");
const { initializeTestEnvironment, assertFails } = require("@firebase/rules-unit-testing");

const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

const BIZ_ID = "biz_restore_e2e";
const OWNER_UID = "owner_e2e";
const ADMIN_UID = "admin_e2e";
const PASSPHRASE = "StockLine-Restore-Test-2026!";

const RESTORABLE_COLLECTIONS = [
  "products",
  "batches",
  "stock_movements",
  "customers",
  "deliveries",
  "invoices",
  "payments",
  "payment_allocations",
  "suppliers",
  "purchase_orders",
  "returns",
  "credit_notes",
  "members",
  "audit_logs",
];

const FORBIDDEN_SECRET_KEYS = new Set([
  "password",
  "passwordHash",
  "refreshToken",
  "accessToken",
  "oauthToken",
  "clientSecret",
  "apiKey",
  "encryptionKey",
]);

function sha256Hex(buf) {
  return crypto.createHash("sha256").update(buf).digest("hex");
}

function encryptBackupPayload(plainJson, passphrase) {
  const plainBuf = Buffer.from(plainJson, "utf8");
  const salt = crypto.randomBytes(16);
  const iv = crypto.randomBytes(12);
  const key = crypto.pbkdf2Sync(passphrase, salt, 60_000, 32, "sha256");
  const cipher = crypto.createCipheriv("aes-256-gcm", key, iv);
  const enc = Buffer.concat([cipher.update(plainBuf), cipher.final()]);
  const tag = cipher.getAuthTag();
  return {
    format: "STOCKLINE_ENCRYPTED_BACKUP_V1",
    algorithm: "AES-256-GCM",
    kdf: "PBKDF2WithHmacSHA256",
    iterations: 60_000,
    sha256: sha256Hex(plainBuf),
    saltBase64: salt.toString("base64"),
    ivBase64: iv.toString("base64"),
    ciphertextBase64: Buffer.concat([enc, tag]).toString("base64"),
  };
}

function decryptBackupPayload(envelopeJson, passphrase) {
  const env = JSON.parse(envelopeJson);
  if (env.format !== "STOCKLINE_ENCRYPTED_BACKUP_V1") throw new Error("Unsupported format");
  const salt = Buffer.from(env.saltBase64, "base64");
  const iv = Buffer.from(env.ivBase64, "base64");
  const combined = Buffer.from(env.ciphertextBase64, "base64");
  const ciphertext = combined.subarray(0, combined.length - 16);
  const authTag = combined.subarray(combined.length - 16);
  const key = crypto.pbkdf2Sync(passphrase, salt, env.iterations || 60_000, 32, "sha256");
  const decipher = crypto.createDecipheriv("aes-256-gcm", key, iv);
  decipher.setAuthTag(authTag);
  const dec = Buffer.concat([decipher.update(ciphertext), decipher.final()]);
  if (sha256Hex(dec) !== env.sha256) throw new Error("Checksum mismatch");
  return dec.toString("utf8");
}

function stripSecretFields(obj) {
  const clean = {};
  for (const [k, v] of Object.entries(obj)) {
    if (FORBIDDEN_SECRET_KEYS.has(k) || k === "_docId") continue;
    clean[k] = v && typeof v === "object" && !Array.isArray(v) && !(v instanceof Date) ? stripSecretFields(v) : v;
  }
  return clean;
}

/**
 * Mirrors functions/src/restoreBusinessBackup.ts using Admin-level Firestore emulator context.
 */
async function executeAdminRestore(adminDb, { callerUid, businessId, envelopeJson, passphrase, confirmationText }) {
  if (confirmationText !== "RESTORE") {
    throw new Error("Typed confirmation 'RESTORE' is required.");
  }
  const bizRef = adminDb.collection("businesses").doc(businessId);
  const memberSnap = await bizRef.collection("members").doc(callerUid).get();
  if (!memberSnap.exists || memberSnap.data().role !== "OWNER" || memberSnap.data().status !== "ACTIVE") {
    throw new Error("PERMISSION_DENIED: Only active Owner can restore.");
  }

  const parsed = JSON.parse(decryptBackupPayload(envelopeJson, passphrase));

  // 1. Capture REAL encrypted pre-restore snapshot of ALL current collections first
  const liveBizSnap = await bizRef.get();
  const preData = { exportedAtEpochMillis: Date.now(), business: liveBizSnap.data() || {} };
  let preCount = 1;
  for (const col of RESTORABLE_COLLECTIONS) {
    const snap = await bizRef.collection(col).get();
    preData[col] = snap.docs.map((d) => ({ _docId: d.id, ...d.data() }));
    preCount += snap.size;
  }
  const preEnvelope = encryptBackupPayload(JSON.stringify(preData), passphrase);
  const preSnapRef = bizRef.collection("pre_restore_snapshots").doc("pre_snap_1");
  await preSnapRef.set({
    businessId,
    envelopeJson: JSON.stringify(preEnvelope),
    recordCount: preCount,
  });

  // 2. Chunked restore (<=450 ops per batch)
  const MAX_BATCH_OPS = 450;
  let batch = adminDb.batch();
  let ops = 0;
  const flush = async () => {
    if (ops > 0) {
      await batch.commit();
      batch = adminDb.batch();
      ops = 0;
    }
  };

  const cleanBiz = stripSecretFields(parsed.business || {});
  delete cleanBiz.id;
  cleanBiz.ownerUid = liveBizSnap.data().ownerUid;
  batch.set(bizRef, cleanBiz, { merge: true });
  ops++;

  let restoredCount = 1;
  for (const col of RESTORABLE_COLLECTIONS) {
    const incoming = parsed[col];
    if (!Array.isArray(incoming)) continue;
    const existingSnap = await bizRef.collection(col).get();
    for (const d of existingSnap.docs) {
      batch.delete(d.ref);
      ops++;
      if (ops >= MAX_BATCH_OPS) await flush();
    }
    for (const item of incoming) {
      const docId = item._docId || item.id || item.userId;
      const ref = docId ? bizRef.collection(col).doc(String(docId)) : bizRef.collection(col).doc();
      const cleanDoc = stripSecretFields(item);
      cleanDoc.businessId = businessId;
      if (col === "products") {
        const rawPackUnit = typeof cleanDoc.packUnit === "string" ? cleanDoc.packUnit.trim().slice(0, 30) : "";
        const rawUnits = typeof cleanDoc.unitsPerPack === "number" && Number.isInteger(cleanDoc.unitsPerPack)
          ? cleanDoc.unitsPerPack
          : 0;
        const validPair = rawPackUnit.length >= 1 && rawUnits >= 2 && rawUnits <= 10000;
        cleanDoc.packUnit = validPair ? rawPackUnit : "";
        cleanDoc.unitsPerPack = validPair ? rawUnits : 0;
      }
      batch.set(ref, cleanDoc);
      ops++;
      restoredCount++;
      if (ops >= MAX_BATCH_OPS) await flush();
    }
  }
  await flush();
  return { restoredCount, preSnapshotId: preSnapRef.id, preRecordCount: preCount };
}

let testEnv;

before(async () => {
  const rules = fs.readFileSync(path.resolve(__dirname, "../../firestore.rules"), "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: { rules, host: emulatorHost, port: emulatorPort },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("FIX 4 E2E Restore: backup -> mutate -> restore -> compare all 14 collections & verify pre-restore copy + security", async () => {
  let encryptedEnvelopeJson;
  const originalSnapshot = {};

  // 1. Seed ALL 14 collections + capture encrypted backup
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    const bizRef = db.collection("businesses").doc(BIZ_ID);
    await bizRef.set({
      name: "Gulf Horizon Trading",
      ownerUid: OWNER_UID,
      country: "United Arab Emirates",
      currencyCode: "AED",
      taxRateBps: 500,
      status: "ACTIVE",
    });

    const fixtures = {
      products: [{ _docId: "p1", name: "Spring Water", sku: "BEV-1", packUnit: "Pack", unitsPerPack: 24, currentStock: 50, taxCategory: "STANDARD", passwordHash: "should_never_restore" }],
      batches: [{ _docId: "b1", productId: "p1", batchNumber: "WTR-01", remainingQty: 50 }],
      stock_movements: [{ _docId: "m1", productId: "p1", movementType: "RECEIVE", quantityDelta: 50, balanceAfter: 50 }],
      customers: [{ _docId: "c1", name: "Al Barsha Mart", outstandingBalanceMinor: 21000 }],
      deliveries: [{ _docId: "d1", deliveryNumber: "DN-0001", invoiceId: "i1", totalMinor: 21000 }],
      invoices: [{ _docId: "i1", invoiceNumber: "INV-0001", deliveryId: "d1", balanceDueMinor: 11000 }],
      payments: [{ _docId: "pay1", customerId: "c1", amountMinor: 10000 }],
      payment_allocations: [{ _docId: "pa1", paymentId: "pay1", invoiceId: "i1", allocatedAmountMinor: 10000 }],
      suppliers: [{ _docId: "s1", name: "Emirates Bottlers", refreshToken: "secret_token_strip_me" }],
      purchase_orders: [{ _docId: "po1", poNumber: "PO-0001", totalCostMinor: 50000 }],
      returns: [{ _docId: "r1", productId: "p1", quantity: 2, restockStatus: "RESTOCKED" }],
      credit_notes: [{ _docId: "cn1", creditNoteNumber: "CN-0001", amountMinor: 4200 }],
      members: [
        { _docId: OWNER_UID, userId: OWNER_UID, role: "OWNER", status: "ACTIVE" },
        { _docId: ADMIN_UID, userId: ADMIN_UID, role: "ADMIN", status: "ACTIVE" },
      ],
      audit_logs: [{ _docId: "a1", actorUid: OWNER_UID, action: "SEED", summary: "Initial audit" }],
    };

    for (const [col, docs] of Object.entries(fixtures)) {
      originalSnapshot[col] = docs;
      for (const doc of docs) {
        const { _docId, ...rest } = doc;
        await bizRef.collection(col).doc(_docId).set({ businessId: BIZ_ID, ...rest });
      }
    }

    const fullPayload = {
      exportedAtEpochMillis: Date.now(),
      schemaVersion: 2,
      business: { id: BIZ_ID, name: "Gulf Horizon Trading", country: "United Arab Emirates", currencyCode: "AED", taxRateBps: 500 },
      ...fixtures,
    };
    encryptedEnvelopeJson = JSON.stringify(encryptBackupPayload(JSON.stringify(fullPayload), PASSPHRASE));

    // 2. Mutate / corrupt live data across collections
    await bizRef.update({ name: "CORRUPTED NAME", currencyCode: "USD" });
    await bizRef.collection("products").doc("p1").delete();
    await bizRef.collection("invoices").doc("i1").update({ balanceDueMinor: 999999 });
    await bizRef.collection("payment_allocations").doc("pa1").delete();
    await bizRef.collection("customers").doc("rogue_customer").set({ businessId: BIZ_ID, name: "Rogue" });

    // 3. Verify security guards: non-owner blocked, missing confirmation blocked, wrong passphrase blocked
    await assert.rejects(
      () => executeAdminRestore(db, { callerUid: ADMIN_UID, businessId: BIZ_ID, envelopeJson: encryptedEnvelopeJson, passphrase: PASSPHRASE, confirmationText: "RESTORE" }),
      /PERMISSION_DENIED/
    );
    await assert.rejects(
      () => executeAdminRestore(db, { callerUid: OWNER_UID, businessId: BIZ_ID, envelopeJson: encryptedEnvelopeJson, passphrase: PASSPHRASE, confirmationText: "WRONG" }),
      /RESTORE/
    );
    await assert.rejects(
      () => executeAdminRestore(db, { callerUid: OWNER_UID, businessId: BIZ_ID, envelopeJson: encryptedEnvelopeJson, passphrase: "wrong-passphrase", confirmationText: "RESTORE" })
    );

    // 4. Execute Owner-authorized Admin SDK restore
    const result = await executeAdminRestore(db, {
      callerUid: OWNER_UID,
      businessId: BIZ_ID,
      envelopeJson: encryptedEnvelopeJson,
      passphrase: PASSPHRASE,
      confirmationText: "RESTORE",
    });
    assert.ok(result.restoredCount >= 16);

    // 5. Verify REAL encrypted PRE_RESTORE snapshot captured the mutated pre-restore state
    const preSnap = await bizRef.collection("pre_restore_snapshots").doc(result.preSnapshotId).get();
    assert.ok(preSnap.exists);
    const decryptedPre = JSON.parse(decryptBackupPayload(preSnap.data().envelopeJson, PASSPHRASE));
    assert.equal(decryptedPre.business.name, "CORRUPTED NAME");
    assert.ok(decryptedPre.customers.some((c) => c._docId === "rogue_customer"));

    // 6. Verify EVERY collection & business doc matches pre-mutation backup AND secret fields were stripped
    const restoredBiz = (await bizRef.get()).data();
    assert.equal(restoredBiz.name, "Gulf Horizon Trading");
    assert.equal(restoredBiz.currencyCode, "AED");

    const restoredProd = (await bizRef.collection("products").doc("p1").get()).data();
    assert.equal(restoredProd.name, "Spring Water");
    assert.equal(restoredProd.packUnit, "Pack");
    assert.equal(restoredProd.unitsPerPack, 24);
    assert.equal(restoredProd.currentStock, 50);
    assert.equal(restoredProd.passwordHash, undefined, "Secret passwordHash must never be restored");

    const restoredSup = (await bizRef.collection("suppliers").doc("s1").get()).data();
    assert.equal(restoredSup.refreshToken, undefined, "Secret refreshToken must never be restored");

    const restoredInv = (await bizRef.collection("invoices").doc("i1").get()).data();
    assert.equal(restoredInv.balanceDueMinor, 11000);

    const restoredAlloc = (await bizRef.collection("payment_allocations").doc("pa1").get()).data();
    assert.equal(restoredAlloc.allocatedAmountMinor, 10000);

    const rogueCust = await bizRef.collection("customers").doc("rogue_customer").get();
    assert.equal(rogueCust.exists, false, "Post-backup rogue document must be removed on restore");

    for (const col of RESTORABLE_COLLECTIONS) {
      const snap = await bizRef.collection(col).get();
      assert.equal(snap.size, originalSnapshot[col].length, `Collection ${col} count mismatch after restore`);
    }
  });

  // 7. Confirm client firestore.rules remain strictly locked (ledgers still immutable for clients)
  const ownerClientDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  await assertFails(ownerClientDb.collection("businesses").doc(BIZ_ID).collection("stock_movements").doc("m1").delete());
  await assertFails(ownerClientDb.collection("businesses").doc(BIZ_ID).collection("audit_logs").doc("a1").delete());
});
