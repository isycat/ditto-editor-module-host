// Opens the browser host app (editor-module-browser-app's distribution, served at the address given) in headless
// Chromium, makes a note through its start and menu as a person would, and saves pictures of the page; fails where
// the page reports an error or never draws, or where it asks for frames at rest (docs/frames.md: idle, nothing runs).
import { chromium } from 'playwright';

const [address, out] = process.argv.slice(2);
const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: 1280, height: 800 }, deviceScaleFactor: 2 });
const errors = [];
// Every animation frame the page asks the browser for, counted: Compose's frames come from requestAnimationFrame.
await page.addInitScript(() => {
    const ask = window.requestAnimationFrame.bind(window);
    window.__framesAsked = 0;
    window.requestAnimationFrame = (callback) => { window.__framesAsked++; return ask(callback); };
    // And every draw call the page makes on the canvas's WebGL context, whoever schedules it.
    window.__draws = 0;
    for (const kind of [window.WebGLRenderingContext, window.WebGL2RenderingContext]) {
        if (!kind) continue;
        for (const name of ['drawArrays', 'drawElements']) {
            const draw = kind.prototype[name];
            kind.prototype[name] = function (...args) { window.__draws++; return draw.apply(this, args); };
        }
    }
});
// Frames asked in [millis] of rest, no input: [most] at most, else the check fails, naming the state.
async function rest(name, millis, most) {
    await page.mouse.move(1270, 790);
    await page.waitForTimeout(1000);
    const before = await page.evaluate(() => [window.__framesAsked, window.__draws]);
    await page.waitForTimeout(millis);
    const after = await page.evaluate(() => [window.__framesAsked, window.__draws]);
    const asked = after[0] - before[0];
    const draws = after[1] - before[1];
    console.log(`rest ${name}: ${asked} frames asked and ${draws} draw calls in ${millis} ms (at most ${most} frames)`);
    if (asked > most) errors.push(`${name} at rest asked for ${asked} frames in ${millis} ms, more than ${most}`);
    if (asked === 0 && draws > 0) errors.push(`${name} at rest drew ${draws} times with no frame asked: the count misses the page's frames`);
}
page.on('pageerror', (e) => errors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
await page.goto(address);
await page.waitForSelector('canvas', { timeout: 60000 });
// Compose draws its first frame once the wasm module has started.
await page.waitForTimeout(4000);
// The count sees Compose's frames: starting, it asked for some (else a rest of 0 would prove nothing).
const [starting, startDraws] = await page.evaluate(() => [window.__framesAsked, window.__draws]);
console.log(`start: ${starting} frames asked and ${startDraws} draw calls while the page started`);
if (starting === 0) errors.push('no frame was asked for while the page started: the count does not see Compose\'s frames');
await page.screenshot({ path: `${out}/browser-host-start.png` });
// The start at rest: nothing moves, so no frame (one or two as the pointer leaves).
await rest('start', 4000, 2);
// The start's button makes a note: its tab opens beside the start.
await page.mouse.click(640, 430);
await page.waitForTimeout(1500);
await page.screenshot({ path: `${out}/browser-host-note.png` });
// A note at rest: its caret blinks every 530 ms, a frame each, so 8 in 4 s; a frame on every refresh would be 240.
await rest('note', 4000, 10);
// Quick search opened and put away: each composes the whole window again, where a value remembered differently in its
// first composition stops the page. Then the menu and a narrower page, over what that left.
for (const [name, act] of [
    ['search', () => page.mouse.click(1040, 20)],
    ['search-closed', () => page.keyboard.press('Escape')],
    ['menu', () => page.mouse.click(19, 20)],
    ['menu-closed', () => page.keyboard.press('Escape')],
    ['narrower', () => page.setViewportSize({ width: 900, height: 600 })],
]) {
    const before = errors.length;
    await act();
    await page.waitForTimeout(1200);
    await page.screenshot({ path: `${out}/browser-host-${name}.png` });
    if (errors.length > before) console.log(`errors came at: ${name}`);
}
await browser.close();
if (errors.length) {
    console.error(errors.join('\n'));
    process.exit(1);
}
