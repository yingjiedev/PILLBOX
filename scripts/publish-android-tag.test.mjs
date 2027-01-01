import assert from 'node:assert/strict';
import { test } from 'node:test';
import { publishTag } from './publish-android-tag.mjs';
import { apkNames, releaseChecksums, sha256 } from './android-update-manifest.mjs';

const tag = 'v0.3.0';
const manifest = {
  schema: 1, versionName: '0.3.0', versionCode: 3, minSdk: 26, size: 123, sha256: '0'.repeat(64), notes: '更新说明',
};
const assets = ['PILLBOX-0.3.0.apk', 'SHA256SUMS.txt', 'latest.json'];
const release = (tagName, { draft = false, prerelease = false, files = [], body = '' } = {}) => ({
  tag_name: tagName, draft, prerelease, assets: files.map(name => ({ name })), body,
});

function fixture(releases, manifests = new Map()) {
  const writes = [];
  return {
    writes,
    github: {
      list: () => releases,
      manifest: (versionTag) => manifests.get(versionTag),
      createDraft: (...args) => writes.push(['draft', ...args]),
      upload: (...args) => writes.push(['upload', ...args]),
      promote: (...args) => writes.push(['publish', ...args]),
    },
  };
}

test('publishes only after uploading all update assets to a draft', () => {
  const { github, writes } = fixture([release('v0.2.0')]);
  assert.match(publishTag(tag, manifest, github), /published as GitHub Latest/);
  assert.deepEqual(writes, [
    ['draft', tag, '更新说明\n\n<!-- pillbox-android-tag-release -->\n'],
    ['upload', tag, assets],
    ['publish', tag],
  ]);
});

test('publishes the Interlude filename with an identical in-app update copy from v0.4.0 onward', () => {
  const next = { ...manifest, versionName: '0.4.0', versionCode: 4 };
  const { github, writes } = fixture([release(tag, { files: assets })], new Map([[tag, manifest]]));
  publishTag('v0.4.0', next, github);
  assert.deepEqual(writes[1], ['upload', 'v0.4.0', [
    'Interlude-v0.4.0.apk', 'PILLBOX-0.4.0.apk', 'SHA256SUMS.txt', 'latest.json',
  ]]);
  assert.deepEqual(apkNames('1.12.30'), ['Interlude-v1.12.30.apk', 'PILLBOX-1.12.30.apk']);
  const json = JSON.stringify(manifest);
  assert.equal(releaseChecksums(manifest, json), `${manifest.sha256}  PILLBOX-0.3.0.apk\n${sha256(json)}  latest.json\n`);
});

test('rejects tags that differ from the APK and codes already used by a withdrawn release', () => {
  const older = release('v0.2.9', { prerelease: true, files: ['latest.json'] });
  const { github, writes } = fixture([older], new Map([[older.tag_name, { ...manifest, versionName: '0.2.9' }]]));
  assert.throws(() => publishTag('v0.3.1', manifest, github), /tag must match/);
  assert.throws(() => publishTag(tag, manifest, github), /versionCode above 3/);
  assert.deepEqual(writes, []);
});

test('resumes its own draft and leaves a manual draft alone', () => {
  const manual = fixture([release(tag, { draft: true })]);
  assert.throws(() => publishTag(tag, manifest, manual.github), /outside the tag workflow/);
  assert.deepEqual(manual.writes, []);
  const interrupted = fixture([release(tag, { draft: true, body: '<!-- pillbox-android-tag-release -->' })]);
  publishTag(tag, manifest, interrupted.github);
  assert.deepEqual(interrupted.writes, [['upload', tag, assets], ['publish', tag]]);
});

test('retrying a published tag preserves the existing assets', () => {
  const previous = fixture([release(tag, { files: assets })], new Map([[tag, manifest]]));
  assert.match(publishTag(tag, manifest, previous.github), /already published/);
  assert.throws(() => publishTag(tag, { ...manifest, versionCode: 4 }, previous.github), /different release metadata/);
  assert.deepEqual(previous.writes, []);
});
