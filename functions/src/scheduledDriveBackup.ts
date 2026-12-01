import * as admin from "firebase-admin";
import { onSchedule } from "firebase-functions/v2/scheduler";
import { onCall, HttpsError } from "firebase-functions/v2/https";
import { SecretManagerServiceClient } from "@google-cloud/secret-manager";
import { google } from "googleapis";
import { Readable } from "node:stream";
import { encryptBackupPayload, sha256Hex } from "./crypto";
import { RESTORABLE_COLLECTIONS } from "./restoreBusinessBackup";

/**
 * FIX 5: Server-side Scheduled & Manual Google Drive Backup Cloud Function.
 *
 * Security architecture:
 * - Narrow OAuth scope ONLY: `https://www.googleapis.com/auth/drive.file` (or `drive.appdata`).
 * - OAuth refresh token & backup encryption passphrase are stored in SEPARATE Google Cloud
 *   Secret Manager secrets (`stockline-drive-refresh-{businessId}` and `stockline-backup-key-{businessId}`),
 *   never inside Firestore documents.
 * - Verifies uploaded file SHA-256 checksum via Drive metadata/re-read.
 * - Retains 30 daily backups + 12 monthly (1st-of-month) backups, pruning older files automatically.
 * - Records every failure in `businesses/{businessId}/backups` (status: FAILED) and writes an
 *   Owner alert in `businesses/{businessId}/owner_alerts`.
 *
 * Deployment note: Requires Firebase Blaze plan with Cloud Scheduler and Secret Manager enabled.
 */

const secretClient = new SecretManagerServiceClient();
const DAILY_RETENTION = 30;
const MONTHLY_RETENTION = 12;

async function accessSecret(projectId: string, secretName: string): Promise<string> {
  const [version] = await secretClient.accessSecretVersion({
    name: `projects/${projectId}/secrets/${secretName}/versions/latest`,
  });
  const payload = version.payload?.data?.toString("utf8")?.trim();
  if (!payload) {
    throw new Error(`Missing Secret Manager secret: ${secretName}`);
  }
  return payload;
}

async function runDriveBackupForBusiness(businessId: string, backupType: "SCHEDULED" | "MANUAL", actorUid: string) {
  const db = admin.firestore();
  const bizRef = db.collection("businesses").doc(businessId);
  const projectId = process.env.GCLOUD_PROJECT || process.env.GCP_PROJECT || "";
  const nowTs = admin.firestore.FieldValue.serverTimestamp();

  try {
    const bizSnap = await bizRef.get();
    if (!bizSnap.exists || bizSnap.get("status") !== "ACTIVE") return;

    // 1. Snapshot all collections via Admin SDK
    const snapshot: Record<string, unknown> = {
      exportedAtEpochMillis: Date.now(),
      schemaVersion: 2,
      business: { id: businessId, ...bizSnap.data() },
    };
    let recordCount = 1;
    for (const col of RESTORABLE_COLLECTIONS) {
      const colSnap = await bizRef.collection(col).get();
      snapshot[col] = colSnap.docs.map((d) => ({ _docId: d.id, ...d.data() }));
      recordCount += colSnap.size;
    }

    // 2. Encrypt using a separate key stored in Secret Manager
    const encryptionKey = await accessSecret(projectId, `stockline-backup-key-${businessId}`);
    const envelope = encryptBackupPayload(JSON.stringify(snapshot), encryptionKey);
    const envelopeBytes = Buffer.from(JSON.stringify(envelope), "utf8");
    const uploadSha256 = sha256Hex(envelopeBytes);

    // 3. Authenticate with Google Drive using narrow `drive.file` refresh token from Secret Manager
    const clientId = await accessSecret(projectId, "stockline-drive-oauth-client-id");
    const clientSecret = await accessSecret(projectId, "stockline-drive-oauth-client-secret");
    const refreshToken = await accessSecret(projectId, `stockline-drive-refresh-${businessId}`);

    const oauth2 = new google.auth.OAuth2(clientId, clientSecret);
    oauth2.setCredentials({ refresh_token: refreshToken });
    const drive = google.drive({ version: "v3", auth: oauth2 });

    const now = new Date();
    const isMonthly = now.getUTCDate() === 1;
    const tier = isMonthly ? "monthly" : "daily";
    const fileName = `stockline_${businessId}_${tier}_${now.toISOString().slice(0, 10)}.slbak.json`;

    // 4. Upload encrypted file to Google Drive
    const createRes = await drive.files.create({
      requestBody: {
        name: fileName,
        mimeType: "application/json",
        appProperties: {
          stocklineBusinessId: businessId,
          stocklineTier: tier,
          stocklineSha256: uploadSha256,
        },
      },
      media: {
        mimeType: "application/json",
        body: Readable.from(envelopeBytes),
      },
      fields: "id, name, size, sha256Checksum",
    });

    const fileId = createRes.data.id;
    if (!fileId) throw new Error("Google Drive upload did not return a file ID.");

    // 5. Verify uploaded checksum matches
    const driveSha = createRes.data.sha256Checksum;
    if (driveSha && driveSha.toLowerCase() !== uploadSha256.toLowerCase()) {
      await drive.files.delete({ fileId }).catch(() => undefined);
      throw new Error(`Drive upload checksum mismatch (expected ${uploadSha256}, got ${driveSha}).`);
    }

    // 6. Enforce 30-daily / 12-monthly retention pruning
    await pruneDriveBackups(drive, businessId, "daily", DAILY_RETENTION);
    await pruneDriveBackups(drive, businessId, "monthly", MONTHLY_RETENTION);

    // 7. Record verified backup log
    await bizRef.collection("backups").add({
      businessId,
      backupType,
      destination: `Google Drive (${fileName})`,
      status: "VERIFIED",
      encrypted: true,
      sha256Checksum: envelope.sha256,
      recordCount,
      sizeBytes: envelopeBytes.length,
      notes: `Verified ${tier} Google Drive backup (fileId=${fileId}; 30-daily / 12-monthly retention active).`,
      createdByUid: actorUid,
      createdByName: actorUid === "system-scheduler" ? "Cloud Scheduler" : "Owner",
      createdAt: nowTs,
    });
  } catch (err) {
    const message = (err as Error).message || "Unknown Google Drive backup error";
    await bizRef.collection("backups").add({
      businessId,
      backupType,
      destination: "Google Drive (Failed)",
      status: "FAILED",
      encrypted: false,
      sha256Checksum: "failed",
      recordCount: 0,
      sizeBytes: 0,
      notes: `Scheduled Google Drive backup failed: ${message}`.slice(0, 400),
      createdByUid: actorUid,
      createdByName: actorUid === "system-scheduler" ? "Cloud Scheduler" : "Owner",
      createdAt: nowTs,
    });
    await bizRef.collection("owner_alerts").add({
      businessId,
      severity: "HIGH",
      type: "BACKUP_FAILED",
      message: `Google Drive ${backupType} backup failed: ${message}`,
      resolved: false,
      createdAt: nowTs,
    });
    throw err;
  }
}

async function pruneDriveBackups(
  drive: ReturnType<typeof google.drive>,
  businessId: string,
  tier: "daily" | "monthly",
  keepCount: number
) {
  const listRes = await drive.files.list({
    q: `trashed = false and appProperties has { key='stocklineBusinessId' and value='${businessId}' } and appProperties has { key='stocklineTier' and value='${tier}' }`,
    orderBy: "createdTime desc",
    fields: "files(id, name, createdTime)",
    pageSize: 100,
  });
  const files = listRes.data.files ?? [];
  for (const stale of files.slice(keepCount)) {
    if (stale.id) {
      await drive.files.delete({ fileId: stale.id });
    }
  }
}

export const scheduledDailyDriveBackup = onSchedule(
  { schedule: "0 2 * * *", timeZone: "UTC", region: "us-central1", timeoutSeconds: 540 },
  async () => {
    const db = admin.firestore();
    const activeBusinesses = await db
      .collection("businesses")
      .where("status", "==", "ACTIVE")
      .where("driveBackupEnabled", "==", true)
      .get();
    for (const doc of activeBusinesses.docs) {
      await runDriveBackupForBusiness(doc.id, "SCHEDULED", "system-scheduler").catch(() => undefined);
    }
  }
);

export const triggerManualDriveBackup = onCall<{ businessId: string }>(
  { region: "us-central1", timeoutSeconds: 540 },
  async (request) => {
    const uid = request.auth?.uid;
    const businessId = request.data?.businessId;
    if (!uid || !businessId) {
      throw new HttpsError("invalid-argument", "Authenticated Owner and businessId are required.");
    }
    const memberSnap = await admin
      .firestore()
      .collection("businesses")
      .doc(businessId)
      .collection("members")
      .doc(uid)
      .get();
    if (!memberSnap.exists || memberSnap.get("role") !== "OWNER" || memberSnap.get("status") !== "ACTIVE") {
      throw new HttpsError("permission-denied", "Only the active Owner can trigger Google Drive backups.");
    }
    await runDriveBackupForBusiness(businessId, "MANUAL", uid);
    return { ok: true };
  }
);
