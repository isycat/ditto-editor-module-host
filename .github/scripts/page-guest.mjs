// Checks a program that is a guest in another's page (docs/page-guests.md) as a person would meet it, in headless Chromium:
// the browser host app's Notes with its Cards, which are another copy of the program beside the page, loaded when the first
// card is made. Given the program's modules as they are packed (build/wasm/packages/.../kotlin) and where pictures go.
import { chromium } from 'playwright';
import { createServer } from 'node:http';
import { cp, mkdtemp, readFile, rename, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { extname, join, normalize } from 'node:path';

const [modules, out] = process.argv.slice(2);
const PROGRAM = 'editor-module-host-editor-module-browser-app';

// The page: the window's program, the guest's in a directory of its own, whose skiko is the window's, and the fonts of both.
const site = await mkdtemp(join(tmpdir(), 'page-guest-'));
await cp(modules, site, { recursive: true });
await cp(modules, join(site, 'guest'), { recursive: true, filter: (from) => !/(skiko\.\w+|ditto-fonts|fonts)$/.test(from) });
await rename(join(site, `guest/${PROGRAM}.mjs`), join(site, 'guest/cards.mjs'));
await writeFile(join(site, 'guest/skiko.mjs'), "export * from '../skiko.mjs';\n");
await writeFile(join(site, 'index.html'), `<!DOCTYPE html><html><head><meta charset="UTF-8"><style>html, body { margin: 0; height: 100%; overflow: hidden; background: #1e1f22; }</style>
<script type="module" src="./${PROGRAM}.mjs"></script></head><body></body></html>`);
const KINDS = { '.html': 'text/html', '.mjs': 'text/javascript', '.js': 'text/javascript', '.wasm': 'application/wasm', '.ttf': 'font/ttf' };
const server = createServer(async (request, response) => {
    const path = normalize(new URL(request.url, 'http://localhost').pathname).replace(/\/$/, '/index.html');
    try {
        const bytes = await readFile(join(site, path));
        response.writeHead(200, { 'Content-Type': KINDS[extname(path)] ?? 'application/octet-stream' }).end(bytes);
    } catch {
        response.writeHead(404).end();
    }
}).listen(0, '127.0.0.1');
await new Promise((listening) => server.once('listening', listening));

const browser = await chromium.launch();
const context = await browser.newContext({ viewport: { width: 1000, height: 640 }, permissions: ['clipboard-read', 'clipboard-write'] });
const page = await context.newPage();
const errors = [];
const wrong = [];
page.on('pageerror', (e) => errors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
const asked = [];
page.on('request', (r) => { if (r.url().includes('/guest/')) asked.push(r.url()); });
const key = (name) => page.keyboard.press(name);
// What the window holds (Cards.kt's notesWindow): each tab's title, "*" before the one in front, "!" after one unsaved, its file and what Undo does.
const now = () => page.evaluate(() => globalThis.notesWindow?.() ?? '');
// Waits until the window holds [what]; says what it holds where it never does, and goes on.
async function holds(name, what) {
    const end = Date.now() + 8000;
    while (Date.now() < end && await now() !== what) await page.waitForTimeout(50);
    const is = await now();
    console.log(`${is === what ? 'ok   ' : 'WRONG'} ${name}`);
    if (is !== what) wrong.push(`${name}: expected ${JSON.stringify(what)}, got ${JSON.stringify(is)}`);
    // Compose takes the next key once it has drawn what this one did.
    await page.waitForTimeout(300);
}
const picture = (name) => page.screenshot({ path: `${out}/page-guest-${name}.png` });
const NEW_CARD = [500, 370];
const CARD = '/Untitled.card';

await page.goto(`http://127.0.0.1:${server.address().port}/?cards`);
await page.waitForFunction(() => globalThis.notesWindow, null, { timeout: 60000 });
await page.waitForTimeout(2000);
if (asked.length) wrong.push(`the page asked for the guest before it was needed: ${asked}`);

// The first card where the guest does not load: said, and no tab is left; the next time it is loaded again.
await page.route('**/guest/*.wasm', (route) => route.abort());
await page.mouse.click(...NEW_CARD);
await page.waitForFunction(() => globalThis.notesWindow().startsWith('problem: Untitled does not open'), null, { timeout: 20000 });
await page.unroute('**/guest/*.wasm');
errors.length = 0;
await page.waitForTimeout(500);
await page.mouse.click(...NEW_CARD);
await holds('a card made once the guest loads', `*Untitled.card|${CARD}|Undo`);
await page.waitForTimeout(1500);

await key('Control+b');
await holds('its own key, as its view has the keyboard', `*Untitled.card!|${CARD}|Undo write +`);
await page.mouse.click(150, 110);
await page.waitForTimeout(300);
await key('End');
await page.keyboard.type('ace', { delay: 40 });
await holds('typing in its field', `*Untitled.card!|${CARD}|Undo write +ace`);
await picture('card');
await key('Control+a');
await page.waitForTimeout(200);
await key('Control+c');
await page.waitForTimeout(200);
const copied = await page.evaluate(() => navigator.clipboard.readText());
if (copied !== '+ace') wrong.push(`copied ${JSON.stringify(copied)}`);

// The window's menu over it, with a row of its own; the keyboard goes back to it.
await page.mouse.click(75, 20);
await page.waitForTimeout(600);
await picture('menu');
await page.mouse.click(110, 124);
await holds('a row of its own in the menu', `*Untitled.card!|${CARD}|Undo write shuffled`);
await page.mouse.click(904, 20);
await holds("the window's Undo", `*Untitled.card!|${CARD}|Undo write +ace`);
await key('Control+Space');
await page.waitForTimeout(700);
await page.keyboard.type('turn', { delay: 40 });
await page.waitForTimeout(700);
await key('Enter');
await holds('a find of its own in quick search', `*Untitled.card!|${CARD}|Undo write turned`);
await page.mouse.click(53, 154);
await holds('a second tab it opens', `Untitled.card!|${CARD}|Undo write turned\n*Back!|${CARD}|Undo write turned`);
await key('Control+w');
await page.waitForTimeout(600);
await picture('asks');
if (!(await now()).endsWith('asking')) wrong.push(`closing unsaved work asked nothing: ${await now()}`);
await key('Escape');
await page.waitForTimeout(500);
// Whether the page's keyboard is with the guest.
const withGuest = () => page.evaluate(() => document.querySelector('[data-ditto-guest]').contains(document.activeElement));
if (!await withGuest()) wrong.push('the keyboard did not go back to the guest as the question went');
await key('Control+Tab');
await holds('Ctrl Tab to the first', `*Untitled.card!|${CARD}|Undo write turned\nBack!|${CARD}|Undo write turned`);

await key('Control+s');
await page.waitForTimeout(900);
await key('Control+a');
await page.keyboard.type('first', { delay: 40 });
await page.waitForTimeout(400);
await key('Enter');
await holds('saved under the name given', '*first.card|/first.card|Undo write turned\nBack|/first.card|Undo write turned');

// Feedback takes its picture of both programs, and lies over the guest.
await key('F8');
await page.waitForTimeout(2500);
await picture('feedback');
await key('Escape');
await page.waitForTimeout(600);
await key('Control+Comma');
await page.waitForTimeout(900);
await page.mouse.click(100, 182);
await page.waitForTimeout(700);
await picture('settings');
await key('Control+w');
await key('Control+w');
await holds('closed again, and the start back', '*Back|/first.card|Undo write turned');

await browser.close();
server.close();
await rm(site, { recursive: true });
if (errors.length || wrong.length) {
    console.error([...wrong, ...errors].join('\n'));
    process.exit(1);
}
