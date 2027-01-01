import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import {
  apkNames, checksumsName, manifestLimit, manifestName, validateManifest, versionPattern,
} from './android-update-manifest.mjs';

const pipelineMarker = '<!-- pillbox-android-tag-release -->';
const legacyVersion = '0.2.0';
const legacyVersionCode = 2;

function isStableTag(tag) {
  return typeof tag === 'string' && tag[0] === 'v' && tag === tag.trim() && versionPattern.test(tag.slice(1));
}

function compareVersions(left, right) {
  const parts = right.split('.').map(Number);
  return left.split('.').map(Number).reduce((order, value, index) => order || value - parts[index], 0);
}

export function publishTag(tag, manifest, github) {
  validateManifest(manifest);
  if (!isStableTag(tag) || tag !== `v${manifest.versionName}`) {
    throw new Error('The release tag must match the signed APK versionName');
  }

  const releases = github.list();
  const existing = releases.find(release => release.tag_name === tag);
  const readManifest = (release) => {
    const info = validateManifest(github.manifest(release.tag_name));
    if (`v${info.versionName}` !== release.tag_name) throw new Error(`Manifest has the wrong version for ${release.tag_name}`);
    return info;
  };
  const artifacts = [...apkNames(manifest.versionName), checksumsName, manifestName];
  if (existing && !existing.draft) {
    if (existing.prerelease || !artifacts.every(name => existing.assets.some(asset => asset.name === name)) ||
        readManifest(existing).versionCode !== manifest.versionCode) {
      throw new Error(`${tag} already exists with different release metadata`);
    }
    return `${tag} is already published`;
  }
  if (existing && !existing.body?.includes(pipelineMarker)) {
    throw new Error(`${tag} already has a draft created outside the tag workflow`);
  }

  let highestPublishedVersion = legacyVersion;
  let highestCode = legacyVersionCode;
  for (const release of releases) {
    if (!isStableTag(release.tag_name) || release.tag_name === tag) continue;
    const version = release.tag_name.slice(1);
    if (release.assets.some(asset => asset.name === manifestName)) {
      highestCode = Math.max(highestCode, readManifest(release).versionCode);
    } else if (!release.draft && !release.prerelease && version !== legacyVersion) {
      throw new Error(`Cannot verify versionCode for the published release ${release.tag_name}`);
    }
    if (!release.draft && !release.prerelease && compareVersions(version, highestPublishedVersion) > 0) {
      highestPublishedVersion = version;
    }
  }
  if (compareVersions(manifest.versionName, highestPublishedVersion) <= 0 || manifest.versionCode <= highestCode) {
    throw new Error(`Use a version above ${highestPublishedVersion} and a versionCode above ${highestCode}`);
  }

  if (!existing) github.createDraft(tag, `${manifest.notes}\n\n${pipelineMarker}\n`);
  github.upload(tag, artifacts);
  github.promote(tag);
  return `${tag} is published as GitHub Latest`;
}

function main(tag, directory) {
  const repo = process.env.GITHUB_REPOSITORY;
  if (!isStableTag(tag) || !directory || !repo || !process.env.GH_TOKEN) {
    throw new Error('Provide a stable tag, an update asset directory, GITHUB_REPOSITORY and GH_TOKEN');
  }
  const manifest = JSON.parse(readFileSync(join(directory, manifestName), 'utf8'));
  const gh = (args, options) => execFileSync('gh', args, { encoding: 'utf8', ...options });
  const github = {
    list() {
      return JSON.parse(gh(['api', '--paginate', '--slurp', `repos/${repo}/releases?per_page=100`])).flat();
    },
    manifest(releaseTag) {
      return JSON.parse(gh(['release', 'download', releaseTag, '--repo', repo, '--pattern', manifestName, '--output', '-'], {
        maxBuffer: manifestLimit,
      }));
    },
    createDraft(releaseTag, notes) {
      gh(['release', 'create', releaseTag, '--repo', repo, '--verify-tag', '--draft', '--title', `PILLBOX ${releaseTag}`, '--notes-file', '-'], { input: notes });
    },
    upload(releaseTag, files) {
      gh(['release', 'upload', releaseTag, '--repo', repo, '--clobber', ...files.map(file => join(directory, file))]);
    },
    promote(releaseTag) {
      gh(['release', 'edit', releaseTag, '--repo', repo, '--draft=false', '--latest', '--verify-tag']);
    },
  };
  console.log(publishTag(tag, manifest, github));
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  try {
    main(...process.argv.slice(2));
  } catch (error) {
    console.error(error.message);
    process.exitCode = 1;
  }
}
