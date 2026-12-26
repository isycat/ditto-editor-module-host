package toolkit.web

/**
 * What runs first in the frame a page is shown in ([PageFrames]), in the page's own world, as a browser gives a frame no
 * other: so what it says is believed no further than what the page says could be. It takes `at.token` with it out of the
 * page before the page's own scripts run, and each message carries it.
 *
 * It tells the program of the pointer, a press, Escape, a link followed and where the page is scrolled to, and passes on the
 * touches the program gives it. A link never leads the frame away: while it is clicked it opens in a new window, which
 * the frame's sandbox refuses, and the program hears of it instead, unless the page took the click for itself.
 */
internal const val PAGE_SCRIPT = """(at) => {
  document.currentScript.remove();
  const program = window.parent;
  const post = program.postMessage.bind(program);
  const say = (kind, a, b, c) => post([at.token, kind, a, b, c], "*");
  const early = { capture: true, passive: true };

  const where = (event) => say("pointer", event.clientX, event.clientY, event.buttons);
  addEventListener("pointermove", where, early);
  addEventListener("pointerup", where, early);
  addEventListener("pointerdown", (event) => { say("pressed"); where(event); }, early);
  addEventListener("keydown", (event) => { if (event.key === "Escape" && !event.isComposing) say("escape"); }, early);
  addEventListener("contextmenu", (event) => event.preventDefault());
  addEventListener("pagehide", () => say("gone"));

  const follow = (href) => {
    // The browser runs no such link in a sandboxed frame.
    const script = /^\s*javascript:(.*)/is.exec(href);
    if (script) return void (0, eval)(decodeURIComponent(script[1]));
    let to;
    try { to = new URL(href, document.baseURI); } catch { return; }
    const [page, place] = to.href.split(/#(.*)/s);
    if (page !== at.address || place === undefined) return say("link", to.href);
    if (place === "") scrollTo(0, 0);
    location.hash = place;
  };
  const clicked = (event) => {
    const link = event.composedPath().find((over) => over instanceof Element && over.matches("a, area") && over.hasAttribute("href"));
    if (!link) return;
    const target = link.getAttribute("target");
    link.setAttribute("target", "_blank");
    setTimeout(() => {
      if (link.getAttribute("target") === "_blank") target === null ? link.removeAttribute("target") : link.setAttribute("target", target);
      if (!event.defaultPrevented) follow(link.getAttribute("href") ?? "");
    });
  };
  addEventListener("click", clicked, early);
  addEventListener("auxclick", (event) => { if (event.button === 1) clicked(event); }, early);

  // Whether where the page is scrolled to is its own: from its start where it was scrolled nowhere, else once the person turns to it.
  let moved = !at.x && !at.y;
  for (const turn of ["wheel", "pointerdown", "keydown"]) addEventListener(turn, () => { moved = true; }, early);

  // The fingers' touches, which reach the program first.
  const scrolls = (over, x, y) => {
    const style = getComputedStyle(over);
    const can = (how, now, whole, seen, by) => /auto|scroll/.test(how) && (by < 0 ? now > 0 : by > 0 && now < whole - seen - 1);
    return can(style.overflowY, over.scrollTop, over.scrollHeight, over.clientHeight, y) || can(style.overflowX, over.scrollLeft, over.scrollWidth, over.clientWidth, x);
  };
  addEventListener("message", (event) => {
    if (event.source !== program || !Array.isArray(event.data)) return;
    event.stopImmediatePropagation();
    moved = true;
    const [kind, x, y, across, down] = event.data;
    let over = document.elementFromPoint(x, y);
    if (kind === "tap" && over) {
      const field = over.closest("a, button, input, select, textarea, [tabindex], [contenteditable]");
      if (field) field.focus({ preventScroll: true });
      over.click();
    } else if (kind === "pan") {
      while (over && over !== document.body && over !== document.documentElement && !scrolls(over, across, down)) over = over.parentElement;
      (over && over !== document.body ? over : window).scrollBy({ left: across, top: down, behavior: "instant" });
    }
  });

  // Where the page was scrolled to is put back once it is there, and again as its pictures make it longer, or as the frame
  // gets its size, which the browser may tell it of only after it has loaded.
  const put = () => { if (!moved) scrollTo({ left: at.x, top: at.y, behavior: "instant" }); };
  let stood = false;
  const stands = () => {
    if (stood) return;
    stood = true;
    put();
    addEventListener("scroll", () => say("scrolled", scrollX, scrollY), early);
    const shows = () => { put(); say("stands"); };
    // Drawn before it takes the place of the page before it, where the browser draws it there.
    requestAnimationFrame(() => requestAnimationFrame(shows));
    setTimeout(shows, 100);
  };
  document.addEventListener("DOMContentLoaded", () => { put(); setTimeout(stands, 250); });
  addEventListener("load", () => { put(); stands(); }, { once: true });
  addEventListener("resize", put, { once: true });
}"""
