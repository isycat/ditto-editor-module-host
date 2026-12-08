// Opens the browser host app (editor-module-browser-app's distribution, served at the address given) in headless
// Chromium, makes a note through its start and menu as a person would, and saves pictures of the page; fails where
// the page reports an error or never draws.
import { chromium } from 'playwright';

const [address, out] = process.argv.slice(2);
const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: 1280, height: 800 }, deviceScaleFactor: 2 });
const errors = [];
page.on('pageerror', (e) => errors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
await page.goto(address);
await page.waitForSelector('canvas', { timeout: 60000 });
// Compose draws its first frame once the wasm module has started.
await page.waitForTimeout(4000);
await page.screenshot({ path: `${out}/browser-host-start.png` });
// The start's button makes a note: its tab opens beside the start.
await page.mouse.click(640, 430);
await page.waitForTimeout(1500);
await page.screenshot({ path: `${out}/browser-host-note.png` });
await browser.close();
if (errors.length) {
    console.error(errors.join('\n'));
    process.exit(1);
}
