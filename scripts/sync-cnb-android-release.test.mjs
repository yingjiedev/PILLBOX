import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { releaseChecksums, sha256, validateManifest } from './android-update-manifest.mjs';
import { pushDownloadTag, syncRelease } from './sync-cnb-android-release.mjs';

const repo = 'example/PILLBOX';
const cnbRepo = 'example/Interlude';
const releasePath = `/${cnbRepo}/-/releases`;
const apk = Buffer.from('synthetic signed APK');
const fields = { schema: 1, versionName: '0.4.0', versionCode: 4, minSdk: 26, size: apk.length, sha256: sha256(apk), notes: '' };
const manifest = Buffer.from(JSON.stringify(fields));
const checksums = Buffer.from(releaseChecksums(fields, manifest));
const packageName = 'Interlude-v0.4.0.apk';
const legacyName = 'PILLBOX-0.4.0.apk';
const tag = 'v0.4.0';
const notes = '更新说明';
const license = readFileSync(new URL('../LICENSE', import.meta.url), 'utf8').replaceAll('\r\n', '\n');
const stable = {
  tag_name: tag, name: 'PILLBOX v0.4.0', draft: false, prerelease: false, body: notes,
  assets: [{ name: packageName, size: apk.length }, { name: legacyName, size: apk.length }, { name: 'latest.json', size: manifest.length }],
};
const json = (body, status = 200) => Response.json(body, { status });

function fixture({ failUpload, upstreamBytes = apk, legacy = false, emptyWrites = false, ignorePromotion = false, ignoreRename = false } = {}) {
  const calls = [];
  const files = new Map();
  const pending = new Map();
  let latestId = legacy ? 'old' : null;
  let staged = null;
  const old = { id: 'old', tag_name: 'v0.4.0', assets: [] };
  const githubLatest = legacy ? { ...stable, tag_name: 'v0.2.0', assets: [] } : stable;
  async function fetcher(address, options = {}) {
    const url = new URL(address);
    const { hostname, pathname } = url;
    const method = options.method || 'GET';
    const name = pathname.split('/').at(-1);
    calls.push(`${method} ${hostname}${pathname}`);
    if (hostname === 'api.github.com') {
      if (!legacy && pathname.endsWith(`/tags/${tag}`)) return json(stable);
      return pathname.endsWith('/latest') ? json(githubLatest) : json({}, 404);
    }
    if (hostname === 'github.com') {
      assert.equal(options.headers, undefined);
      if (name === 'SHA256SUMS.txt') return new Response(checksums);
      if (name === 'latest.json') return new Response(manifest);
      return new Response(name === legacyName ? upstreamBytes : apk);
    }
    if (hostname === 'cnb.cool') {
      assert.equal(options.headers, undefined);
      return new Response(files.get(name), { status: files.has(name) ? 200 : 404 });
    }
    if (hostname === 'storage.example') {
      assert.equal(options.headers.Authorization, undefined);
      if (name === failUpload) return new Response(null, { status: 500 });
      pending.set(name, options.body);
      return new Response(null, { status: 204 });
    }
    assert.equal(hostname, 'api.cnb.cool');
    assert.equal(options.headers.Authorization, 'Bearer cnb-test');
    if (method === 'GET' && name === 'latest') {
      if (latestId === 'newer') return json({ id: latestId, tag_name: 'v0.4.3', is_latest: true });
      if (latestId === 'old') return json(old);
      return latestId ? json(staged) : json({}, 404);
    }
    if (method === 'GET' && name === tag) return staged ? json(staged) : json({}, 404);
    if (method === 'POST' && pathname === releasePath) {
      const release = JSON.parse(options.body);
      assert.deepEqual(release, {
        tag_name: tag, target_commitish: 'commit', name: 'Interlude v0.4.0',
        body: notes,
        prerelease: true, make_latest: 'false',
      });
      staged = { ...release, id: 'stage', is_latest: false, assets: [] };
      return emptyWrites ? new Response(null, { status: 201 }) : json(staged, 201);
    }
    if (method === 'POST' && name === 'asset-upload-url') {
      const { asset_name, overwrite } = JSON.parse(options.body);
      assert.equal(overwrite, files.has(asset_name));
      return json({
        upload_url: `https://storage.example/${asset_name}`,
        verify_url: encodeURIComponent(`https://api.cnb.cool${releasePath}/stage/asset-upload-confirmation/token/${asset_name}`),
      });
    }
    if (method === 'POST' && pathname.includes('/asset-upload-confirmation/')) {
      files.set(name, pending.get(name));
      if (!staged.assets.some(asset => asset.name === name)) staged.assets.push({ name });
      return new Response(null, { status: 204 });
    }
    if (method === 'PATCH' && name === 'old') {
      assert.deepEqual(JSON.parse(options.body), { prerelease: true, make_latest: 'false' });
      latestId = null;
      return new Response(null, { status: 204 });
    }
    if (method === 'PATCH' && name === 'stage') {
      const change = JSON.parse(options.body);
      if ('name' in change || 'body' in change) {
        assert.ok(Object.keys(change).every(key => key === 'name' || key === 'body'));
        if ('name' in change && !ignoreRename) staged.name = change.name;
        if ('body' in change) staged.body = change.body;
        return new Response(null, { status: 200 });
      }
      assert.deepEqual(JSON.parse(options.body), { prerelease: false, make_latest: 'true' });
      assert.deepEqual(files.get(packageName), apk);
      assert.deepEqual(files.get(legacyName), apk);
      assert.deepEqual(files.get('SHA256SUMS.txt'), checksums);
      assert.deepEqual(files.get('latest.json'), manifest);
      staged = { ...staged, prerelease: false, is_latest: true };
      if (!ignorePromotion) latestId = 'stage';
      return new Response(null, { status: emptyWrites ? 200 : 204 });
    }
    assert.fail(`${method} ${address}`);
  }

  return {
    calls, files, get release() { return staged; },
    makeHistorical() { staged.is_latest = false; latestId = 'newer'; },
    run: (repairTag) => syncRelease({
      repairTag,
      githubRepo: repo, cnbRepo, githubToken: 'github-test', cnbToken: 'cnb-test', fetcher,
      pushTag: (ref) => { calls.push(`push ${ref}`); return 'commit'; },
    }),
  };
}

test('mirrors byte-identical assets before promoting, then verifies on retry', async () => {
  const mirror = fixture();
  await mirror.run();
  assert.equal(checksums.toString(), `${fields.sha256}  ${packageName}\n${fields.sha256}  ${legacyName}\n${sha256(manifest)}  latest.json\n`);
  const packageUpload = mirror.calls.indexOf(`PUT storage.example/${packageName}`);
  const checksumUpload = mirror.calls.indexOf('PUT storage.example/SHA256SUMS.txt');
  const manifestUpload = mirror.calls.indexOf('PUT storage.example/latest.json');
  const promote = mirror.calls.indexOf(`PATCH api.cnb.cool${releasePath}/stage`);
  assert.ok(packageUpload >= 0 && packageUpload < checksumUpload && checksumUpload < manifestUpload && manifestUpload < promote);
  mirror.calls.length = 0;
  await mirror.run();
  assert.ok(!mirror.calls.some(call => /^(PUT|PATCH|push)/.test(call)));
});

test('empty CNB create and update responses are verified by reading back the release', async () => {
  const mirror = fixture({ emptyWrites: true });
  assert.equal(await mirror.run(), 'CNB Latest verified at v0.4.0');
  assert.equal(mirror.calls.at(-1), `GET api.cnb.cool${releasePath}/latest`);
});

test('renames an existing PILLBOX release once without changing notes or uploading assets', async () => {
  const mirror = fixture();
  await mirror.run();
  mirror.release.name = stable.name;
  mirror.release.body = 'CNB 专属说明';
  mirror.calls.length = 0;
  await mirror.run();
  assert.equal(mirror.release.name, 'Interlude v0.4.0');
  assert.equal(mirror.release.body, 'CNB 专属说明');
  assert.deepEqual(mirror.calls.filter(call => !call.startsWith('GET ')), [`PATCH api.cnb.cool${releasePath}/stage`]);
  mirror.calls.length = 0;
  await mirror.run();
  assert.ok(mirror.calls.every(call => call.startsWith('GET ')));
});

test('reports a title update that CNB acknowledged but did not save', async () => {
  const mirror = fixture({ ignoreRename: true });
  await mirror.run();
  mirror.release.name = stable.name;
  await assert.rejects(mirror.run(), /CNB release name did not update/);
});

test('removes the generated footer and adds the plain license without overwriting notes or packages', async () => {
  const mirror = fixture();
  await mirror.run();
  assert.equal(mirror.release.body, notes);
  const custom = 'CNB 发布说明';
  mirror.release.name = 'Interlude · 自定义标题';
  mirror.release.body = `${custom}\n\n[对应版本的源代码](https://github.com/${repo}/releases/tag/${tag})`;
  mirror.files.delete('LICENSE.txt');
  mirror.release.assets = mirror.release.assets.filter(asset => asset.name !== 'LICENSE.txt');
  mirror.calls.length = 0;
  await mirror.run();
  assert.equal(mirror.release.body, custom);
  assert.equal(mirror.release.name, 'Interlude · 自定义标题');
  assert.deepEqual(mirror.calls.filter(call => call.startsWith('PUT ')), ['PUT storage.example/LICENSE.txt']);
  assert.equal(mirror.files.get('LICENSE.txt').toString(), license);
});

test('replaces only the published legacy license and skips it on retry', async () => {
  const mirror = fixture();
  await mirror.run();
  assert.equal(mirror.files.get('LICENSE.txt').toString(), license);
  const header = `PILLBOX ${tag} · 源码下载\nhttps://github.com/${repo}/archive/refs/tags/${tag}.zip\n\n`;
  mirror.files.set('LICENSE.txt', Buffer.from(header + license));
  mirror.calls.length = 0;
  await mirror.run();
  assert.equal(mirror.files.get('LICENSE.txt').toString(), license);
  assert.deepEqual(mirror.calls.filter(call => /^(PUT|PATCH|push)/.test(call)), ['PUT storage.example/LICENSE.txt']);
  mirror.calls.length = 0;
  await mirror.run();
  assert.ok(!mirror.calls.some(call => /^(PUT|PATCH|push)/.test(call)));
});

test('preserves unexpected published licenses and other attachments', async () => {
  for (const name of ['LICENSE.txt', packageName, legacyName, 'SHA256SUMS.txt', 'latest.json']) {
    const mirror = fixture();
    await mirror.run();
    mirror.files.set(name, Buffer.from('custom content'));
    mirror.calls.length = 0;
    await assert.rejects(mirror.run(), /Published CNB attachment/);
    assert.ok(!mirror.calls.some(call => /^(PUT|PATCH|push)/.test(call)));
  }
});

test('a successful update response alone cannot confirm CNB Latest', async () => {
  const mirror = fixture({ emptyWrites: true, ignorePromotion: true });
  await assert.rejects(mirror.run(), /CNB Latest is not yet/);
});

test('an upstream APK mismatch never creates a mirror', async () => {
  const mirror = fixture({ upstreamBytes: Buffer.alloc(apk.length) });
  await assert.rejects(mirror.run(), /APK digest mismatch/);
  assert.ok(!mirror.calls.some(call => /^(push|POST|PATCH)/.test(call)));
});

test('a broken manifest upload leaves the new release staged', async () => {
  const mirror = fixture({ failUpload: 'latest.json' });
  await assert.rejects(mirror.run(), /object upload returned HTTP 500/);
  assert.ok(!mirror.calls.some(call => call.startsWith('PATCH')));
});

test('withdraws a CNB release removed from GitHub even when legacy becomes Latest', async () => {
  const mirror = fixture({ legacy: true });
  await assert.match(await mirror.run(), /legacy v0\.2\.0/);
  assert.ok(mirror.calls.includes(`PATCH api.cnb.cool${releasePath}/old`));
});

test('manifest rejects filenames disguised as versions and non-integer codes', () => {
  assert.throws(() => validateManifest({ ...fields, versionName: '../0.3.0' }));
  assert.throws(() => validateManifest({ ...fields, versionCode: 2.7 }));
});

test('CNB tags share a single empty root commit without copying source or history', () => {
  const bare = mkdtempSync(join(tmpdir(), 'pillbox-cnb-test-'));
  const git = (...args) => execFileSync('git', args, { cwd: bare, encoding: 'utf8' }).trim();
  try {
    git('init', '--bare', '--initial-branch=release-assets');
    const first = pushDownloadTag(bare, 'v0.3.0');
    assert.equal(pushDownloadTag(bare, 'v0.4.0'), first);
    assert.equal(pushDownloadTag(bare, 'v0.3.0'), first);
    assert.equal(git('rev-list', '--all', '--count'), '1');
    assert.equal(git('ls-tree', '-r', 'refs/tags/v0.4.0'), '');
    assert.equal(git('rev-parse', 'refs/heads/release-assets'), first);
  } finally {
    rmSync(bare, { recursive: true, force: true });
  }
});

test('repairs only the missing historical compatibility APK and verifies retries without writing', async () => {
  const mirror = fixture();
  await mirror.run();
  mirror.makeHistorical();
  mirror.files.delete(legacyName);
  mirror.release.assets = mirror.release.assets.filter(asset => asset.name !== legacyName);
  mirror.calls.length = 0;
  assert.equal(await mirror.run(tag), `CNB ${legacyName} verified; Latest remains v0.4.3`);
  assert.deepEqual(mirror.files.get(legacyName), apk);
  assert.deepEqual(mirror.calls.filter(call => !call.startsWith('GET ')), [
    `POST api.cnb.cool${releasePath}/stage/asset-upload-url`,
    `PUT storage.example/${legacyName}`,
    `POST api.cnb.cool${releasePath}/stage/asset-upload-confirmation/token/${legacyName}`,
  ]);
  mirror.calls.length = 0;
  await mirror.run(tag);
  assert.ok(mirror.calls.every(call => call.startsWith('GET ')));
});

test('historical repair rejects invalid, missing, current or withdrawn releases before writing', async () => {
  const mirror = fixture();
  await assert.rejects(mirror.run('../v0.4.0'), /Expected a release tag/);
  await assert.rejects(mirror.run(tag), /matching published/);
  await mirror.run();
  mirror.calls.length = 0;
  await assert.rejects(mirror.run(tag), /normal sync/);
  mirror.makeHistorical();
  mirror.release.prerelease = true;
  await assert.rejects(mirror.run(tag), /matching published/);
  assert.ok(mirror.calls.every(call => call.startsWith('GET ')));
});

test('historical repair refuses mismatched files without overwriting any published asset', async () => {
  const mirror = fixture();
  await mirror.run();
  mirror.makeHistorical();
  mirror.calls.length = 0;
  for (const name of ['latest.json', 'SHA256SUMS.txt', packageName, legacyName]) {
    const original = mirror.files.get(name);
    mirror.files.set(name, Buffer.from('bad'));
    await assert.rejects(mirror.run(tag), /CNB attachment mismatch/);
    mirror.files.set(name, original);
  }
  assert.ok(mirror.calls.every(call => call.startsWith('GET ')));
});
