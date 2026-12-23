// Scrolls a web app's page as a person does, in headless Chromium, and checks the page answers as the
// desktop app does: a wheel's notch, and a trackpad's glide, move what they are over by a desktop's notch (so turning
// back as far brings the view back where it was, rather than to the end of its zoom), and the page itself never
// scrolls, zooms or pulls to refresh under the app, by wheel, Ctrl and wheel, a finger's swipe or a pinch. A file the
// page asks for that is not beside it fails the check too.
//
//   node scroll.cjs <page> --at <x>,<y> [--open <hash>] [--file <path>] [--click <x>,<y>]... [--page-only] [--out <directory>]
//
// <page> is the directory the page was gathered into (build/web), served here from 127.0.0.1. --at is the spot the wheel
// turns over, as fractions of the page's width and height: a view that zooms or a list that scrolls there. --open is
// what follows the page's # as it opens (`load=` and the address of --file, served beside the page as /open). Each
// --click is a click, at fractions of the page as --at, made once the page has started, as to open what scrolls.
// --page-only checks the page alone, where the app shows nothing at --at that a wheel moves on its own. It
// prints what it did and exits 1 where a check failed; pictures go to --out.
//
// It speaks to the browser over its DevTools socket with Node's own WebSocket: nothing to install but a Chromium, found
// at TOOLKIT_CHROMIUM, among Playwright's browsers, or at the usual places.
const { spawn } = require('child_process');
const http = require('http');
const fs = require('fs');
const os = require('os');
const path = require('path');
const zlib = require('zlib');

const args = process.argv.slice(2);
const option = (name) => { const i = args.indexOf(name); return i < 0 ? null : args[i + 1]; };
const pageArg = args[0];
const at = (option('--at') || '0.5,0.5').split(',').map(Number);
const open = option('--open');
const file = option('--file');
const out = option('--out');
const pageOnly = args.includes('--page-only');
const clicks = args.flatMap((a, i) => a === '--click' ? [args[i + 1].split(',').map(Number)] : []);
if (!pageArg || pageArg.startsWith('--')) { console.log('usage: node scroll.cjs <page directory> --at <x>,<y> [--open <hash>] [--file <path>] [--out <directory>]'); process.exit(2); }

/** Of the picture's pixels, the share that differ by more than this in a channel count as changed. */
const CHANGED = 24;
/** Turning in and back out as far may leave this share of the picture changed: edges drawn a sub-pixel apart. */
const RETURNED = 0.02;
/** How long, in milliseconds, a page may take to hold still once it started, and after each click: a view's first pictures on a software GPU. */
const STILL_WITHIN = 90000;

function chromium() {
  const candidates = [process.env.TOOLKIT_CHROMIUM];
  const stores = [process.env.PLAYWRIGHT_BROWSERS_PATH, process.env.LOCALAPPDATA && path.join(process.env.LOCALAPPDATA, 'ms-playwright'),
    path.join(os.homedir(), '.cache', 'ms-playwright'), path.join(os.homedir(), 'Library', 'Caches', 'ms-playwright'), '/opt/pw-browsers'];
  for (const store of stores) {
    if (!store || !fs.existsSync(store)) continue;
    if (fs.statSync(store).isFile()) { candidates.push(store); continue; }
    for (const entry of fs.readdirSync(store).sort().reverse()) {
      for (const inside of ['chrome-win/headless_shell.exe', 'chrome-linux/headless_shell', 'chrome-mac/headless_shell', 'chrome-win/chrome.exe', 'chrome-linux/chrome',
        'chrome-mac/Chromium.app/Contents/MacOS/Chromium']) candidates.push(path.join(store, entry, inside));
    }
    candidates.push(path.join(store, 'chromium'));
  }
  candidates.push('/usr/bin/chromium', '/usr/bin/chromium-browser', '/usr/bin/google-chrome', '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
    'C:/Program Files/Google/Chrome/Application/chrome.exe');
  const found = candidates.find((c) => c && fs.existsSync(c) && fs.statSync(c).isFile());
  if (!found) { console.log('FAIL no Chromium found: set TOOLKIT_CHROMIUM to one'); process.exit(1); }
  return found;
}

const types = { '.html': 'text/html', '.mjs': 'text/javascript', '.js': 'text/javascript', '.wasm': 'application/wasm', '.json': 'application/json' };

/** What the page asked for that its directory does not hold: each a fault, as a font left out shows only in the text's look. */
const missing = new Set();

/** Serves the page's directory, and --file beside it as /open. */
function serve(directory) {
  return new Promise((resolve) => {
    const server = http.createServer((request, response) => {
      const name = decodeURIComponent(new URL(request.url, 'http://x').pathname);
      const served = name === '/open' && file ? file : path.join(directory, name === '/' ? 'index.html' : name);
      if (!fs.existsSync(served) || fs.statSync(served).isDirectory()) { missing.add(name); response.statusCode = 404; return response.end(); }
      response.setHeader('content-type', types[path.extname(served)] || 'application/octet-stream');
      response.end(fs.readFileSync(served));
    }).listen(0, '127.0.0.1', () => resolve(server));
  });
}

/** A browser, spoken to over its DevTools socket. */
async function browser() {
  const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'toolkit-scroll-'));
  const child = spawn(chromium(), ['--headless', '--remote-debugging-port=0', `--user-data-dir=${profile}`, '--no-first-run', '--no-default-browser-check',
    '--enable-gpu', '--ignore-gpu-blocklist', '--hide-scrollbars', '--mute-audio',
    // WebGL 2 and WebGPU in software where the machine has no graphics card for them, as a build machine has not: a
    // view that draws with WebGPU is checked as a visitor's browser draws it, not in the software stand-in.
    '--use-angle=swiftshader', '--enable-unsafe-swiftshader',
    '--enable-unsafe-webgpu', '--enable-features=Vulkan', '--use-vulkan=swiftshader', '--use-webgpu-adapter=swiftshader',
    // Chromium refuses its sandbox to root, as a container's build runs.
    ...(process.getuid && process.getuid() === 0 ? ['--no-sandbox'] : []), 'about:blank'], { stdio: ['ignore', 'ignore', 'pipe'] });
  const address = await new Promise((resolve, reject) => {
    let said = '';
    child.stderr.on('data', (data) => { said += data; const found = /DevTools listening on (ws:\/\/\S+)/.exec(said); if (found) resolve(found[1]); });
    child.on('exit', () => reject(new Error('Chromium ended before it could be spoken to: ' + said)));
    setTimeout(() => reject(new Error('Chromium never said where to speak to it')), 30000);
  });
  const socket = new WebSocket(address);
  await new Promise((resolve, reject) => { socket.onopen = resolve; socket.onerror = reject; });
  let next = 1;
  const waiting = new Map();
  const heard = [];
  socket.onmessage = (message) => {
    const data = JSON.parse(message.data);
    if (data.id && waiting.has(data.id)) {
      const { resolve, reject } = waiting.get(data.id);
      waiting.delete(data.id);
      data.error ? reject(new Error(data.error.message)) : resolve(data.result);
    } else if (data.method) heard.forEach((listener) => listener(data));
  };
  const send = (method, params = {}, sessionId) => new Promise((resolve, reject) => {
    const id = next++;
    waiting.set(id, { resolve, reject });
    socket.send(JSON.stringify({ id, method, params, sessionId }));
  });
  return {
    send,
    listen: (listener) => heard.push(listener),
    close: async () => {
      const gone = new Promise((resolve) => child.on('exit', resolve));
      send('Browser.close').catch(() => { });
      await Promise.race([gone, new Promise((resolve) => setTimeout(resolve, 5000))]);
      child.kill();
      await Promise.race([gone, new Promise((resolve) => setTimeout(resolve, 5000))]);
      fs.rmSync(profile, { recursive: true, force: true, maxRetries: 20, retryDelay: 250 });
    },
  };
}

/** A PNG's pixels, as Chromium's screenshots are: 8 bits a channel, RGB or RGBA, not interlaced. */
function pixels(png) {
  let width = 0, height = 0, channels = 0;
  const data = [];
  for (let i = 8; i < png.length;) {
    const length = png.readUInt32BE(i);
    const type = png.toString('ascii', i + 4, i + 8);
    const body = png.subarray(i + 8, i + 8 + length);
    if (type === 'IHDR') { width = body.readUInt32BE(0); height = body.readUInt32BE(4); channels = body[9] === 6 ? 4 : 3; }
    if (type === 'IDAT') data.push(body);
    i += 12 + length;
  }
  const raw = zlib.inflateSync(Buffer.concat(data));
  const stride = width * channels;
  const image = Buffer.alloc(height * stride);
  for (let y = 0; y < height; y++) {
    const filter = raw[y * (stride + 1)];
    for (let x = 0; x < stride; x++) {
      const value = raw[y * (stride + 1) + 1 + x];
      const left = x >= channels ? image[y * stride + x - channels] : 0;
      const up = y > 0 ? image[(y - 1) * stride + x] : 0;
      const corner = x >= channels && y > 0 ? image[(y - 1) * stride + x - channels] : 0;
      let add = 0;
      if (filter === 1) add = left;
      else if (filter === 2) add = up;
      else if (filter === 3) add = (left + up) >> 1;
      else if (filter === 4) { const p = left + up - corner; const pa = Math.abs(p - left), pb = Math.abs(p - up), pc = Math.abs(p - corner); add = pa <= pb && pa <= pc ? left : pb <= pc ? up : corner; }
      image[y * stride + x] = (value + add) & 255;
    }
  }
  return { width, height, channels, image };
}

/** The share of the pixels of two pictures that differ. */
function changed(a, b) {
  const p = pixels(Buffer.from(a, 'base64')), q = pixels(Buffer.from(b, 'base64'));
  if (p.width !== q.width || p.height !== q.height) return 1;
  let count = 0;
  for (let i = 0; i < p.width * p.height; i++) {
    for (let c = 0; c < 3; c++) {
      if (Math.abs(p.image[i * p.channels + c] - q.image[i * q.channels + c]) > CHANGED) { count++; break; }
    }
  }
  return count / (p.width * p.height);
}

/** Whether a picture is one colour all over: the page not drawn yet. */
function blank(a) {
  const p = pixels(Buffer.from(a, 'base64'));
  const first = p.image.subarray(0, p.channels);
  for (let i = 0; i < p.width * p.height; i++) {
    for (let c = 0; c < 3; c++) if (p.image[i * p.channels + c] !== first[c]) return false;
  }
  return true;
}

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

(async () => {
  const server = await serve(path.resolve(pageArg));
  const origin = `http://127.0.0.1:${server.address().port}`;
  const devtools = await browser();
  let failed = 0;
  const fail = (text) => { console.log('FAIL ' + text); failed++; };
  try {
    for (const view of [
      { name: 'desktop', width: 1280, height: 800, scale: 1, touch: false },
      { name: 'phone', width: 390, height: 844, scale: 3, touch: true },
    ]) {
      const { targetId } = await devtools.send('Target.createTarget', { url: 'about:blank' });
      const { sessionId } = await devtools.send('Target.attachToTarget', { targetId, flatten: true });
      const send = (method, params) => devtools.send(method, params, sessionId);
      const evaluate = async (expression) => (await send('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true })).result.value;
      await send('Runtime.enable');
      await send('Page.enable');
      await send('Emulation.setDeviceMetricsOverride', { width: view.width, height: view.height, deviceScaleFactor: view.scale, mobile: view.touch });
      if (view.touch) await send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 5 });
      const hash = open ? '#' + open.replace('{file}', encodeURIComponent(`${origin}/open`)) : '';
      await send('Page.navigate', { url: `${origin}/index.html${hash}` });
      const started = Date.now();
      while (!(await evaluate(`!!document.getElementById('note') && document.getElementById('note').hidden`))) {
        if (Date.now() - started > 90000) { fail(`${view.name}: the page never started: ${await evaluate(`document.getElementById('note')?.innerText`)}`); break; }
        await sleep(250);
      }
      /**
       * Waits until what the page shows holds still: two pictures half a second apart alike, and not the one [from]
       * (what it showed before a click). Without a graphics card a view's first pictures take many seconds, and a click
       * or a turn made meanwhile is made over a page not there yet.
       */
      const still = async (what, from) => {
        const end = Date.now() + STILL_WITHIN;
        const shown = async () => (await send('Page.captureScreenshot', { format: 'png' })).data;
        let last = await shown();
        while (Date.now() < end) {
          await sleep(500);
          const now = await shown();
          if (changed(last, now) <= RETURNED && !(from && changed(from, now) === 0) && !blank(now)) return now;
          last = now;
        }
        fail(`${view.name}: ${what}`);
        return last;
      };
      let showing = await still('the page never held still once it started');
      for (const [x, y] of clicks) {
        const where = { x: Math.round(view.width * x), y: Math.round(view.height * y) };
        if (view.touch) {
          await send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ ...where, id: 1 }] });
          await send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
        } else {
          await send('Input.dispatchMouseEvent', { type: 'mouseMoved', ...where });
          await send('Input.dispatchMouseEvent', { type: 'mousePressed', ...where, button: 'left', buttons: 1, clickCount: 1 });
          await send('Input.dispatchMouseEvent', { type: 'mouseReleased', ...where, button: 'left', buttons: 0, clickCount: 1 });
        }
        showing = await still(`a click at ${x}, ${y} changed nothing, or the page never held still after it`, showing);
      }
      // A mark that is gone if the page reloads. No listener of the check's own: one, even passive, changes how
      // Chromium hands the page its wheels, and the page must answer them as it ships.
      await evaluate(`window.__still = true`);
      let n = 0;
      const picture = async (name) => {
        const { data } = await send('Page.captureScreenshot', { format: 'png' });
        if (out) { fs.mkdirSync(out, { recursive: true }); fs.writeFileSync(path.join(out, `${view.name}-${String(++n).padStart(2, '0')}-${name}.png`), Buffer.from(data, 'base64')); }
        return data;
      };
      const settle = () => sleep(700);
      const spot = { x: Math.round(view.width * at[0]), y: Math.round(view.height * at[1]) };
      const pageStill = async (what) => {
        const state = await evaluate(`JSON.stringify({ still: window.__still === true, x: window.scrollX, y: window.scrollY, scale: window.visualViewport ? window.visualViewport.scale : 1 })`);
        const s = JSON.parse(state);
        if (!s.still) fail(`${view.name} ${what}: the page reloaded`);
        else if (s.x !== 0 || s.y !== 0) fail(`${view.name} ${what}: the page scrolled to ${s.x}, ${s.y} under the app`);
        else if (Math.abs(s.scale - 1) > 1e-6) fail(`${view.name} ${what}: the page zoomed to ${s.scale} under the app`);
        else console.log(`  ${what}: the page held still`);
      };
      const wheel = async (deltaY, times, modifiers = 0) => {
        for (let i = 0; i < times; i++) {
          await send('Input.dispatchMouseEvent', { type: 'mouseWheel', x: spot.x, y: spot.y, deltaX: 0, deltaY, modifiers });
          await sleep(16);
        }
      };
      /**
       * A trackpad's glide of [distance] pixels, as Chromium makes one from a gesture: many small, fractional deltas as
       * the fingers move, each a fraction of a notch.
       */
      const glide = (distance) => send('Input.synthesizeScrollGesture', { x: spot.x, y: spot.y, xDistance: 0, yDistance: -distance, gestureSourceType: 'mouse', speed: 400, preventFling: true });
      /**
       * Turns by [turn] at the spot, then back as far by [turnBack]: the view changes, and comes back where it was. It
       * turns down first, as a list opens at its top, where turning up moves nothing.
       */
      const turnAndBack = async (what, turn, turnBack) => {
        const start = await picture(`${what}-start`);
        await turn();
        await settle();
        const turned = await picture(`${what}-turned`);
        await turnBack();
        await settle();
        const back = await picture(`${what}-back`);
        const moved = changed(start, turned), left = changed(start, back);
        console.log(`  ${what}: ${(moved * 100).toFixed(1)}% of the picture changed, ${(left * 100).toFixed(1)}% left changed once turned back`);
        if (moved === 0) fail(`${view.name} ${what}: nothing on the screen changed`);
        if (left > RETURNED) fail(`${view.name} ${what}: turning back as far left ${(left * 100).toFixed(1)}% of the picture changed: a turn moved further than a desktop's and ran into an end`);
      };
      console.log(`${view.name} ${view.width}x${view.height} @${view.scale}x`);
      if (!view.touch) {
        await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x: spot.x, y: spot.y });
        if (!pageOnly) await turnAndBack('three notches', () => wheel(100, 3), () => wheel(-100, 3));
        if (!pageOnly) await turnAndBack('a trackpad glide', () => glide(150), () => glide(-150));
        else { await glide(-150); await settle(); }
        await wheel(100, 3);
        await settle();
        await wheel(-100, 3);
        await pageStill('the wheel');
        await wheel(-100, 4, 2);
        await settle();
        await wheel(100, 4, 2);
        await pageStill('Ctrl and the wheel');
      } else {
        const touch = async (type, points) => send('Input.dispatchTouchEvent', { type, touchPoints: points });
        // A swipe down from the top, as pulls a page to refresh, and one up past the end.
        for (const [what, from, to] of [['a swipe down from the top', 0.08, 0.7], ['a swipe up past the end', 0.9, 0.1]]) {
          await touch('touchStart', [{ x: spot.x, y: Math.round(view.height * from), id: 1 }]);
          for (let i = 1; i <= 20; i++) {
            await touch('touchMove', [{ x: spot.x, y: Math.round(view.height * (from + (to - from) * i / 20)), id: 1 }]);
            await sleep(16);
          }
          await touch('touchEnd', []);
          await settle();
          await pageStill(what);
        }
        // A pinch at the spot, and one at the page's top edge, where the app has nothing that zooms.
        for (const [what, y] of [['a pinch at the spot', spot.y], ['a pinch at the top', Math.round(view.height * 0.03)]]) {
          const points = (spread) => [{ x: spot.x - spread, y, id: 1 }, { x: spot.x + spread, y, id: 2 }];
          await touch('touchStart', points(30));
          for (let i = 1; i <= 20; i++) { await touch('touchMove', points(30 + i * 6)); await sleep(16); }
          await touch('touchEnd', []);
          await settle();
          await pageStill(what);
        }
      }
      await devtools.send('Target.closeTarget', { targetId });
    }
  } catch (failure) {
    fail(String(failure && failure.stack || failure));
  } finally {
    for (const name of missing) fail(`the page asked for ${name}, which is not beside it`);
    await devtools.close();
    server.close();
  }
  process.exit(failed ? 1 : 0);
})();
