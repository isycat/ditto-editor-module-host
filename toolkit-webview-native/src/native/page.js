// Runs beside every page toolkit-web shows, in a world of its own where the engine has one: says the pointer's shape,
// opens a choice (<select>) in the program's own menu, as an engine's own would be a window of its own, and keeps where
// the page is scrolled to over a change of its text. It says as a press arrives, which the keys after it wait for (web.c). `post` is the engine's way to say something (web_script).
(() => {
  if (window.__toolkitWeb) return;
  const top = window === window.top;

  addEventListener("mousedown", () => post("pressed:"), { capture: true, passive: true });

  // The pointer's shape, `auto` told as a browser shows it: text over text, a hand over a link.
  let shape = "";
  const shapeAt = (event) => {
    const over = event.target instanceof Element ? event.target : document.documentElement;
    const cursor = getComputedStyle(over).cursor.split(",").pop().trim();
    if (cursor !== "auto") return cursor;
    if (over.closest("a[href], area[href]")) return "pointer";
    if (over.isContentEditable || over.matches("textarea, input:not([type]), input[type=text], input[type=search], input[type=url], input[type=email], input[type=tel], input[type=password], input[type=number]")) return "text";
    if (over.matches("button, input, select, option, img, video, canvas") || getComputedStyle(over).userSelect === "none") return "default";
    const caret = document.caretRangeFromPoint && document.caretRangeFromPoint(event.clientX, event.clientY);
    if (caret && caret.startContainer.nodeType === Node.TEXT_NODE) {
      const line = document.createRange();
      line.selectNodeContents(caret.startContainer);
      for (const box of line.getClientRects())
        if (event.clientX >= box.left && event.clientX <= box.right && event.clientY >= box.top && event.clientY <= box.bottom) return "text";
    }
    return "default";
  };
  addEventListener("mousemove", (event) => {
    const now = shapeAt(event);
    if (now !== shape) post("pointer:" + (shape = now));
  }, { capture: true, passive: true });

  // A choice of one, opened by the pointer or by the keys that open one. One in a frame of the page opens nothing (the
  // arrows change it): where the frame is on the page is the page's to know, not the frame's.
  let open = null;
  const choose = (select) => {
    select.focus();
    if (!top || select.disabled) return;
    open = select;
    const box = select.getBoundingClientRect();
    post("choice:" + JSON.stringify({
      x: box.left, y: box.bottom, width: box.width, chosen: select.selectedIndex,
      options: Array.from(select.options, (option) => ({
        text: option.label, disabled: option.disabled || (option.parentElement instanceof HTMLOptGroupElement && option.parentElement.disabled),
        group: option.parentElement instanceof HTMLOptGroupElement ? option.parentElement.label : "",
      })),
    }));
  };
  const single = (event) => {
    const select = event.target instanceof Element && event.target.closest("select");
    return select && !select.multiple && select.size <= 1 ? select : null;
  };
  addEventListener("mousedown", (event) => {
    const select = event.button === 0 && single(event);
    if (!select) return;
    event.preventDefault();
    choose(select);
  }, true);
  addEventListener("keydown", (event) => {
    const select = single(event);
    if (!select || !(event.key === " " || event.key === "Enter" || (event.altKey && (event.key === "ArrowDown" || event.key === "ArrowUp")))) return;
    event.preventDefault();
    choose(select);
  }, true);

  window.__toolkitWeb = {
    choose(index) {
      const select = open;
      open = null;
      if (!select || index < 0 || index === select.selectedIndex) return;
      select.selectedIndex = index;
      select.dispatchEvent(new Event("input", { bubbles: true }));
      select.dispatchEvent(new Event("change", { bubbles: true }));
    },
    // Puts the page back where it was scrolled to, then again as what it loads makes it longer.
    restore(x, y) {
      const put = () => scrollTo({ left: x, top: y, behavior: "instant" });
      put();
      if (document.readyState !== "complete") addEventListener("load", put, { once: true });
      post("restored:");
    },
  };

  if (top) {
    const say = () => post("scrolled:" + Math.round(scrollX) + "," + Math.round(scrollY));
    addEventListener("scroll", say, { passive: true });
    let stood = false;
    const stands = () => { if (!stood) { stood = true; post("stands:"); } };
    if (document.readyState === "loading") {
      document.addEventListener("DOMContentLoaded", stands);
      // A page waiting on something slow (a script from the web) shows what it has of itself by then.
      setTimeout(stands, 1000);
    } else stands();
  }
})();
