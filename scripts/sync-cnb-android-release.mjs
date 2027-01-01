import { execFileSync } from 'node:child_process';
import { mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import {
  apkName, checksumsName, manifestLimit, manifestName, releaseChecksums, sha256, validateManifest, versionPattern,
} from './android-update-manifest.mjs';

const githubApi = 'https://api.github.com';
const cnbApi = 'https://api.cnb.cool';
const timeout = 120_000;
const githubHosts = new Set(['github.com', 'release-assets.githubusercontent.com', 'objects.githubusercontent.com']);
const cnbHosts = new Set(['cnb.cool', 'asset.cnb.cool']);

async function api(fetcher, address, token, method = 'GET', body, optional = false) {
  const headers = { Accept: 'application/json', Authorization: `Bearer ${token}` };
  if (body) headers['Content-Type'] = 'application/json';
  const response = await fetcher(address, {
    method, headers, body: body && JSON.stringify(body), redirect: 'error', signal: AbortSignal.timeout(timeout),
  });
  if (optional && response.status === 404) return null;
  if (!response.ok) throw new Error(`${method} ${new URL(address).hostname} returned HTTP ${response.status}`);
  // A successful CNB update can return HTTP 200 with an empty body.
  if (method === 'PATCH' || method === 'DELETE') {
    await response.body?.cancel();
    return null;
  }
  if (method === 'POST' && address.endsWith('/-/releases')) {
    const text = await response.text();
    return text.trim() ? JSON.parse(text) : null;
  }
  return response.json();
}

async function readAsset(fetcher, address, allowedHosts, limit) {
  const signal = AbortSignal.timeout(timeout);
  let url = new URL(address);
  for (let count = 0; count < 6; count += 1) {
    if (url.protocol !== 'https:' || !allowedHosts.has(url.hostname) || url.username || url.password || url.port) {
      throw new Error('Unexpected release asset host');
    }
    const response = await fetcher(url.href, { redirect: 'manual', signal });
    if ([301, 302, 303, 307, 308].includes(response.status)) {
      const redirect = response.headers.get('location');
      await response.body?.cancel();
      if (!redirect) throw new Error('Release attachment redirect is missing a location');
      url = new URL(redirect, url);
      continue;
    }
    if (response.status !== 200 || !response.body) {
      await response.body?.cancel();
      throw new Error(`Release attachment request returned HTTP ${response.status}`);
    }
    const chunks = [];
    let size = 0;
    for await (const chunk of response.body) {
      size += chunk.length;
      if (size > limit) throw new Error('Release attachment exceeded its size limit');
      chunks.push(chunk);
    }
    return Buffer.concat(chunks, size);
  }
  throw new Error('Too many release attachment redirects');
}

function cnRepositoryPath(repo) {
  if (!/^[A-Za-z0-9_-]+(\/[A-Za-z0-9_.-]+)+$/.test(repo ?? '') || repo.trim() !== repo ||
      repo.split('/').some(part => part === '.' || part === '..')) {
    throw new Error('CNB_REPOSITORY must be a CNB repository path, for example InterludeLab/Interlude');
  }
  return repo;
}

function stable(release) {
  return release && !release.draft && !release.prerelease;
}

async function upload(fetcher, apiBase, token, id, asset, overwrite) {
  const releaseApi = `${apiBase}/${encodeURIComponent(id)}`;
  const uploadTarget = await api(fetcher, `${releaseApi}/asset-upload-url`, token, 'POST', {
    asset_name: asset.name, size: asset.bytes.length, overwrite,
  });
  const uploadUrl = new URL(uploadTarget.upload_url);
  const verifyValue = uploadTarget.verify_url;
  const verifyUrl = new URL(verifyValue.startsWith('https://') ? verifyValue : decodeURIComponent(verifyValue));
  if (uploadUrl.protocol !== 'https:' || uploadUrl.username || uploadUrl.password ||
      verifyUrl.origin !== cnbApi || !verifyUrl.href.startsWith(`${releaseApi}/asset-upload-confirmation/`)) {
    throw new Error('Unexpected CNB upload or confirmation address');
  }
  const response = await fetcher(uploadUrl.href, {
    method: 'PUT', body: asset.bytes, redirect: 'error', signal: AbortSignal.timeout(timeout),
    headers: { 'Content-Type': 'application/octet-stream', 'Content-Length': String(asset.bytes.length) },
  });
  await response.body?.cancel();
  if (!response.ok) throw new Error(`CNB object upload returned HTTP ${response.status}`);
  const confirmation = await fetcher(verifyUrl.href, {
    method: 'POST', headers: { Authorization: `Bearer ${token}`, Accept: 'application/json' },
    redirect: 'error', signal: AbortSignal.timeout(timeout),
  });
  await confirmation.body?.cancel();
  if (!confirmation.ok) throw new Error(`CNB upload confirmation returned HTTP ${confirmation.status}`);
}

export async function syncRelease({ githubRepo, cnbRepo, githubToken, cnbToken, pushTag, fetcher = fetch }) {
  const git = `${githubApi}/repos/${githubRepo}/releases`;
  const cnb = `${cnbApi}/${cnRepositoryPath(cnbRepo)}/-/releases`;
  const github = (path) => api(fetcher, `${git}${path}`, githubToken, 'GET', undefined, true);
  const cnbGet = (path) => api(fetcher, `${cnb}${path}`, cnbToken, 'GET', undefined, true);
  const patch = (id, data) => api(fetcher, `${cnb}/${encodeURIComponent(id)}`, cnbToken, 'PATCH', data);
  const latest = await github('/latest');

  // CNB may choose another release after withdrawing its current Latest.
  const withdrawn = new Set();
  for (let mirrored = await cnbGet('/latest'); mirrored && mirrored.tag_name !== latest?.tag_name;) {
    const upstream = latest && await github(`/tags/${encodeURIComponent(mirrored.tag_name)}`);
    if (stable(upstream)) break;
    if (withdrawn.has(mirrored.id)) throw new Error('Withdrawn CNB release still appears as Latest');
    await patch(mirrored.id, { prerelease: true, make_latest: 'false' });
    withdrawn.add(mirrored.id);
    mirrored = await cnbGet('/latest');
  }

  if (!latest) return 'GitHub has no published stable release';
  if (!stable(latest)) throw new Error('GitHub Latest must be a published stable release');
  const tag = latest.tag_name;
  if (!latest.assets.some(asset => asset.name === manifestName)) {
    if (tag === 'v0.2.0') return 'The legacy v0.2.0 release has no update manifest';
    throw new Error(`GitHub Latest ${tag} is missing ${manifestName}`);
  }
  const githubDownload = `https://github.com/${githubRepo}/releases/download/${encodeURIComponent(tag)}`;
  const manifest = await readAsset(fetcher, `${githubDownload}/${manifestName}`, githubHosts, manifestLimit);
  const release = validateManifest(JSON.parse(manifest.toString('utf8')));
  if (tag !== `v${release.versionName}`) throw new Error('GitHub tag and APK version do not match');
  const name = apkName(release.versionName);
  if (!latest.assets.some(asset => asset.name === name && asset.size === release.size)) {
    throw new Error(`GitHub release is missing ${name} described by its manifest`);
  }
  const apk = await readAsset(fetcher, `${githubDownload}/${name}`, githubHosts, release.size);
  if (apk.length !== release.size || sha256(apk) !== release.sha256) throw new Error('GitHub APK digest mismatch');
  const checksums = await readAsset(fetcher, `${githubDownload}/${checksumsName}`, githubHosts, 1024);
  if (checksums.toString('utf8') !== releaseChecksums(release, manifest)) {
    throw new Error('GitHub checksums do not match the APK and manifest');
  }

  const cnbTag = `/tags/${tag}`;
  const cnbName = `Interlude ${tag}`;
  let mirror = await cnbGet(cnbTag);
  if (!mirror) {
    const commit = await pushTag(tag);
    mirror = await api(fetcher, cnb, cnbToken, 'POST', {
      tag_name: tag, target_commitish: commit, name: cnbName,
      body: latest.body || '',
      prerelease: true, make_latest: 'false',
    }) ?? await cnbGet(cnbTag);
    if (!mirror?.id) throw new Error(`Cannot find the newly created CNB release ${tag}`);
  }
  const license = readFileSync(new URL('../LICENSE', import.meta.url), 'utf8').replaceAll('\r\n', '\n');
  // Only the exact attachment produced by the old mirror can be replaced after publication.
  const legacyLicense = Buffer.from(
    `PILLBOX ${tag} · 源码下载\nhttps://github.com/${githubRepo}/archive/refs/tags/${tag}.zip\n\n${license}`,
  );
  const assets = [
    { name, bytes: apk },
    { name: checksumsName, bytes: checksums },
    { name: 'LICENSE.txt', bytes: Buffer.from(license), previous: legacyLicense },
    { name: manifestName, bytes: manifest },
  ];
  const cnbDownload = `https://cnb.cool/${cnbRepo}/-/releases/download/${tag}`;
  for (const asset of assets) {
    const existing = mirror.assets?.some(info => info.name === asset.name) ?? false;
    const address = `${cnbDownload}/${asset.name}`;
    if (existing) {
      const limit = Math.max(asset.bytes.length, asset.previous?.length ?? 0, manifestLimit);
      const remote = await readAsset(fetcher, address, cnbHosts, limit);
      if (asset.bytes.equals(remote)) continue;
      if (!mirror.prerelease && !asset.previous?.equals(remote)) {
        throw new Error(`Published CNB attachment ${asset.name} differs from the expected content`);
      }
    }
    await upload(fetcher, cnb, cnbToken, mirror.id, asset, existing);
    const remote = await readAsset(fetcher, address, cnbHosts, asset.bytes.length);
    if (!asset.bytes.equals(remote)) throw new Error(`CNB attachment verification failed: ${asset.name}`);
  }
  if ((await github('/latest'))?.tag_name !== tag) {
    throw new Error('GitHub Latest changed while mirroring; run the mirror again');
  }
  // Update only the old generated title and footer, preserving manual CNB edits.
  const changes = {};
  if (mirror.name === `PILLBOX ${tag}`) changes.name = cnbName;
  const footer = `\n\n[对应版本的源代码](https://github.com/${githubRepo}/releases/tag/${tag})`;
  if (mirror.body?.endsWith(footer)) {
    changes.body = mirror.body.slice(0, -footer.length).trimEnd();
  }
  if (Object.keys(changes).length) {
    await patch(mirror.id, changes);
    const updated = await cnbGet(cnbTag);
    for (const [field, value] of Object.entries(changes)) {
      if (updated?.[field] !== value) throw new Error(`CNB release ${field} did not update for ${tag}`);
    }
  }
  if (!mirror.is_latest || mirror.prerelease) {
    await patch(mirror.id, { prerelease: false, make_latest: 'true' });
    const promoted = await cnbGet('/latest');
    if (!stable(promoted) || promoted.tag_name !== tag) throw new Error(`CNB Latest is not yet ${tag}`);
  }
  return `CNB Latest verified at ${tag}`;
}

export function pushDownloadTag(remote, tag, authEnv = {}) {
  if (tag !== tag.trim() || !tag.startsWith('v') || !versionPattern.test(tag.slice(1))) {
    throw new Error('Invalid CNB download tag');
  }
  const directory = mkdtempSync(join(tmpdir(), 'pillbox-cnb-downloads-'));
  const env = {
    ...process.env, ...authEnv, GIT_TERMINAL_PROMPT: '0',
    GIT_AUTHOR_NAME: 'PILLBOX Release', GIT_COMMITTER_NAME: 'PILLBOX Release',
    GIT_AUTHOR_EMAIL: '41898282+github-actions[bot]@users.noreply.github.com',
    GIT_COMMITTER_EMAIL: '41898282+github-actions[bot]@users.noreply.github.com',
    GIT_AUTHOR_DATE: '2026-01-01T00:00:00Z', GIT_COMMITTER_DATE: '2026-01-01T00:00:00Z',
  };
  for (const key of ['GIT_DIR', 'GIT_WORK_TREE', 'GIT_COMMON_DIR', 'GIT_INDEX_FILE', 'GIT_OBJECT_DIRECTORY', 'GIT_ALTERNATE_OBJECT_DIRECTORIES']) {
    delete env[key];
  }
  const git = (args, options) => execFileSync('git', args, { cwd: directory, env, encoding: 'utf8', ...options });
  try {
    git(['init', '--bare', '--object-format=sha1', '--initial-branch=release-assets']);
    const tree = git(['mktree'], { input: '' }).trim();
    const commit = git(['commit-tree', '--no-gpg-sign', tree, '-m', 'CNB release attachments']).trim();
    git(['push', remote, `${commit}:refs/heads/release-assets`, `${commit}:refs/tags/${tag}`]);
    return commit;
  } finally {
    rmSync(directory, { recursive: true, force: true });
  }
}

// One-time migration, limited to the four releases whose files were verified before dispatch.
export async function cleanInterlude(token, fetcher = fetch) {
  const repo = 'InterludeLab/Interlude';
  const base = `${cnbApi}/${repo}/-/releases`;
  const digests = [
    '2dd2d251957a238b8d48b05fd6072528aba03dab0532b73fd7c111052bbe2506',
    'c2e251a17afb211c23110361cbfe60aba20d0b4ac15c9ae5c16f05d340e951ef',
    '3711c52afa1984718b92c6cd929737b6c4cd0d1283d9017e9361f9fbcab35bf0',
    '6288f008dad9b44e68c0c5b0389638cdaaa19a3a00e6a34482cb2788a67fa618',
  ];
  for (const [i, digest] of digests.entries()) {
    const version = `0.4.${i}`;
    const tag = `v${version}`;
    const primary = apkName(version);
    const legacy = `PILLBOX-${version}.apk`;
    const get = () => api(fetcher, `${base}/tags/${tag}`, token);
    const read = (name, limit) => readAsset(fetcher, `https://cnb.cool/${repo}/-/releases/download/${tag}/${name}`, cnbHosts, limit);
    const mirror = await get();
    if (!mirror.id || mirror.tag_name !== tag || !stable(mirror)) throw new Error(`Unexpected release ${tag}`);
    const manifest = await read(manifestName, manifestLimit);
    const info = validateManifest(JSON.parse(manifest.toString()));
    if (info.versionName !== version || info.sha256 !== digest || sha256(await read(primary, info.size)) !== digest) {
      throw new Error(`Unexpected Interlude APK ${tag}`);
    }
    const duplicate = mirror.assets.find(a => a.name === legacy);
    if (duplicate && (!duplicate.id || sha256(await read(legacy, info.size)) !== digest)) {
      throw new Error(`Unexpected duplicate ${tag}`);
    }
    const sums = Buffer.from(releaseChecksums(info, manifest));
    const old = Buffer.from(`${digest}  ${primary}\n${digest}  ${legacy}\n${sha256(manifest)}  ${manifestName}\n`);
    const current = await read(checksumsName, 1024);
    if (current.equals(old)) {
      await upload(fetcher, base, token, mirror.id, { name: checksumsName, bytes: sums }, true);
    }
    if (!(await read(checksumsName, 1024)).equals(sums)) throw new Error(`Unexpected checksums ${tag}`);
    if (duplicate) {
      await api(fetcher, `${base}/${encodeURIComponent(mirror.id)}/assets/${encodeURIComponent(duplicate.id)}`, token, 'DELETE');
    }
    const updated = await get();
    if (updated.assets.some(a => a.name === legacy) || !updated.assets.some(a => a.name === primary)) {
      throw new Error(`Unexpected attachment list ${tag}`);
    }
    console.log(`Verified ${tag}, duplicate removed: ${Boolean(duplicate)}`);
  }
}

async function main() {
  const { CNB_REPOSITORY, CNB_TOKEN, GITHUB_REPOSITORY, GH_TOKEN } = process.env;
  if (!CNB_REPOSITORY || !CNB_TOKEN || !GITHUB_REPOSITORY || !GH_TOKEN) {
    throw new Error('CNB_REPOSITORY, CNB_TOKEN, GITHUB_REPOSITORY and GH_TOKEN are required');
  }
  if (process.env.CLEAN_INTERLUDE === 'true') {
    if (CNB_REPOSITORY !== 'InterludeLab/Interlude') throw new Error('Unexpected CNB target');
    return cleanInterlude(CNB_TOKEN);
  }
  const credential = Buffer.from(`cnb:${CNB_TOKEN}`).toString('base64');
  const target = `https://cnb.cool/${cnRepositoryPath(CNB_REPOSITORY)}.git`;
  const pushTag = (tag) => pushDownloadTag(target, tag, {
    GIT_CONFIG_COUNT: '2',
    GIT_CONFIG_KEY_0: 'http.https://cnb.cool/.extraHeader',
    GIT_CONFIG_VALUE_0: `Authorization: Basic ${credential}`,
    GIT_CONFIG_KEY_1: 'http.followRedirects', GIT_CONFIG_VALUE_1: 'false',
  });
  console.log(await syncRelease({
    githubRepo: GITHUB_REPOSITORY, cnbRepo: CNB_REPOSITORY, githubToken: GH_TOKEN, cnbToken: CNB_TOKEN, pushTag,
  }));
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  main().catch(error => {
    console.error(error.message);
    process.exitCode = 1;
  });
}
