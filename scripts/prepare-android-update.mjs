import { execFileSync } from 'node:child_process';
import { readFileSync, statSync, writeFileSync } from 'node:fs';
import { basename, dirname, join } from 'node:path';
import {
  apkLimit, apkNames, checksumsName, manifestName, releaseChecksums, sha256, validateManifest,
} from './android-update-manifest.mjs';

const releaseCertificate = 'cce8c7524514afb4329039c9b8672c748233c60e1f807240e8f24e36f8076821';

function prepare(apkPath, notesPath) {
  const sdk = process.env.ANDROID_HOME || process.env.ANDROID_SDK_ROOT;
  if (!apkPath || !notesPath || !sdk) {
    throw new Error('Set ANDROID_HOME and run: node scripts/prepare-android-update.mjs Interlude-vx.y.z.apk release-notes.txt');
  }
  const tools = join(sdk, 'build-tools', '36.0.0');
  const exe = process.platform === 'win32' ? '.exe' : '';
  const java = process.env.JAVA_HOME ? join(process.env.JAVA_HOME, 'bin', `java${exe}`) : 'java';
  const size = statSync(apkPath).size;
  if (size < 1 || size > apkLimit) throw new Error('APK size is outside the updater limit');

  const badging = execFileSync(join(tools, `aapt${exe}`), ['dump', 'badging', apkPath], { encoding: 'utf8' });
  const metadata = badging.match(/^package: name='com\.pillbox\.app' versionCode='(\d+)' versionName='([^']+)'/m);
  const minSdk = badging.match(/^sdkVersion:'(\d+)'/m);
  const versionCodeMajor = badging.match(/\bversionCodeMajor='(\d+)'/)?.[1] ?? '0';
  if (!metadata || !minSdk || versionCodeMajor !== '0') {
    throw new Error('Expected a com.pillbox.app APK with a standard Android version code and minimum SDK');
  }
  const [, code, versionName] = metadata;
  const [primary, ...aliases] = apkNames(versionName);
  if (basename(apkPath) !== primary) throw new Error(`Name the APK ${primary}`);

  const signature = execFileSync(java, ['-jar', join(tools, 'lib', 'apksigner.jar'), 'verify', '--print-certs', apkPath], {
    encoding: 'utf8',
  });
  const signers = [...signature.matchAll(/^Signer #\d+ certificate SHA-256 digest: ([a-fA-F0-9]+)\r?$/gm)];
  if (signers.length !== 1 || signers[0][1].toLowerCase() !== releaseCertificate) {
    throw new Error('APK must use the same release certificate as PILLBOX v0.2.0');
  }

  const bytes = readFileSync(apkPath);
  if (bytes.length !== size) throw new Error('APK changed while preparing the release');
  const manifest = validateManifest({
    schema: 1,
    versionName,
    versionCode: Number(code),
    minSdk: Number(minSdk[1]),
    size,
    sha256: sha256(bytes),
    notes: readFileSync(notesPath, 'utf8').trim(),
  });
  const json = `${JSON.stringify(manifest, null, 2)}\n`;
  const dir = dirname(apkPath);
  for (const alias of aliases) writeFileSync(join(dir, alias), bytes);
  writeFileSync(join(dir, manifestName), json);
  writeFileSync(join(dir, checksumsName), releaseChecksums(manifest, json));
  console.log(`Prepared ${manifestName} and ${checksumsName} for v${versionName} (${code}).`);
}

try {
  prepare(...process.argv.slice(2));
} catch (error) {
  console.error(error.message);
  process.exitCode = 1;
}
