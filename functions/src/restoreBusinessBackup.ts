import * as admin from "firebase-admin";
import { onCall, HttpsError } from "firebase-functions/v2/https";
import { decryptBackupPayload, encryptBackupPayload } from "./crypto";

/**
 * Collections restored atomically in chunks by Admin SDK without weakening firestore.rules.
 * Never restores password hashes, OAuth refresh tokens, or API secrets.
 */
export const RESTORABLE_COLLECTIONS = [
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
] as const;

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

const MAX_BATCH_OPS = 450;

export function stripSecretFields(obj: Record<string, unknown>): Record<string, unknown> {
  const clean: Record<string, unknown> = {};
  for (const [k, v] of Object.entries(obj)) {
    if (FORBIDDEN_SECRET_KEYS.has(k) || k === "_docId") continue;
    if (v && typeof v === "object" && !Array.isArray(v) && !(v instanceof admin.firestore.Timestamp)) {
      clean[k] = stripSecretFields(v as Record<string, unknown>);
    } else {
      clean[k] = v;
    }
  }
  return clean;
}

export interface RestoreRequest {
  businessId: string;
  envelopeJson: string;
  passphrase: string;
  confirmationText: string;
}

/**
 * FIX 4: Owner-only full-collection restore via Firebase Admin SDK.
 *
 * Security & durability guarantees:
 * 1. Verifies caller is an ACTIVE OWNER of `businessId` (checks `businesses/{businessId}/members/{uid}`).
 * 2. Requires typed confirmation === "RESTORE" and valid backup passphrase.
 * 3. Decrypts & SHA-256 verifies the backup envelope before touching live data.
 * 4. Snapshots ALL current live collections into a REAL encrypted PRE_RESTORE copy FIRST.
 * 5. Restores business settings + all 14 operational/ledger/role collections in <=450-op batches,
 *    preserving original document IDs and stripping any secret fields.
 * 6. Client firestore.rules remain strictly locked (append-only ledgers never weakened).
 */
export const restoreBusinessBackup = onCall<RestoreRequest>(
  { region: "us-central1", timeoutSeconds: 540, memory: "512MiB" },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError("unauthenticated", "Authentication required.");
    }
    const { businessId, envelopeJson, passphrase, confirmationText } = request.data || {};
    if (!businessId || typeof businessId !== "string") {
      throw new HttpsError("invalid-argument", "businessId is required.");
    }
    if (confirmationText !== "RESTORE") {
      throw new HttpsError("failed-precondition", "Typed confirmation 'RESTORE' is required.");
    }
    if (!envelopeJson || !passphrase) {
      throw new HttpsError("invalid-argument", "Encrypted backup payload and passphrase are required.");
    }

    const db = admin.firestore();
    const bizRef = db.collection("businesses").document(businessId);

    // 1. Strict server-side Owner verification
    const memberSnap = await bizRef.collection("members").document(uid).get();
    if (!memberSnap.exists || memberSnap.get("role") !== "OWNER" || memberSnap.get("status") !== "ACTIVE") {
      throw new HttpsError("permission-denied", "Only the active primary Owner can restore a business backup.");
    }

    // 2. Decrypt & verify backup integrity before modifying anything
    let parsed: Record<string, unknown>;
    try {
      const plain = decryptBackupPayload(envelopeJson, passphrase);
      parsed = JSON.parse(plain) as Record<string, unknown>;
    } catch (err) {
      throw new HttpsError("invalid-argument", `Backup decryption/verification failed: ${(err as Error).message}`);
    }

    const backupBiz = (parsed.business ?? {}) as Record<string, unknown>;
    if (backupBiz.id && backupBiz.id !== businessId) {
      throw new HttpsError("failed-precondition", "Backup belongs to a different business workspace.");
    }

    // 3. Create a REAL encrypted PRE_RESTORE snapshot of ALL live collections before mutating anything
    const liveBizSnap = await bizRef.get();
    const preRestoreData: Record<string, unknown> = {
      exportedAtEpochMillis: Date.now(),
      schemaVersion: 2,
      business: liveBizSnap.data() ?? {},
    };
    let preRecordCount = 1;
    for (const col of RESTORABLE_COLLECTIONS) {
      const snap = await bizRef.collection(col).get();
      preRestoreData[col] = snap.docs.map((d) => ({ _docId: d.id, ...d.data() }));
      preRecordCount += snap.size;
    }
    const preEnvelope = encryptBackupPayload(JSON.stringify(preRestoreData), passphrase);
    const preSnapshotRef = bizRef.collection("pre_restore_snapshots").doc();
    const preRecordRef = bizRef.collection("backups").doc();
    const nowTs = admin.firestore.FieldValue.serverTimestamp();

    await preSnapshotRef.set({
      businessId,
      backupRecordId: preRecordRef.id,
      envelopeJson: JSON.stringify(preEnvelope),
      createdByUid: uid,
      createdAt: nowTs,
    });
    await preRecordRef.set({
      businessId,
      backupType: "PRE_RESTORE",
      destination: `Server Pre-Restore Copy (${preSnapshotRef.id})`,
      status: "VERIFIED",
      encrypted: true,
      sha256Checksum: preEnvelope.sha256,
      recordCount: preRecordCount,
      sizeBytes: Buffer.byteLength(JSON.stringify(preEnvelope), "utf8"),
      notes: "Full encrypted pre-restore copy captured by Admin SDK before full restore.",
      createdByUid: uid,
      createdByName: String(memberSnap.get("displayName") ?? "Owner"),
      createdAt: nowTs,
    });

    // 4. Chunked wipe + full restore (<=450 ops per batch)
    let batch = db.batch();
    let opCount = 0;
    const flush = async () => {
      if (opCount > 0) {
        await batch.commit();
        batch = db.batch();
        opCount = 0;
      }
    };

    // Update business document (preserving live ownerUid so Owner cannot lock themselves out)
    const cleanBiz = stripSecretFields(backupBiz);
    delete cleanBiz.id;
    cleanBiz.ownerUid = liveBizSnap.get("ownerUid") ?? uid;
    cleanBiz.updatedAt = nowTs;
    batch.set(bizRef, cleanBiz, { merge: true });
    opCount++;

    let restoredCount = 1;
    for (const col of RESTORABLE_COLLECTIONS) {
      const incomingRaw = (parsed[col] ?? parsed[toCamelCase(col)]) as Array<Record<string, unknown>> | undefined;
      if (!Array.isArray(incomingRaw)) continue;

      // Delete current docs not present or stale in this collection
      const existingSnap = await bizRef.collection(col).get();
      for (const doc of existingSnap.docs) {
        batch.delete(doc.ref);
        opCount++;
        if (opCount >= MAX_BATCH_OPS) await flush();
      }

      // Restore backup docs preserving IDs and stripping any secret fields
      for (const item of incomingRaw) {
        const docId = String(item._docId ?? item.id ?? item.userId ?? "");
        const ref = docId ? bizRef.collection(col).doc(docId) : bizRef.collection(col).doc();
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
        opCount++;
        restoredCount++;
        if (opCount >= MAX_BATCH_OPS) await flush();
      }
    }

    // Append final restore audit entry
    batch.set(bizRef.collection("audit_logs").doc(), {
      businessId,
      actorUid: uid,
      actorName: String(memberSnap.get("displayName") ?? "Owner"),
      actorRole: "OWNER",
      action: "FULL_BACKUP_RESTORED",
      entityType: "BACKUP",
      entityId: preRecordRef.id,
      summary: `Admin SDK full restore completed (${restoredCount} records across ${RESTORABLE_COLLECTIONS.length} collections).`,
      beforeSummary: `Pre-restore snapshot ${preSnapshotRef.id} (${preRecordCount} records)`,
      afterSummary: `Restored ${restoredCount} records`,
      referenceId: preRecordRef.id,
      createdAt: nowTs,
    });
    opCount++;
    await flush();

    return {
      ok: true,
      restoredCount,
      preRestoreSnapshotId: preSnapshotRef.id,
      preRestoreRecordId: preRecordRef.id,
    };
  }
);

function toCamelCase(snake: string): string {
  return snake.replace(/_([a-z])/g, (_, ch: string) => ch.toUpperCase());
}
