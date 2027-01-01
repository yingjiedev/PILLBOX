import { createHash } from 'node:crypto';

export const manifestName = 'latest.json';
export const checksumsName = 'SHA256SUMS.txt';
export const apkLimit = 150 * 1024 * 1024;
export const manifestLimit = 32 * 1024;
export const versionPattern = /^(0|[1-9]\d{0,8})(\.(0|[1-9]\d{0,8})){2}$/;

export function apkNames(versionName) {
  // Installed clients build their download URL from the original filename.
  const legacy = `PILLBOX-${versionName}.apk`;
  if (versionName === '0.2.0' || versionName === '0.3.0') return [legacy];
  return [`Interlude-v${versionName}.apk`, legacy];
}

export function sha256(bytes) {
  return createHash('sha256').update(bytes).digest('hex');
}

export function releaseChecksums(manifest, bytes) {
  const apks = apkNames(manifest.versionName).map(name => `${manifest.sha256}  ${name}\n`);
  return apks.join('') + `${sha256(bytes)}  ${manifestName}\n`;
}

export function validateManifest(value) {
  if (value?.schema !== 1 || typeof value.versionName !== 'string' ||
      !versionPattern.test(value.versionName) || value.versionName.trim() !== value.versionName ||
      !Number.isInteger(value.versionCode) || value.versionCode < 1 || value.versionCode > 2_100_000_000 ||
      !Number.isInteger(value.minSdk) || value.minSdk < 26 || value.minSdk > 2_147_483_647 ||
      !Number.isInteger(value.size) || value.size < 1 || value.size > apkLimit ||
      typeof value.sha256 !== 'string' || !/^[a-f0-9]{64}$/.test(value.sha256) || value.sha256.length !== 64 ||
      typeof value.notes !== 'string' || value.notes.length > 2000) {
    throw new Error('Invalid PILLBOX Android update manifest');
  }
  return value;
}
