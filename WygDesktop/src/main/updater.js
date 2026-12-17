'use strict';
/**
 * "Check for updates": every build of the app branch is published to the GitHub release
 * wygdesktop-latest together with desktop-version.json. A newer build is downloaded and installed.
 */
const { app, shell } = require('electron');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { spawn, execFile } = require('child_process');
const net = require('./net');

const BASE = 'https://github.com/wyglaf01/WygTV-AndroidTV/releases/download/wygdesktop-latest/';
const FILES = { win32: 'WygDesktop-Setup.exe', appimage: 'WygDesktop-linux.AppImage', deb: 'WygDesktop-linux.deb',
  // WygTV-Mac: one disk image for Apple Silicon (M1 and newer) and one for Intel Macs.
  mac: process.arch === 'arm64' ? 'WygTV-Mac-AppleSilicon.dmg' : 'WygTV-Mac-Intel.dmg' };

function newer(a, b) {
  const pa = String(a).split('.').map(Number), pb = String(b).split('.').map(Number);
  for (let i = 0; i < 3; i++) { if ((pa[i] || 0) !== (pb[i] || 0)) return (pa[i] || 0) > (pb[i] || 0); }
  return false;
}

async function check(current) {
  const info = await net.json(BASE + 'desktop-version.json?t=' + Date.now(), { timeout: 15000 });
  const kind = process.platform === 'win32' ? 'win32' : process.platform === 'darwin' ? 'mac' : process.env.APPIMAGE ? 'appimage' : 'deb';
  return { current, latest: info.version, available: newer(info.version, current), kind, url: BASE + FILES[kind], notes: info.notes || '' };
}

async function download(url, file, progress) {
  const res = await net.get(url, { timeout: 600000 });
  const total = +res.headers.get('content-length') || 0;
  const out = fs.createWriteStream(file);
  let got = 0, last = -1;
  for await (const chunk of res.body) {
    got += chunk.length;
    out.write(chunk);
    const pct = total ? Math.round(got * 100 / total) : -1;
    if (pct !== last) { last = pct; if (pct >= 0) progress(pct); }
  }
  await new Promise((r) => out.end(r));
}

function which(names) {
  const dirs = (process.env.PATH || '').split(':').concat(['/usr/bin', '/bin', '/usr/sbin', '/sbin']);
  for (const n of names) for (const d of dirs) {
    const f = path.join(d, n);
    try { fs.accessSync(f, fs.constants.X_OK); return f; } catch (_) { /* keep looking */ }
  }
  return null;
}

function run(cmd, args) {
  return new Promise((resolve) => {
    execFile(cmd, args, { maxBuffer: 4 * 1024 * 1024 }, (err, stdout, stderr) =>
      resolve({ code: err ? (typeof err.code === 'number' ? err.code : 1) : 0, out: String(stdout || '') + String(stderr || '') }));
  });
}

/*
 * Ubuntu .deb: download the new package and install it right here. Installing a package needs the
 * administrator, so Ubuntu's own password window (pkexec / polkit) asks for it; then the app restarts
 * into the new version. apt-get is used so any missing dependencies are installed too.
 */
async function installDeb(info, progress) {
  const file = path.join(os.tmpdir(), 'WygDesktop-update-' + info.latest + '.deb');
  await download(info.url, file, progress);
  fs.chmodSync(file, 0o644);
  const apt = which(['apt-get']), dpkg = which(['dpkg']);
  if (!apt && !dpkg) throw new Error('This system has no apt-get or dpkg to install the update with.');
  const pkg = apt ? [apt, 'install', '-y', '--allow-downgrades', '-o', 'Dpkg::Options::=--force-confnew', file] : [dpkg, '-i', file];
  const asRoot = typeof process.getuid === 'function' && process.getuid() === 0;
  const pkexec = asRoot ? null : which(['pkexec']);
  if (!asRoot && !pkexec) {
    // No password helper (very unusual on Ubuntu desktop): hand the file to the system's software installer.
    const err = await shell.openPath(file);
    if (err) throw new Error(err);
    return 'opened';
  }
  progress('install');
  const r = asRoot ? await run(pkg[0], pkg.slice(1)) : await run(pkexec, pkg);
  if (r.code === 126) throw new Error('The update was cancelled (no password given).');
  if (r.code === 127) throw new Error('Ubuntu did not allow the install (wrong password or not an administrator).');
  if (r.code !== 0) {
    const line = r.out.trim().split('\n').filter((l) => /^E:|error/i.test(l)).pop() || r.out.trim().split('\n').pop() || ('exit code ' + r.code);
    throw new Error('Installing the update failed: ' + line);
  }
  try { fs.unlinkSync(file); } catch (_) { /* fine */ }
  const launcher = path.join(path.dirname(process.execPath), 'wygdesktop');
  app.relaunch(fs.existsSync(launcher) ? { execPath: launcher, args: [] } : { args: [] });
  setTimeout(() => app.quit(), 300);
  return 'restarting';
}

async function install(info, progress) {
  if (info.kind === 'mac') { await shell.openExternal(info.url); return 'opened'; }
  if (info.kind === 'deb') return installDeb(info, progress);
  if (info.kind === 'win32') {
    const file = path.join(os.tmpdir(), 'WygDesktop-Setup.exe');
    await download(info.url, file, progress);
    spawn(file, ['--updated'], { detached: true, stdio: 'ignore' }).unref();
    setTimeout(() => app.quit(), 800);
    return 'installing';
  }
  const target = process.env.APPIMAGE;
  const tmp = target + '.new';
  await download(info.url, tmp, progress);
  fs.chmodSync(tmp, 0o755);
  fs.renameSync(tmp, target);
  app.relaunch({ execPath: target });
  app.quit();
  return 'restarting';
}

module.exports = { check, install, newer };
