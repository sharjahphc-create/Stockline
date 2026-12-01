import * as admin from "firebase-admin";

admin.initializeApp();

export { restoreBusinessBackup } from "./restoreBusinessBackup";
export { scheduledDailyDriveBackup, triggerManualDriveBackup } from "./scheduledDriveBackup";
