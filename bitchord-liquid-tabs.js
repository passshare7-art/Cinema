/* DCT Cinema — BitChord-inspired Liquid Glass tab navigation.
 * Independently implemented for the web; only the bottom navigation is replaced.
 * Existing tabs and app routing remain: Home, Add, Masterpiece, Insights.
 */
(function () {
  "use strict";
  var original = document.getElementById("nav");
  if (!original || original.dataset.bitchordLiquid === "ready") return;

  /* Replace the old nav node so its previous pointer handlers cannot conflict. */
  var nav = original.cloneNode(true);
  original.replaceWith(nav);
  nav.dataset.bitchordLiquid = "ready";

  var row = nav.querySelector("#row");
  var bubble = nav.querySelector("#bubble");
  var lens = nav.querySelector("#lens");
  if (!row || !bubble || !lens) return;

  var css = [
    '#nav.glass-nav{position:fixed!important;left:50%!important;right:auto!important;bottom:calc(13px + env(safe-area-inset-bottom,0px))!important;width:min(416px,calc(100vw - 28px))!important;max-width:416px!important;height:66px!important;min-height:66px!important;margin:0!important;padding:0!important;transform:translateX(-50%)!important;overflow:visible!important;isolation:isolate!important;z-index:999!important;border-radius:999px!important;background:linear-gradient(145deg,rgba(38,40,55,.82),rgba(17,19,30,.76))!important;border:1px solid rgba(255,255,255,.19)!important;-webkit-backdrop-filter:blur(28px) saturate(175%)!important;backdrop-filter:blur(28px) saturate(175%)!important;box-shadow:inset 0 1px 0 rgba(255,255,255,.20),inset 0 -1px 0 rgba(255,255,255,.035),0 15px 38px rgba(0,0,0,.42),0 2px 8px rgba(0,0,0,.18)!important;touch-action:pan-y!important;user-select:none!important;-webkit-user-select:none!important}',
    '#nav.glass-nav:before{content:"";position:absolute;inset:1px;border-radius:inherit;pointer-events:none;background:linear-gradient(115deg,rgba(255,255,255,.075),transparent 38%,rgba(255,255,255,.018));z-index:0}',
    '#nav.glass-nav .row{position:relative!important;z-index:2!important;display:grid!important;grid-template-columns:repeat(4,minmax(0,1fr))!important;align-items:center!important;width:100%!important;height:100%!important;padding:4px 7px!important;gap:0!important}',
    '#nav.glass-nav .tab{position:relative!important;z-index:2!important;min-width:0!important;height:56px!important;min-height:56px!important;padding:0 2px!important;display:flex!important;flex-direction:column!important;align-items:center!important;justify-content:center!important;gap:3px!important;border:0!important;border-radius:999px!important;background:transparent!important;color:rgba(238,239,248,.60)!important;font:600 9px/1.05 -apple-system,BlinkMacSystemFont,"SF Pro Text",system-ui,sans-serif!important;letter-spacing:.01em!important;white-space:nowrap!important;-webkit-tap-highlight-color:transparent!important;touch-action:pan-y!important;transition:color .18s ease,opacity .18s ease!important}',
    '#nav.glass-nav .tab.active{color:#fff!important}',
    '#nav.glass-nav .ico{display:grid!important;place-items:center!important;width:23px!important;height:23px!important;font-size:20px!important;line-height:1!important}',
    '#nav.glass-nav .ico svg{width:20px!important;height:20px!important}',
    '#nav.glass-nav .plus{z-index:5!important}',
    '#nav.glass-nav .plus-btn{width:42px!important;height:42px!important;min-width:42px!important;display:grid!important;place-items:center!important;border-radius:50%!important;color:#fff!important;background:linear-gradient(155deg,#c4a7ff 0%,#9576e9 58%,#7563c9 100%)!important;border:1px solid rgba(255,255,255,.40)!important;box-shadow:inset 0 1px 1px rgba(255,255,255,.55),0 4px 15px rgba(143,112,225,.40)!important;transition:transform .18s cubic-bezier(.2,.8,.2,1)!important}',
    '#nav.glass-nav .plus:active .plus-btn{transform:scale(.94)!important}',
    '#nav.glass-nav .plus-btn svg{width:19px!important;height:19px!important}',
    '#nav.glass-nav .bubble{position:absolute!important;left:0!important;top:0!important;z-index:3!important;display:block!important;pointer-events:none!important;overflow:hidden!important;border-radius:999px!important;background:linear-gradient(180deg,rgba(255,255,255,.17),rgba(210,211,235,.075) 55%,rgba(255,255,255,.035))!important;border:1px solid rgba(255,255,255,.30)!important;-webkit-backdrop-filter:blur(7px) saturate(205%) brightness(1.16)!important;backdrop-filter:blur(7px) saturate(205%) brightness(1.16)!important;box-shadow:inset 0 1px 1px rgba(255,255,255,.42),inset 0 -8px 13px rgba(12,10,22,.10),0 4px 15px rgba(0,0,0,.23)!important;will-change:transform,width,height!important;transition:none!important}',
    '#nav.glass-nav .bubble:before{content:"";position:absolute;inset:0;border-radius:inherit;pointer-events:none;z-index:0;background:linear-gradient(135deg,rgba(255,255,255,.22),transparent 42%,rgba(190,177,255,.07));box-shadow:inset 0 1px 0 rgba(255,255,255,.35)}',
    '#nav.glass-nav .bubble:after{content:"";position:absolute;left:18%;right:18%;top:2px;height:1px;border-radius:99px;background:rgba(255,255,255,.62);filter:blur(.35px);pointer-events:none;z-index:5}',
    '#nav.glass-nav .lens{position:absolute!important;left:0!important;top:0!important;display:block!important;overflow:visible!important;pointer-events:none!important;transform-origin:top left!important;z-index:2!important}',
    '#nav.glass-nav .lens .row{position:absolute!important;left:0!important;top:0!important;width:100%!important;height:66px!important;padding:4px 7px!important;display:grid!important;grid-template-columns:repeat(4,minmax(0,1fr))!important;pointer-events:none!important}',
    '#nav.glass-nav .lens .tab{color:rgba(255,255,255,.55)!important}',
    '#nav.glass-nav .lens .tab.active{color:#fff!important;font-weight:750!important;text-shadow:0 1px 7px rgba(255,255,255,.22)}',
    '#nav.glass-nav .lens .plus-btn{visibility:hidden!important}',
    '@media(max-width:370px){#nav.glass-nav{width:calc(100vw - 20px)!important;height:62px!important}#nav.glass-nav .row{padding-left:4px!important;padding-right:4px!important}#nav.glass-nav .tab{font-size:8.4px!important;gap:2px!important}#nav.glass-nav .plus-btn{width:38px!important;height:38px!important;min-width:38px!important}#nav.glass-nav .lens .row{height:62px!important;padding-left:4px!important;padding-right:4px!important}}',
    '#nav.glass-nav .bubble{isolation:isolate!important;background:linear-gradient(155deg,rgba(255,255,255,.105),rgba(190,205,255,.035) 48%,rgba(255,255,255,.065))!important;-webkit-backdrop-filter:blur(2.2px) saturate(245%) contrast(1.16) brightness(1.13)!important;backdrop-filter:blur(2.2px) saturate(245%) contrast(1.16) brightness(1.13)!important;border:1px solid rgba(255,255,255,.38)!important;box-shadow:inset 0 1px 1px rgba(255,255,255,.52),inset 0 -9px 16px rgba(8,10,24,.13),inset 1px 0 0 rgba(255,255,255,.14),0 5px 18px rgba(0,0,0,.24),0 0 16px rgba(177,158,255,.10)!important}',
    '#nav.glass-nav .bubble:before{content:"";position:absolute;inset:0;border-radius:inherit;pointer-events:none;z-index:0;background:radial-gradient(ellipse at 22% -18%,rgba(255,255,255,.52),transparent 52%),linear-gradient(165deg,rgba(255,255,255,.24) 0%,rgba(255,255,255,.075) 24%,transparent 53%,rgba(126,190,255,.055) 100%);box-shadow:inset 0 1px 0 rgba(255,255,255,.54),inset 0 -1px 0 rgba(255,255,255,.12)}',
    '#nav.glass-nav .bubble:after{content:"";position:absolute;inset:1px;border-radius:inherit;pointer-events:none;z-index:5;background:linear-gradient(112deg,transparent 4%,rgba(255,255,255,.04) 18%,rgba(255,255,255,.28) 29%,rgba(255,255,255,.035) 39%,transparent 53%,rgba(151,190,255,.09) 72%,transparent 88%),linear-gradient(180deg,rgba(255,255,255,.12),transparent 34%,transparent 72%,rgba(255,255,255,.035));mix-blend-mode:screen;opacity:.9;animation:dctLiquidReflection 5.8s ease-in-out infinite}',
    '@keyframes dctLiquidReflection{0%,100%{background-position:-120% 0,0 0;opacity:.64}50%{background-position:220% 0,0 0;opacity:1}}',
    '#nav.glass-nav .bubble .lens{z-index:2!important;filter:drop-shadow(0 0 5px rgba(255,255,255,.12))}',
    '#nav.glass-nav .bubble .lens .tab.active{ text-shadow:0 1px 8px rgba(255,255,255,.34),0 0 14px rgba(197,173,255,.24)!important}',
    '@media(prefers-reduced-motion:reduce){#nav.glass-nav .bubble:after{animation:none!important}#nav.glass-nav .tab,#nav.glass-nav .plus-btn{transition:none!important}}'
  ].join('\\n');
  var style = document.createElement("style");
  style.id = "dct-bitchord-liquid-tabs";
  style.textContent = css;
  document.head.appendChild(style);

  var mirror = row.cloneNode(true);
  mirror.removeAttribute("id");
  mirror.setAttribute("aria-hidden", "true");
  mirror.querySelectorAll("button").forEach(function (button) {
    button.tabIndex = -1;
    button.removeAttribute("id");
  });
  lens.replaceChildren(mirror);

  var tabs = Array.prototype.slice.call(row.querySelectorAll(".tab:not(.plus)"));
  var mirrorTabs = Array.prototype.slice.call(mirror.querySelectorAll(".tab:not(.plus)"));
  var plus = row.querySelector(".tab.plus");
  if (!tabs.length) return;

  var reduceMotion = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  var activeIndex = Math.max(0, tabs.findIndex(function (tab) { return tab.classList.contains("active"); }));
  var x = 0, velocity = 0, targetX = 0, lift = 0, liftVelocity = 0;
  var dragging = false, pointerId = null, frame = 0, lastFrame = 0, liftUntil = 0;
  var lastPointerX = 0, lastPointerTime = 0, stretch = 0;

  function navRect() { return nav.getBoundingClientRect(); }
  function centers() {
    var rect = navRect();
    return tabs.map(function (tab) {
      var r = tab.getBoundingClientRect();
      return r.left + r.width / 2 - rect.left;
    });
  }
  function clamp(value, min, max) { return Math.max(min, Math.min(max, value)); }
  function nearest(value) {
    var c = centers(), best = 0;
    for (var i = 1; i < c.length; i++) if (Math.abs(c[i] - value) < Math.abs(c[best] - value)) best = i;
    return best;
  }
  function pillWidth(index) {
    var label = tabs[index] ? tabs[index].textContent.trim().length : 5;
    return clamp(58 + label * 3.2, 76, 98);
  }
  function draw(position, speed) {
    var rect = navRect();
    var width = pillWidth(activeIndex);
    var height = 54 + lift * 5;
    var top = (rect.height - height) / 2 - lift * 2.2;
    var left = position - width / 2;
    var velocityStretch = clamp(Math.abs(speed) * 0.00022, 0, 0.13);
    var amount = Math.max(stretch, velocityStretch);
    var sx = 1 + amount;
    var sy = 1 - amount * 0.42;
    bubble.style.width = width + "px";
    bubble.style.height = height + "px";
    bubble.style.transform = "translate3d(" + left + "px," + top + "px,0) scale(" + sx + "," + sy + ")";
    lens.style.width = rect.width + "px";
    lens.style.height = rect.height + "px";
    lens.style.transform = "translate3d(" + (-left) + "px," + (-top) + "px,0)";
  }
  function startFrame() {
    if (frame || reduceMotion) return;
    lastFrame = 0;
    frame = requestAnimationFrame(tick);
  }
  function tick(now) {
    var dt = lastFrame ? Math.min((now - lastFrame) / 1000, 0.032) : 0.016;
    lastFrame = now;
    var ax = (targetX - x) * 280 - velocity * 31.4;
    velocity += ax * dt;
    x += velocity * dt;
    var liftTarget = dragging || now < liftUntil ? 1 : 0;
    var al = (liftTarget - lift) * 250 - liftVelocity * 22;
    liftVelocity += al * dt;
    lift += liftVelocity * dt;
    stretch *= Math.exp(-dt / 0.11);
    draw(x, velocity);
    var settled = Math.abs(targetX - x) < 0.12 && Math.abs(velocity) < 2 &&
      Math.abs(lift) < 0.008 && Math.abs(liftVelocity) < 0.04 && !dragging;
    if (settled) {
      x = targetX; velocity = 0; lift = 0; liftVelocity = 0; stretch = 0;
      draw(x, 0); frame = 0; lastFrame = 0; return;
    }
    frame = requestAnimationFrame(tick);
  }
  function moveTo(position, lifted) {
    targetX = position;
    liftUntil = lifted ? performance.now() + 150 : 0;
    if (reduceMotion) {
      x = targetX; velocity = 0; lift = 0; stretch = 0; draw(x, 0);
    } else startFrame();
  }
  function setActive(index, notify) {
    if (index < 0 || index >= tabs.length) return;
    var changed = index !== activeIndex;
    activeIndex = index;
    tabs.forEach(function (tab, i) {
      tab.classList.toggle("active", i === index);
      tab.setAttribute("aria-pressed", i === index ? "true" : "false");
    });
    mirrorTabs.forEach(function (tab, i) { tab.classList.toggle("active", i === index); });
    moveTo(centers()[index], true);
    if (changed && notify) {
      if (!reduceMotion && navigator.vibrate) navigator.vibrate(8);
      document.dispatchEvent(new CustomEvent("tabchange", { detail: tabs[index].dataset.tab }));
    }
  }
  function pointerX(event) {
    var c = centers();
    return clamp(event.clientX - navRect().left, c[0], c[c.length - 1]);
  }

  nav.addEventListener("pointerdown", function (event) {
    if (event.target.closest(".plus")) return;
    if (event.pointerType === "mouse" && event.button !== 0) return;
    dragging = true; pointerId = event.pointerId; liftUntil = Infinity;
    try { nav.setPointerCapture(pointerId); } catch (_) {}
    x = pointerX(event); targetX = x; velocity = 0; stretch = 0.035;
    lastPointerX = event.clientX; lastPointerTime = performance.now();
    draw(x, 0);
    if (frame) { cancelAnimationFrame(frame); frame = 0; }
    event.preventDefault();
  });
  nav.addEventListener("pointermove", function (event) {
    if (!dragging || event.pointerId !== pointerId) return;
    var now = performance.now(), dt = Math.max(1, now - lastPointerTime);
    var dx = event.clientX - lastPointerX;
    velocity = dx / dt * 1000;
    stretch = clamp(Math.abs(velocity) * 0.00018, 0, 0.13);
    x = pointerX(event); targetX = x;
    lastPointerX = event.clientX; lastPointerTime = now;
    draw(x, velocity);
  });
  function release(event) {
    if (!dragging || event.pointerId !== pointerId) return;
    dragging = false; pointerId = null;
    var index = nearest(pointerX(event));
    setActive(index, true);
    liftUntil = performance.now() + 100;
    if (!reduceMotion) startFrame();
  }
  nav.addEventListener("pointerup", release);
  nav.addEventListener("pointercancel", release);

  if (plus) plus.addEventListener("click", function () {
    document.dispatchEvent(new CustomEvent("tabchange", { detail: "add" }));
  });
  tabs.forEach(function (tab, index) {
    tab.addEventListener("keydown", function (event) {
      if (event.key === "Enter" || event.key === " ") {
        event.preventDefault(); setActive(index, true);
      }
    });
  });
  document.addEventListener("tabchange", function (event) {
    if (event.detail === "add") return;
    var index = tabs.findIndex(function (tab) { return tab.dataset.tab === event.detail; });
    if (index >= 0 && index !== activeIndex) setActive(index, false);
  });
  function syncPosition() {
    var c = centers();
    if (!c.length) return;
    x = targetX = c[activeIndex]; velocity = 0; lift = 0; stretch = 0;
    draw(x, 0);
  }
  window.addEventListener("resize", syncPosition, { passive: true });
  window.addEventListener("orientationchange", function () { requestAnimationFrame(syncPosition); }, { passive: true });
  requestAnimationFrame(syncPosition);
})();