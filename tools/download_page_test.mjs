// The download page picks the system from what the browser says: the function between its two marks, run on real user agents.
//   node tools/download_page_test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('../docs/download/index.html', import.meta.url), 'utf8');
const source = page.match(/\/\* detect:start[^\n]*\n([\s\S]*?)\/\* detect:end \*\//)[1];
const detect = new Function(`${source}; return detect;`)();

const webkit = 'AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';
const safari = 'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Safari/605.1.15';
const UA = {
  safariMac: safari,
  chromeMac: `Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) ${webkit}`,
  chromeWindows: `Mozilla/5.0 (Windows NT 10.0; Win64; x64) ${webkit}`,
  edgeWindows: `Mozilla/5.0 (Windows NT 10.0; Win64; x64) ${webkit} Edg/131.0.0.0`,
  firefoxWindows: 'Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:133.0) Gecko/20100101 Firefox/133.0',
  firefoxWindows32: 'Mozilla/5.0 (Windows NT 10.0; rv:128.0) Gecko/20100101 Firefox/128.0',
  chromeLinux: `Mozilla/5.0 (X11; Linux x86_64) ${webkit}`,
  firefoxLinux: 'Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0',
  firefoxLinuxArm: 'Mozilla/5.0 (X11; Linux aarch64; rv:133.0) Gecko/20100101 Firefox/133.0',
  chromeAndroid: 'Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36',
  samsung: 'Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/27.0 Chrome/125.0.0.0 Safari/537.36',
  firefoxAndroid: 'Mozilla/5.0 (Android 14; Mobile; rv:133.0) Gecko/133.0 Firefox/133.0',
  iphone: 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1',
  ipadAsMac: safari,          // the same words as a Mac: only the touch screen tells
  chromeOS: `Mozilla/5.0 (X11; CrOS x86_64 14541.0.0) ${webkit}`,
};

const cases = [
  // [name, user agent, hints, os, arch]
  ['Safari on a Mac says nothing of the processor', UA.safariMac, { navPlatform: 'MacIntel' }, 'mac', ''],
  ['Chrome on a Mac before its hints', UA.chromeMac, { platform: 'macOS' }, 'mac', ''],
  ['Chrome on Apple silicon', UA.chromeMac, { platform: 'macOS', architecture: 'arm', bitness: '64' }, 'mac', 'arm64'],
  ['Chrome on an Intel Mac', UA.chromeMac, { platform: 'macOS', architecture: 'x86', bitness: '64' }, 'mac', 'x64'],
  ['Chrome on Windows', UA.chromeWindows, { platform: 'Windows', architecture: 'x86', bitness: '64' }, 'windows', 'x64'],
  ['Edge on Windows', UA.edgeWindows, { platform: 'Windows' }, 'windows', 'x64'],
  ['Edge on Windows on ARM', UA.edgeWindows, { platform: 'Windows', architecture: 'arm', bitness: '64' }, 'windows', 'arm64'],
  ['Firefox on Windows', UA.firefoxWindows, { navPlatform: 'Win32' }, 'windows', 'x64'],
  ['32-bit Windows', UA.firefoxWindows32, { navPlatform: 'Win32' }, 'windows', 'x86'],
  ['Chrome on Linux x64', UA.chromeLinux, { platform: 'Linux', architecture: 'x86', bitness: '64' }, 'linux', 'x64'],
  ['Chrome on Linux arm64 says x86_64, its hints do not', UA.chromeLinux, { platform: 'Linux', architecture: 'arm', bitness: '64' }, 'linux', 'arm64'],
  ['Firefox on Linux x64', UA.firefoxLinux, { navPlatform: 'Linux x86_64' }, 'linux', 'x64'],
  ['Firefox on Linux arm64', UA.firefoxLinuxArm, { navPlatform: 'Linux aarch64' }, 'linux', 'arm64'],
  ['Android Chrome', UA.chromeAndroid, { platform: 'Android', touch: 5 }, 'android', ''],
  ['Samsung Internet', UA.samsung, { platform: 'Android', touch: 5 }, 'android', ''],
  ['Firefox on Android', UA.firefoxAndroid, { touch: 5 }, 'android', ''],
  ['iPhone', UA.iphone, { touch: 5 }, 'ios', ''],
  ['iPad asking as a Mac', UA.ipadAsMac, { touch: 5, navPlatform: 'MacIntel' }, 'ios', ''],
  ['ChromeOS', UA.chromeOS, { platform: 'Chrome OS' }, 'chromeos', ''],
  ['ChromeOS by its user agent alone', UA.chromeOS, {}, 'chromeos', ''],
  ['something else', 'curl/8.7.1', {}, 'unknown', ''],
];
for (const [name, ua, hints, os, arch] of cases) {
  const got = detect(ua, hints);
  assert.deepEqual([got.os, got.arch], [os, arch], name);
}
// a tablet asking for the desktop site looks like Linux: the page offers the .apk beside
assert.equal(detect(UA.chromeLinux, { touch: 5 }).tablet, true);
assert.equal(detect(UA.chromeLinux, {}).tablet, false);

// every panel the function can name is in the page, and every file it links to is one the workflows publish
for (const os of ['android', 'chromeos', 'ios', 'windows', 'mac', 'linux', 'unknown']) assert.ok(page.includes(`data-for="${os}"`), os);
const read = f => readFileSync(new URL(`../${f}`, import.meta.url), 'utf8');
// HXpad's own are the ones each system publishes (SYSTEMS in desktop_publish.py)
const published = {
  desktop: [...read('tools/desktop_publish.py').matchAll(/^    '([a-z0-9-]+)': \('[^']+', \(([^)]*)\)/gm)]
    .flatMap(([, system, kinds]) => [...kinds.matchAll(/'([a-z.]+)'/g)].map(k => `${system}.${k[1]}`)),
};
assert.equal(published.desktop.length, 9);
const links = [...page.matchAll(/releases\/download\/(desktop|bridge)\/hxpad-\1-([a-z0-9-]+\.(?:zip|deb|tar\.gz))/g)];
assert.ok(links.length > 0);
for (const [, program, file] of links) {
  const there = program === 'desktop' ? published.desktop.includes(file) : read('.github/workflows/bridge-packages.yml').includes(`hxpad-bridge-${file}`);
  assert.ok(there, `${program} ${file} is not published`);
}
console.log(`download page: ${cases.length} browsers told apart, ${links.length} links published`);
