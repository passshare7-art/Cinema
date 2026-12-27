#!/usr/bin/env python3
"""Render the pinned Home, Masterpiece, Insights, and Add screening markup with DiaryUiTest data, at the emulator viewport.

Use the two fonts from the exact test APK. Substitute local utility CSS and icon
outlines for the website's external Tailwind loader and Material Symbols font.
The result is a layout reference, not a pixel-perfect production capture.
"""
import argparse
import base64
import hashlib
import json
import shutil
import struct
import time
import urllib.error
import urllib.request
import zipfile
from html.parser import HTMLParser
from pathlib import Path

from playwright.sync_api import sync_playwright

REVISION = "a8217b98babd50f0c97b5581051f98fbaf9bfd04"
DIGEST = "a4e78c7a89753392df7592218812c31a8c662449941678eba3bed009ae56c086"
SOURCES = {
    "index.html": ("5f7febc3c770f9bb9ac166018b356b964c3a0930", DIGEST),
    "calendar.js": ("7e8abc340629bd52e778f22b62e5cf64be52ff5b", "9320f7fed9241228c506172e7e529114a7593ca55f597144f0b4f853c4ae9abc"),
    "calendar.css": ("07843ffa1f4e4fdf07056bdadd0449fcf2cdefaf", "c7ba924bd0997b4a33b3a678bb9c9222013b2abc782a1532a80f1733f27b811b"),
    "liquid-accounts.css": ("e6a2e8b4fa7dd4c5ca4740c33332a4b7333665da", "82bbec053fc496dbc53f7c51f3b2bd14ce0c8e6a2f90e9ab27a4875abc990746"),
}


class Styles(HTMLParser):
    def __init__(self):
        super().__init__()
        self.inside = False
        self.css = []

    def handle_starttag(self, name, attrs):
        if name == "style":
            self.inside = True

    def handle_endtag(self, name):
        if name == "style":
            self.inside = False

    def handle_data(self, data):
        if self.inside:
            self.css.append(data)


BASE = """
*,::before,::after{box-sizing:border-box;border:0 solid}
html{line-height:1.5}body,p,h2,h3{margin:0}button,input{font:inherit;letter-spacing:inherit;color:inherit;padding:0;margin:0}
button{background:transparent}.flex{display:flex}.flex-col{flex-direction:column}.items-center{align-items:center}
.gap-2{gap:8px}.text-left{text-align:left}.hidden{display:none}.truncate{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.min-w-0{min-width:0}.shrink-0{flex-shrink:0}
"""
DATA = """
var period='2026-12',CUR='₹',dctEditorialQuery='',dctEditorialSummary=0;
var movies=[{id:101,title:'Synthetic December Film',date:'2026-12-12',masterpiece:true},
            {id:102,title:'Synthetic November Film',date:'2026-11-10'}]
.map(m=>({...m,cin:'Synthetic Cinema',fmt:'2D',time:'10:00',rating:4.5,price:150,disc:50}));
function today(){return '2026-12-21'}
"""
RENDER = """
const symbols={
  search:'<circle cx="10" cy="10" r="7"/><path d="m15 15 6 6"/>',
  account_balance_wallet:'<rect x="3" y="5" width="18" height="15" rx="3"/><path d="M21 10h-6v5h6"/>',
  settings:'<circle cx="12" cy="12" r="8"/><circle cx="12" cy="12" r="3"/>',
  confirmation_number:'<rect x="2" y="5" width="20" height="14" rx="2"/><path d="M14 5v14"/>'
};
function render(){
  document.getElementById('main').innerHTML=dctEditorialHome();
  dctEditorialBind();
  for(const e of document.querySelectorAll('.material-symbols-outlined')){
    const name=e.textContent.trim(), size=name==='search'?18:20;
    if(symbols[name]) e.innerHTML='<svg style="display:block" width="'+size+'" height="'+size+'" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2">'+symbols[name]+'</svg>';
  }
}
render();
document.fonts.ready.then(()=>{
  const m=document.querySelector('.ed-months'),c=document.querySelector('.ed-carousel');
  m.scrollLeft=m.scrollWidth;
  c.scrollLeft=dctEditorialSummary?c.scrollWidth:0;
  const aligned=Math.abs(c.children[dctEditorialSummary].getBoundingClientRect().left-c.getBoundingClientRect().left)<2;
  const valid=document.querySelector('.ed-visit') && c.children.length===2 &&
    c.clientWidth===288 && c.scrollWidth>c.clientWidth && aligned && m.clientHeight===56;
  document.title=valid?'DCT_REFERENCE_READY':'Missing layout';
  document.body.dataset.measurements=[c.clientWidth,c.clientHeight,c.scrollWidth,c.scrollLeft,m.clientHeight,
    ...['.ed-search','.ed-year','.ed-months','.ed-carousel','.ed-dots','.ed-visits-head','#ed-nav-inner']
      .map(s=>Math.round(document.querySelector(s).getBoundingClientRect().top))].join(',');
});
"""


MASTERPIECE = """
document.body.dataset.edView='masterpiece';
document.body.classList.remove('dct-home-view');
document.getElementById('ed-header-title').textContent='Masterpiece';
document.querySelector('[data-ed-tab="home"]').removeAttribute('aria-current');
document.querySelector('[data-ed-tab="masterpiece"]').setAttribute('aria-current','page');
document.getElementById('ed-nav-pill').style.transform='translateX(200%)';
const first=movies[0];
first.g='Drama';
movies.push({...movies[1],id:103,title:'Synthetic Action Film',masterpiece:true,rating:3,g:'Action'});
movies.push({...movies[1],id:104,title:'Synthetic Rated Film',masterpiece:true,rating:5,g:'Drama'});
document.getElementById('main').innerHTML=masterpiece();
const glyphs={stars:'✦',hotel_class:'☆',savings:'₹',auto_awesome:'✦',movie:'▣',star:'★',
              star_half:'◐',star_border:'☆',bookmark_add:'＋',account_balance_wallet:'▣',settings:'⚙'};
document.querySelectorAll('.material-symbols-outlined').forEach(e=>{
  const glyph=glyphs[e.textContent.trim()];
  e.textContent=glyph||'';
});
"""

MASTERPIECE_UTILITIES = """
body[data-ed-view=masterpiece] #main .space-y-space-md > * + * {margin-top:20px}
body[data-ed-view=masterpiece] #main .gap-space-xs {gap:6px}
body[data-ed-view=masterpiece] #main .justify-between {justify-content:space-between}
body[data-ed-view=masterpiece] #main .justify-center {justify-content:center}
body[data-ed-view=masterpiece] #main .text-center {text-align:center}
body[data-ed-view=masterpiece] #main .w-full {width:100%}
body[data-ed-view=masterpiece] #main .overflow-x-auto {overflow-x:auto;scrollbar-width:none}
body[data-ed-view=masterpiece] #main .min-w-max {min-width:max-content}
body[data-ed-view=masterpiece] #main .p-space-lg {padding:16px}
body[data-ed-view=masterpiece] #main .p-space-sm {padding:12px}
body[data-ed-view=masterpiece] #main .mt-space-md {margin-top:12px}
body[data-ed-view=masterpiece] #main .rounded-lg {border-radius:12px}
body[data-ed-view=masterpiece] #main .font-body-md {font-size:14px;font-weight:400;text-transform:none}
body[data-ed-view=masterpiece] #main .font-label-md {font-size:12px;font-weight:500}
body[data-ed-view=masterpiece] #main .font-bold {font-weight:700}
body[data-ed-view=masterpiece] #main .g-filter {padding:6px 14px;gap:4px}
body[data-ed-view=masterpiece] #main .text-secondary {color:var(--success)}
body[data-ed-view=masterpiece] #main .text-outline {color:var(--muted-foreground)}
body[data-ed-view=masterpiece] #main .bg-surface-container-lowest\\/60 {background:rgba(0,0,0,.18)}
"""


INSIGHTS_RECORDS = """
movies.forEach(m=>m.g='Drama');
movies.push({...movies[1],id:105,title:'Synthetic Earlier Film',date:'2025-11-10',
             price:90,disc:10,cin:'Synthetic Archive',g:'Action'});
"""

INSIGHTS = INSIGHTS_RECORDS + """
document.body.dataset.edView='ins';
document.body.classList.remove('dct-home-view');
document.getElementById('ed-header-title').textContent='Insights';
syncReferenceTab('ins');
document.getElementById('main').innerHTML=ins();
const glyphs={insights:'▥',settings:'⚙',local_fire_department:'✦'};
document.querySelectorAll('.material-symbols-outlined').forEach(e=>{e.textContent=glyphs[e.textContent.trim()]||''});
"""

INSIGHTS_UTILITIES = r"""
body[data-ed-view=ins] #main h1 {margin:0}
body[data-ed-view=ins] #main .relative {position:relative}
body[data-ed-view=ins] #main .absolute {position:absolute}
body[data-ed-view=ins] #main :is(#scope-btn-2026,#scope-btn-all) {white-space:nowrap}
body[data-ed-view=ins] #main .pt-1 {padding-top:4px}
body[data-ed-view=ins] #main .uppercase {text-transform:uppercase}
body[data-ed-view=ins] #main .tracking-wider {letter-spacing:.05em}
body[data-ed-view=ins] #main .font-label-lg {font-size:10px;line-height:14px}
body[data-ed-view=ins] #main .font-body-md {font-size:12px;line-height:16px}
body[data-ed-view=ins] #main .font-headline-sm {font-size:20px;line-height:26px}
body[data-ed-view=ins] #main .font-bold {font-weight:700}
body[data-ed-view=ins] #main .text-primary {color:var(--primary)}
body[data-ed-view=ins] #main .text-tertiary {color:var(--amber)}
body[data-ed-view=ins] #main .text-on-surface {color:var(--foreground)}
body[data-ed-view=ins] #main .text-on-surface-variant {color:var(--muted-foreground)}

body[data-ed-view=ins] #main .space-y-space-lg > * + * {margin-top:20px}
body[data-ed-view=ins] #main .space-y-space-xs > * + * {margin-top:8px}
body[data-ed-view=ins] #main .justify-between {justify-content:space-between}
body[data-ed-view=ins] #main .justify-end {justify-content:flex-end}
body[data-ed-view=ins] #main .items-end {align-items:flex-end}
body[data-ed-view=ins] #main .items-baseline {align-items:baseline}
body[data-ed-view=ins] #main .gap-space-xs {gap:6px}
body[data-ed-view=ins] #main .gap-1\.5 {gap:6px}
body[data-ed-view=ins] #main .w-full {width:100%}
body[data-ed-view=ins] #main .h-full {height:100%}
body[data-ed-view=ins] #main .h-36 {height:144px}
body[data-ed-view=ins] #main .flex-1 {flex:1 1 0%}
body[data-ed-view=ins] #main .p-space-lg {padding:16px}
body[data-ed-view=ins] #main .p-space-md {padding:12px}
body[data-ed-view=ins] #main .rounded-xl {border-radius:20px;background:var(--glass)}
body[data-ed-view=ins] #main .rounded-t-full {max-width:18px;border-radius:9px 9px 0 0;background:var(--glass-edge)}
body[data-ed-view=ins] #main .rounded-t-full.bg-gradient-to-t {background:linear-gradient(var(--amber),#ca8100)}
body[data-ed-view=ins] #main .text-right {text-align:right}
body[data-ed-view=ins] #main .font-label-sm {font-size:10px;color:var(--muted-foreground)}
body[data-ed-view=ins] #main .text-outline {color:var(--muted-foreground)}
body[data-ed-view=ins] #main .text-secondary {color:var(--success)}
body[data-ed-view=ins] #main :is(#scope-btn-2026,#scope-btn-all) {padding:7px 11px;font-size:12px}
body[data-ed-view=ins] #main .bg-surface-container-highest {background:var(--glass-edge)}
body[data-ed-view=ins] #main .font-display-lg {font:400 34px/38px "Instrument Serif",serif;color:var(--primary)}
body[data-ed-view=ins] #main .h-1\.5 {height:6px}
body[data-ed-view=ins] #main .h-1\.5 .bg-gradient-to-r {background:linear-gradient(90deg,var(--primary),var(--success))}
"""


# Material Symbols are replaced with glyphs in the offline fixture. Keep each
# glyph inside its half-star button so its selected color remains visible.
REVIEW_UTILITIES = """
.dct-review-sheet .dct-review-rate{flex:0 1 132px;min-width:0}
.dct-review-sheet .dct-review-rate button{position:relative;flex:1 1 0;min-width:0}
.dct-review-sheet .dct-review-rate button .material-symbols-outlined{width:200%;min-width:0;text-align:center}
.dct-review-sheet .dct-review-rate button:not(.half) .material-symbols-outlined{left:-100%}
"""


def fixture(raw, apk):
    if hashlib.sha256(raw).hexdigest() != DIGEST:
        raise ValueError("Unexpected website source. Review the pinned revision first.")
    source = raw.decode()
    lines = source.splitlines()
    styles = Styles()
    styles.feed(source)
    # Legacy markup before this late stylesheet is malformed. Keep the reviewed
    # Memories rules in a separate sheet so the browser receives the full layout.
    memory_css = "\n".join(lines[4233:4304])
    css = [BASE, MASTERPIECE_UTILITIES, INSIGHTS_UTILITIES] + styles.css + [REVIEW_UTILITIES, memory_css]
    with zipfile.ZipFile(apk) as z:
        for name, font, weights in (("Instrument Serif", "instrument_serif", "400"), ("Inter", "inter", "100 900")):
            encoded = base64.b64encode(z.read("res/font/dct_" + font + ".ttf")).decode()
            css.append("@font-face{font-family:'%s';font-weight:%s;src:url(data:font/ttf;base64,%s)}" % (name, weights, encoded))

    # Only the header, main, nav and reviewed pure formatting and Home functions.
    # No auth, sync, vault, account initialization, or external scripts.
    shell = "\n".join(lines[1487:1496]) + "<nav" + lines[1496].split("<nav", 1)[1].split("</nav>", 1)[0] + "</nav>"
    js = DATA + "\n".join(lines[1499:1501] + lines[1503:1508] + [lines[1635]] +
                           lines[1638:1663] + [lines[1664]] + lines[1669:1703] + lines[1716:1736]) + "\n"
    # Capture the choice sheet markup without invoking the site's editor or its actions.
    add_markup = lines[1999].split("md.innerHTML='", 1)[1].rsplit("';", 1)[0]
    js += "const addScreeningMarkup=" + json.dumps(add_markup) + ";\n"
    # Include only the inert form template, never its live search or submission handlers.
    editor_markup = "\n".join(lines[2010:2106]).removesuffix("`;")
    js += "const v=null, cin=[]; const screeningEditorMarkup=" + chr(96) + editor_markup + chr(96) + ";\n"
    # Run only the pinned text parser, form field setters, format choice, receipt math and status.
    # No OCR downloads, remote poster requests, storage, account or submission handlers.
    js += "function applySyntheticTicket(root, text) {\nconst $ = s => root.querySelector(s), q = $;\n"
    js += "\n".join(lines[2107:2109] + [lines[2110], lines[2120]] + lines[2359:2462]) + "\n"
    js += "const parsed = extractTicketText(text);\n"
    js += "\n".join(lines[2490:2499] + lines[2500:2504]) + "\ncalc();\n}\n"
    # Only the navigation sync function. Omit site-wide event and mutation listeners.
    js += "function syncReferenceTab(view) {\n" + "\n".join(lines[2513:2515]) + "\nsync();\n}\n"
    # Use the details builder up to the listener registration so the fixture cannot edit or delete.
    js += "\n".join(lines[1963:1969]) + "\n}\n"
    # Isolate the review template and its star markup from all event handlers.
    js += "\n".join(lines[1866:1873]) + "\n}\n"
    js += "\n".join(lines[1856:1866]) + "\n"
    js += "\n".join(lines[1817:1854]).replace("localStorage.getItem(goalKey)", "syntheticSpendingGoal(goalKey)") + "\n"
    # Keep the Memories page and editor template, stopping before the editor's event handlers.
    js += "\n".join(lines[4306:4333]) + "\n}\n"
    # Use only the profile dialog template. Provide one synthetic diary poster.
    # The original controller contains service calls and local storage writes.
    avatar_markup = lines[1578].split("md.innerHTML='", 1)[1].rsplit("';", 1)[0]
    js += "const avatarMarkup=" + json.dumps(avatar_markup) + ";\n"
    if "<script" in shell or "fetch(" in js or "localStorage" in js or "supabase" in js.lower():
        raise ValueError("Unexpected dependencies in Home fixture")
    start = """<!doctype html><html data-dct-appearance="glass"><head><meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; script-src 'nonce-c3ludGhldGlj'; font-src data:; img-src data:">
<style>"""
    body = '</style></head><body class="bg-surface text-on-surface font-body-md min-h-screen dct-home-view" data-ed-view="home">'
    # Preserve stylesheet boundaries. An unfinished rule in a legacy block must
    # never consume the later Home styles, which are separate sheets on the site.
    return start + "</style>\n<style>".join(css) + body + shell + '<script nonce="c3ludGhldGlj">' + js


def read_pinned_source(name):
    blob, digest = SOURCES[name]
    repository = "DCT-CINEMA/dct-cinema.github.io"
    raw_url = f"https://raw.githubusercontent.com/{repository}/{REVISION}/{name}"
    blob_url = f"https://api.github.com/repos/{repository}/git/blobs/{blob}"
    # The raw endpoint intermittently rate-limits CI. A Git blob is an independent
    # representation of the same pinned bytes, verified by the same SHA-256.
    for url, delay in ((raw_url, 0), (raw_url, 5), (blob_url, 0), (raw_url, 15)):
        if delay:
            time.sleep(delay)
        try:
            with urllib.request.urlopen(url, timeout=25) as response:
                data = response.read(1_500_000)
            if url == blob_url:
                payload = json.loads(data)
                if payload.get("encoding") != "base64" or payload.get("sha") != blob:
                    raise ValueError(f"Unexpected GitHub blob for {name}")
                data = base64.b64decode("".join(payload["content"].splitlines()), validate=True)
            if hashlib.sha256(data).hexdigest() != digest:
                raise ValueError(f"Unexpected bytes for pinned website source {name}")
            return data
        except (urllib.error.URLError, TimeoutError) as error:
            last_error = error
            print(f"Pinned {name} source is temporarily unavailable: {error}", flush=True)
    raise RuntimeError(f"Could not read verified website source {name}") from last_error


def capture_auth(tab, page, directory, source, account_css):
    # Use the website's form markup without its live account controller.
    template = source.decode().splitlines()[4379].strip()
    if not template.startswith("panel.innerHTML=") or 'class="dct-auth-form"' not in template:
        raise ValueError("Unexpected website auth template")
    account_style = "<style>" + account_css.decode() + "</style><style>"
    head = page.split("</head>", 1)[0].replace("<style>", account_style, 1)
    tab.set_content(head + """</head><body>
        <div class="mod ed-auth-modal"><div class="sheet">
            <div><h3>Settings</h3><button type="button" class="btn g">Close</button></div>
            <div></div><div id="account-panel"></div>
        </div></div>
        <script nonce="c3ludGhldGlj">
        function renderAuth(mode) {
            const panel = document.querySelector('#account-panel');
            const signup = mode === 'signup', reset = mode === 'reset';
            """ + template + """
            panel.querySelector('form').addEventListener('submit', event => event.preventDefault());
            panel.querySelectorAll('[data-mode]').forEach(link => {
                link.addEventListener('click', () => renderAuth(link.dataset.mode));
            });
        }
        renderAuth('signin');
        </script></body></html>
    """)
    tab.evaluate("document.fonts.ready")
    states = (
        ("sign-in", "Sign in", "Sign in"),
        ("sign-up", "Create your account", "Create account"),
        ("recovery", "Reset your password", "Send reset link"),
    )
    for mode, title, action in states:
        form = tab.locator(".dct-auth-form")
        if (form.locator(".ed-auth-title").text_content() != title or
            form.locator("button[type=submit]").text_content() != action or
            form.locator("#dct-pass").count() != int(mode != "recovery") or
            form.locator("#dct-name").count() != int(mode == "sign-up")):
            raise RuntimeError(f"Wrong controls in website auth reference for {mode}")
        if not form.evaluate("""node => getComputedStyle(node).borderRadius === '28px' &&
            node.querySelector('#dct-email').getBoundingClientRect().height === 44 &&
            node.getBoundingClientRect().width > 250"""):
            raise RuntimeError(f"Website auth styles did not render for {mode}")
        if mode == "sign-up":
            form.evaluate("node => node.scrollIntoView({block: 'nearest'})")
            if not form.evaluate("""node => {
                const rect = node.getBoundingClientRect();
                return rect.top >= 0 && rect.bottom <= window.innerHeight + 1 &&
                    node.querySelector('#dct-name').required &&
                    node.querySelector('#dct-pass').minLength === 8;
            }"""):
                raise RuntimeError("Website registration form did not fit")
        (directory / f"web-auth-{mode}.png").write_bytes(tab.screenshot(animations="disabled"))
        if mode == "sign-in":
            form.get_by_role("button", name="Create account").click()
        elif mode == "sign-up":
            form.get_by_role("button", name="Back to sign in").click()
            form.get_by_role("button", name="Forgot password?").click()


def capture_calendar(tab, page, directory, source, css):
    lines = source.decode().splitlines()
    # Use the pure website renderer and formatting helpers. Its network, cache,
    # account lookups and alert setup are outside these pinned slices.
    pure = "\n".join(lines[16:34] + lines[71:177])
    tab.set_content(page + pure + """
        function today() { return "2026-12-20"; }
        const dctCalendarMonth = new Date(2026, 11, 1);
        const dctCalendarSelected = "2026-12-24";
        const dctCalendarFilter = "all";
        const dctCalendarLastSync = "2026-12-20T10:00:00";
        const dctCalendarLoading = false, dctCalendarHasMore = false, dctCalendarError = "";
        const dctCalendarItems = [
            {title: "Synthetic Hindi Release", release_date: "2026-12-24", original_language: "hi"},
            {title: "Synthetic English Release", release_date: "2026-12-24", original_language: "en"},
            {title: "Synthetic Late Release", release_date: "2026-12-27", original_language: "hi"}
        ];
        document.body.dataset.edView = 'calendar';
        document.body.classList.remove('dct-home-view');
        document.querySelector('[data-ed-tab="home"]').removeAttribute('aria-current');
        document.getElementById('ed-nav-pill').style.opacity = '0';
        document.getElementById('ed-header-title').textContent = 'Calendar';
        document.querySelectorAll('#ed-header .month-control, #ed-header-wallet')
          .forEach(node => node.style.setProperty('display', 'none', 'important'));
        const settingsIcon = document.querySelector('#st .material-symbols-outlined');
        if (settingsIcon) settingsIcon.textContent = '⚙';
        document.getElementById('main').innerHTML = dctCalendarPage();
        </script></body></html>
    """)
    tab.add_style_tag(content=css.decode())
    tab.evaluate("document.fonts.ready")
    grid = tab.locator(".cal-grid")
    day = grid.locator(".cal-day.is-selected")
    update = tab.locator(".cal-days-left strong")
    if (grid.locator(".cal-day").count() != 31 or day.get_attribute("data-cal-date") != "2026-12-24" or
            day.locator(".cal-day-count").inner_text() != "2" or update.inner_text() != "4" or
            len(grid.evaluate("el => getComputedStyle(el).gridTemplateColumns.split(' ')")) != 7 or
            tab.locator(".cal-release").count() != 2):
        raise RuntimeError("Website calendar did not render the expected synthetic month")
    bounds = grid.bounding_box()
    if not bounds or bounds["height"] < 140 or bounds["y"] + bounds["height"] > 560:
        raise RuntimeError(f"Calendar grid obscured or unstyled: {bounds}")
    image = tab.screenshot(animations="disabled")
    if struct.unpack(">II", image[16:24]) != (320, 640):
        raise RuntimeError("Unexpected calendar reference viewport")
    (directory / "web-release-calendar.png").write_bytes(image)
    print("Rendered the pinned calendar, release countdown and selected-date cards")
    tab.locator(".cal-release").last.evaluate("el => el.scrollIntoView({block:'center', behavior:'instant'})")
    row_geometry = tab.evaluate("""() => {
        const nav = document.getElementById('ed-nav-inner').getBoundingClientRect();
        return Array.from(document.querySelectorAll('.cal-release'), el => {
            const r = el.getBoundingClientRect();
            return r.top >= 0 && r.bottom <= nav.top && r.height > 40;
        });
    }""")
    if row_geometry != [True, True]:
        raise RuntimeError(f"Calendar release rows obscured: {row_geometry}")
    rows = tab.screenshot(animations="disabled")
    if rows == image or struct.unpack(">II", rows[16:24]) != (320, 640):
        raise RuntimeError("Selected release rows did not render")
    (directory / "web-release-calendar-rows.png").write_bytes(rows)



def capture_hub(tab, directory):
    # Sample the actual entrance animation before Chrome has a chance to finish it.
    opening = tab.evaluate("""async () => {
        document.getElementById('dct-hub-trigger').click();
        const panel = document.querySelector('.dct-hub-panel');
        const motion = panel.getAnimations().find(a => a.animationName === 'dctHubIn');
        if (!motion || motion.effect.getTiming().duration !== 180)
            throw new Error('Missing Cinema Hub entrance animation');
        motion.pause();
        await motion.ready;
        motion.currentTime = 90;
        const icons = {movie_filter:'▤', calendar_month:'▦', auto_stories:'◫'};
        panel.querySelectorAll('.material-symbols-outlined').forEach(el => {
            el.textContent = icons[el.textContent.trim()] || '';
            el.style.lineHeight = '1';
        });
        const b = panel.getBoundingClientRect();
        return [b.top, b.width, Number(getComputedStyle(panel).opacity)];
    }""")
    frame = tab.screenshot(animations="allow")
    settled = tab.evaluate("""async () => {
        const panel = document.querySelector('.dct-hub-panel');
        const motion = panel.getAnimations().find(a => a.animationName === 'dctHubIn');
        motion.play();
        await motion.finished;
        const tiles = Array.from(panel.querySelectorAll('.dct-hub-item'));
        const [calendar, wrapped] = tiles;
        if (tiles.length !== 2 || calendar.dataset.hubView !== 'calendar' || calendar.disabled ||
            !calendar.innerText.includes('Cinema Calendar') || !wrapped.disabled ||
            !wrapped.innerText.includes('Cinema Wrapped') || !wrapped.innerText.includes('Coming soon') ||
            document.getElementById('dct-hub-trigger').getAttribute('aria-expanded') !== 'true')
            throw new Error('Unexpected Cinema Hub destinations');
        const b = panel.getBoundingClientRect(), a = calendar.getBoundingClientRect(), z = wrapped.getBoundingClientRect();
        if (b.left !== 16 || b.top !== 76 || b.width !== 288 || b.bottom > innerHeight ||
            a.height < 58 || a.top !== z.top || a.right >= z.left || Math.abs(a.width - z.width) > 1 ||
            document.elementFromPoint(a.left+10, a.top+10)?.closest('button') !== calendar)
            throw new Error('Cinema Hub grid did not render or was obscured');
        return [b.top, b.width, Number(getComputedStyle(panel).opacity)];
    }""")
    final = tab.screenshot(animations="disabled")
    if (not (opening[0] < settled[0] and opening[1] < settled[1] and .65 < opening[2] < .72 and settled[2] == 1)
            or frame == final or any(struct.unpack(">II", p[16:24]) != (320, 640) for p in (frame, final))):
        raise RuntimeError(f"Cinema Hub motion did not render: {opening}, {settled}")
    tab.keyboard.press("Escape")
    if tab.locator('#dct-hub-overlay').count() or tab.locator('#dct-hub-trigger').get_attribute('aria-expanded') != 'false':
        raise RuntimeError("Cinema Hub did not dismiss")
    (directory / "web-cinema-hub-opening.png").write_bytes(frame)
    (directory / "web-cinema-hub.png").write_bytes(final)
    print("Verified Cinema Hub at 90 ms and after settling:", opening, settled)


def capture_profile_library(tab, directory):
    tab.evaluate("""() => {
        const overlay = document.createElement('div');
        overlay.className = 'mod dct-avatar-modal';
        overlay.innerHTML = avatarMarkup;
        document.body.append(overlay);
        overlay.querySelector('[data-av-tab="library"]').setAttribute('aria-pressed', 'true');
        const art = document.createElement('canvas');
        art.width = art.height = 64;
        const ctx = art.getContext('2d');
        ctx.fillStyle = '#272146';
        ctx.fillRect(0, 0, 64, 64);
        ctx.fillStyle = '#ffb057';
        ctx.beginPath();
        ctx.arc(32, 32, 21, 0, Math.PI * 2);
        ctx.fill();
        const poster = art.toDataURL('image/jpeg', .9);
        const body = overlay.querySelector('.dct-avatar-body');
        body.innerHTML = '<h3>From your diary</h3><div class="dct-avatar-grid"><button type="button" class="dct-avatar-tile" aria-pressed="true"><img alt=""><span>Synthetic Matinee</span></button></div>';
        body.querySelector('img').src = poster;
        const preview = overlay.querySelector('.dct-avatar-large');
        preview.classList.add('dct-has-avatar');
        const img = document.createElement('img');
        img.src = poster;
        img.alt = 'Selected picture';
        img.className = 'dct-avatar-image';
        preview.append(img);
        overlay.querySelector('.dct-avatar-choice-label').textContent = 'Synthetic Matinee';
    }""")
    tab.wait_for_function("""() => {
        const panel = document.querySelector('.dct-avatar-modal .sheet');
        const preview = panel.querySelector('.dct-avatar-large img');
        const tile = panel.querySelector('.dct-avatar-tile img');
        const save = panel.querySelector('.dct-avatar-save').getBoundingClientRect();
        return preview.complete && preview.naturalWidth === 64 && tile.complete && tile.naturalWidth === 64 &&
            Math.abs(preview.getBoundingClientRect().width - 86) < 2 &&
            getComputedStyle(panel.querySelector('.dct-avatar-grid')).gridTemplateColumns.split(' ').length === 3 &&
            panel.querySelector('.dct-avatar-tile').getAttribute('aria-pressed') === 'true' &&
            save.height >= 44 && save.bottom <= innerHeight;
    }""", timeout=5000)
    frame = tab.screenshot(animations="disabled")
    if struct.unpack(">II", frame[16:24]) != (320, 640):
        raise RuntimeError("Unexpected profile reference viewport")
    (directory / "web-profile-library.png").write_bytes(frame)
    print("Rendered the synthetic profile preview and selected diary poster")
    tab.evaluate("""() => {
        const overlay = document.querySelector('.dct-avatar-modal');
        overlay.querySelector('[data-av-tab="library"]').setAttribute('aria-pressed', 'false');
        overlay.querySelector('[data-av-tab="search"]').setAttribute('aria-pressed', 'true');
        const body = overlay.querySelector('.dct-avatar-body');
        const tile = body.querySelector('.dct-avatar-grid');
        tile.querySelector('button span').textContent = 'Synthetic portrait';
        const heading = document.createElement('h3');
        heading.textContent = 'Character & cast portraits';
        const back = document.createElement('button');
        back.className = 'dct-avatar-back';
        back.textContent = '‹ Back to movie search';
        body.replaceChildren(back, heading, tile);
        overlay.querySelector('.dct-avatar-choice-label').textContent = 'Synthetic portrait';
    }""")
    tab.wait_for_function("""() => {
        const panel = document.querySelector('.dct-avatar-modal .sheet');
        const heading = panel.querySelector('.dct-avatar-body h3');
        const tile = panel.querySelector('.dct-avatar-tile img');
        return heading.textContent === 'Character & cast portraits' && heading.getBoundingClientRect().height > 0 &&
            tile.complete && tile.naturalWidth === 64 && tile.getBoundingClientRect().bottom <= innerHeight;
    }""", timeout=5000)
    artwork_frame = tab.screenshot(animations="disabled")
    if artwork_frame == frame or struct.unpack(">II", artwork_frame[16:24]) != (320, 640):
        raise RuntimeError("Movie artwork reference did not render")
    (directory / "web-profile-artwork.png").write_bytes(artwork_frame)
    print("Rendered the synthetic movie artwork tab and selected portrait")
    tab.evaluate("""() => {
        const overlay = document.querySelector('.dct-avatar-modal');
        overlay.querySelector('[data-av-tab="search"]').setAttribute('aria-pressed', 'false');
        overlay.querySelector('[data-av-tab="upload"]').setAttribute('aria-pressed', 'true');
        const body = overlay.querySelector('.dct-avatar-body');
        body.innerHTML = '<label class="dct-avatar-upload"><span class="material-symbols-outlined" aria-hidden="true">▧</span><b>Choose from gallery</b><small>Personal photos, fan art or character screenshots</small><input type="file" accept="image/jpeg,image/png,image/webp,image/gif,image/avif" aria-label="Upload profile picture"></label><p class="dct-avatar-hint">Your image is cropped to a square and stored locally. Maximum 10 MB.</p>';
        const thumbnail = document.createElement('canvas');
        thumbnail.width = thumbnail.height = 256;
        const colors = thumbnail.getContext('2d');
        colors.fillStyle = '#65d6a7';
        colors.fillRect(0, 0, 256, 128);
        colors.fillStyle = '#e878b0';
        colors.fillRect(0, 128, 256, 128);
        overlay.querySelector('.dct-avatar-image').src = thumbnail.toDataURL('image/jpeg', .85);
        overlay.querySelector('.dct-avatar-choice-label').textContent = 'Uploaded picture';
    }""")
    upload_geometry = tab.evaluate("""async () => {
        const panel = document.querySelector('.dct-avatar-modal .sheet');
        const image = panel.querySelector('.dct-avatar-image');
        await image.decode();
        const action = panel.querySelector('.dct-avatar-save');
        // The pinned dialog is scrollable. Bring its save row into the 640px viewport.
        action.scrollIntoView({block: 'nearest', inline: 'nearest', behavior: 'instant'});
        const preview = image.getBoundingClientRect();
        const upload = panel.querySelector('.dct-avatar-upload').getBoundingClientRect();
        const save = action.getBoundingClientRect();
        const viewport = panel.getBoundingClientRect();
        return { width: image.naturalWidth, height: image.naturalHeight,
            previewTop: preview.top, sheetTop: viewport.top, uploadHeight: upload.height,
            saveBottom: save.bottom, saveHeight: save.height, visibleBottom: Math.min(innerHeight, viewport.bottom) };
    }""")
    if (upload_geometry["width"] != 256 or upload_geometry["height"] != 256 or
            upload_geometry["previewTop"] < upload_geometry["sheetTop"] or upload_geometry["uploadHeight"] <= 60 or
            upload_geometry["saveHeight"] < 44 or upload_geometry["saveBottom"] > upload_geometry["visibleBottom"] + 1):
        raise RuntimeError(f"Upload reference did not show the preview and controls: {upload_geometry}")
    upload_frame = tab.screenshot(animations="disabled")
    if upload_frame in (frame, artwork_frame) or struct.unpack(">II", upload_frame[16:24]) != (320, 640):
        raise RuntimeError("Gallery upload reference did not render")
    (directory / "web-profile-upload.png").write_bytes(upload_frame)
    print("Rendered a synthetic uploaded picture and the website gallery controls")


def capture_tab_transition(tab, destination, origin, target):
    # Use the real CSS transition on the destination screen. Hold its timeline at
    # 100 ms so a slow screenshot encoder cannot accidentally capture the endpoint.
    sample = tab.evaluate("""async ([origin, target]) => {
        const pill = document.getElementById('ed-nav-pill');
        const settled = () => Promise.all(pill.getAnimations().map(a => a.finished));
        await settled();
        syncReferenceTab(origin);
        await settled();
        const start = pill.getBoundingClientRect();
        syncReferenceTab(target);
        const motion = pill.getAnimations().find(a => a.transitionProperty === 'transform');
        if (!motion || motion.effect.getTiming().duration !== 200)
            throw new Error('Expected the website 200 ms tab transition');
        motion.pause();
        await motion.ready;
        motion.currentTime = 100;
        const active = document.querySelector('#ed-nav-inner [aria-current="page"]');
        const end = active.getBoundingClientRect();
        const mid = pill.getBoundingClientRect();
        if (active.dataset.edTab !== target || mid.bottom > innerHeight || mid.top < innerHeight - 90 ||
            Math.abs(mid.width - end.width) > 1 || Math.abs(mid.top - start.top) > 1)
            throw new Error('Tab target or indicator geometry changed');
        return [(mid.left - start.left) / (end.left - start.left), mid.left, end.left];
    }""", [origin, target])
    if not .65 < sample[0] < .72:
        raise RuntimeError(f"Unexpected website ease-out position: {sample}")
    frame = tab.screenshot(animations="allow")
    end = tab.evaluate("""async () => {
        const pill = document.getElementById('ed-nav-pill');
        const motion = pill.getAnimations().find(a => a.transitionProperty === 'transform');
        motion.play();
        await motion.finished;
        return pill.getBoundingClientRect().left;
    }""")
    if (abs(end - sample[2]) > 1 or abs(end - sample[1]) < 30 or
            struct.unpack(">II", frame[16:24]) != (320, 640) or frame == tab.screenshot(animations="disabled")):
        raise RuntimeError(f"Tab transition did not render and settle on {target}")
    destination.write_bytes(frame)
    print(f"Rendered {origin} to {target} tab indicator at 100 ms, then settled:", sample)


def capture_diary_states(tab, directory):
    frames = set()

    def capture(name, locator):
        bounds = locator.bounding_box()
        nav = tab.locator("#ed-nav-inner").bounding_box()
        if not bounds or not nav or bounds["y"] < 0 or bounds["y"] + bounds["height"] > nav["y"]:
            raise RuntimeError(f"Diary reference {name} is obscured: {bounds}")
        frame = tab.screenshot(animations="disabled")
        if frame in frames or struct.unpack(">II", frame[16:24]) != (320, 640):
            raise RuntimeError(f"Diary reference {name} did not render")
        frames.add(frame)
        (directory / f"web-{name}.png").write_bytes(frame)

    visit = tab.locator("#ed-visits article")
    breakdown = tab.locator(".ed-year-detail")
    tab.evaluate("window.scrollTo({top: document.documentElement.scrollHeight, behavior: 'instant'})")
    # The website displays these titles in uppercase. Compare the source text.
    if visit.count() != 1 or visit.locator("h3").text_content() != "Synthetic December Film":
        raise RuntimeError("December visit did not render")
    capture("diary-visits", visit)
    breakdown.locator("summary").click()
    if breakdown.locator(":scope > button").count() != 12:
        raise RuntimeError("Full year breakdown is missing month rows")
    november = breakdown.locator('[data-ed-month="2026-11"]')
    tab.evaluate("window.scrollTo({top: document.documentElement.scrollHeight, behavior: 'instant'})")
    if "November · 1 movies" not in november.inner_text() or "₹150" not in november.inner_text():
        raise RuntimeError("Wrong synthetic November breakdown")
    capture("diary-year-breakdown", november)
    november.click()
    tab.wait_for_function("document.querySelector('#ed-visits-title').textContent === 'November visits' && document.querySelector('.ed-month[aria-pressed=true]').dataset.edMonth === '2026-11'")
    tab.locator(".ed-months [data-ed-month='2026-12']").click()
    tab.evaluate("window.scrollTo({top: 0, behavior: 'instant'})")
    search = tab.locator("#ed-search")
    clear = tab.locator("#ed-clear-search")
    search.fill("  ")
    if clear.is_visible() or not tab.locator(".ed-carousel").is_visible():
        raise RuntimeError("Blank diary search hid normal content")
    search.fill("Synthetic November")
    if (visit.count() != 1 or visit.locator("h3").text_content() != "Synthetic November Film" or
            tab.locator(".ed-carousel").is_visible() or tab.locator(".ed-search svg").count() != 1):
        raise RuntimeError("Cross-month diary search did not render the expected visit")
    search.blur()
    capture("diary-search", visit)
    search.fill("No synthetic match")
    search.blur()
    empty = tab.locator(".ed-empty")
    if "No matching screenings" not in empty.inner_text() or visit.count() != 0:
        raise RuntimeError("Diary search empty state failed to render")
    empty.locator(".material-symbols-outlined").evaluate("icon => icon.textContent = '▣'")
    capture("diary-search-empty", empty)
    clear.click()
    if search.input_value() or not search.evaluate("el => document.activeElement === el") or not tab.locator(".ed-carousel").is_visible():
        raise RuntimeError("Clearing diary search did not restore the summary")
    print("Rendered the pinned diary visits, year breakdown, search result and empty state")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("directory", type=Path)
    parser.add_argument("--source", type=Path, help="Local copy of the pinned index.html")
    parser.add_argument("--calendar-source-dir", type=Path, help="Directory containing the pinned calendar.js and calendar.css")
    args = parser.parse_args()
    if args.source:
        raw = args.source.read_bytes()
    else:
        raw = read_pinned_source("index.html")
    page = fixture(raw, args.apk)
    calendar_sources = []
    for name in ("calendar.js", "calendar.css"):
        data = (args.calendar_source_dir / name).read_bytes() if args.calendar_source_dir else read_pinned_source(name)
        if hashlib.sha256(data).hexdigest() != SOURCES[name][1]:
            raise ValueError(f"Unexpected bytes for {name}")
        calendar_sources.append(data)
    chrome = shutil.which("google-chrome") or shutil.which("chromium")
    if not chrome:
        raise RuntimeError("Chrome is required for the Home layout comparison")
    args.directory.mkdir(exist_ok=True, parents=True)
    previous = None
    # A small desktop window can still lay out at Chrome's 500px minimum width.
    # Emulate the CSS viewport directly, with no browser chrome or external requests.
    with sync_playwright() as engine:
        browser = engine.chromium.launch(executable_path=chrome, headless=True)
        context = browser.new_context(offline=True, viewport={"width": 320, "height": 640}, device_scale_factor=1)
        diary_tab = context.new_page()
        diary_tab.set_content(page + RENDER + "</script></body></html>")
        diary_tab.wait_for_function("document.title === 'DCT_REFERENCE_READY'")
        capture_diary_states(diary_tab, args.directory)
        diary_tab.close()
        for index, label in enumerate(("monthly", "yearly")):
            tab = context.new_page()
            tab.set_content(page + f"dctEditorialSummary={index};" + RENDER + "</script></body></html>")
            tab.evaluate("document.fonts.ready")
            tab.wait_for_function("Boolean(document.body.dataset.measurements)", timeout=10000)
            metrics = tab.evaluate("document.body.dataset.measurements")
            print("Carousel width, height, extent, scroll offset, month strip height, and section tops:", metrics)
            if tab.title() != "DCT_REFERENCE_READY":
                raise RuntimeError("Website reference did not finish rendering")
            tab.wait_for_function(
                "index => Math.abs(document.querySelectorAll('.ed-summary-card')[index].getBoundingClientRect().x - 16) < 1",
                arg=index, timeout=10000)
            png = tab.screenshot(animations="disabled")
            tab.close()
            if struct.unpack(">II", png[16:24]) != (320, 640):
                raise RuntimeError("Unexpected viewport")
            if previous == png:
                raise RuntimeError("Monthly and yearly references are identical")
            previous = png
            (args.directory / ("web-" + label + ".png")).write_bytes(png)
            print("Rendered synthetic", label, "at 320 x 640 using", REVISION)
        tab = context.new_page()
        tab.set_content(page + "dctEditorialSummary=1;" + RENDER + "</script></body></html>")
        tab.wait_for_function("document.title === 'DCT_REFERENCE_READY' && document.querySelector('.ed-carousel').scrollLeft > 295")
        search = tab.locator(".ed-search").bounding_box()
        # Confirm the actual website dot handler drives a smooth scroll and settles on Monthly.
        tab.evaluate("""() => {
            const carousel = document.querySelector('.ed-carousel');
            const start = carousel.scrollLeft;
            document.querySelector('[data-ed-summary="0"]').click();
            return new Promise((resolve, reject) => {
                let sawBoth = false;
                const limit = performance.now() + 2500;
                function sample() {
                    const offset = carousel.scrollLeft;
                    if (offset > carousel.clientWidth * .15 && offset < start - carousel.clientWidth * .15) sawBoth = true;
                    if (offset < 1 && sawBoth) resolve();
                    else if (performance.now() >= limit) reject(new Error("Home did not show both cards during a smooth scroll"));
                    else requestAnimationFrame(sample);
                }
                requestAnimationFrame(sample);
            });
        }""")
        if tab.locator('[data-ed-summary="0"]').get_attribute("aria-pressed") != "true":
            raise RuntimeError("Home did not select Monthly after scrolling")
        # Hold both cards in view for a repeatable frame after checking the real motion above.
        visible = tab.evaluate("""() => {
            const carousel = document.querySelector('.ed-carousel');
            carousel.style.scrollSnapType = 'none';
            carousel.scrollTo({left: (carousel.scrollWidth - carousel.clientWidth) / 2, behavior: "instant"});
            const viewport = carousel.getBoundingClientRect();
            return Array.from(carousel.children, card => {
                const rect = card.getBoundingClientRect();
                return Math.min(rect.right, viewport.right) - Math.max(rect.left, viewport.left);
            });
        }""")
        if not all(120 < width < 160 for width in visible) or tab.locator(".ed-search").bounding_box() != search:
            raise RuntimeError(f"Unexpected Home transition geometry: {visible}")
        # The scroll listener updates the selected dot on a later frame.
        tab.wait_for_function("""() => {
            const carousel = document.querySelector('.ed-carousel');
            const selected = document.querySelector('[data-ed-summary="1"]');
            return carousel.scrollLeft > carousel.clientWidth / 2 &&
                selected.getAttribute('aria-pressed') === 'true' &&
                selected.getBoundingClientRect().width === 20;
        }""", timeout=4000)
        (args.directory / "web-summary-midpoint.png").write_bytes(tab.screenshot(animations="disabled"))
        tab.close()
        tab = context.new_page()
        tab.set_content(page + INSIGHTS_RECORDS + RENDER + "</script></body></html>")
        tab.wait_for_function("document.title === 'DCT_REFERENCE_READY'")
        capture_tab_transition(tab, args.directory / "web-navigation.png", "insights", "home")
        tab.close()
        print("Verified smooth Home navigation and rendered both cards at the midpoint")
        # The pinned Hub controller only creates the panel and dispatches local events.
        # Isolate it on its own offline page, without the site's navigation listeners.
        controller = "\n".join(raw.decode("utf-8").splitlines()[3936:3961])
        tab = context.new_page()
        tab.set_content(page + RENDER + controller + "</script></body></html>")
        tab.wait_for_function("document.title === 'DCT_REFERENCE_READY'")
        capture_hub(tab, args.directory)
        tab.close()
        tab = context.new_page()
        tab.set_content(page + RENDER + "</script></body></html>")
        tab.wait_for_function("document.title === 'DCT_REFERENCE_READY'")
        capture_profile_library(tab, args.directory)
        tab.close()
        tab = context.new_page()
        capture_calendar(tab, page, args.directory, *calendar_sources)
        tab.close()
        tab = context.new_page()
        tab.set_content(page + MASTERPIECE + "</script></body></html>")
        tab.evaluate("document.fonts.ready")
        geometry = tab.evaluate("""() => {
            const grid=document.querySelector('.mp-poster-grid');
            const posters=Array.from(document.querySelectorAll('.mp-poster-wrap'),e=>e.getBoundingClientRect());
            return [grid.clientWidth, posters.map(p=>[p.x,p.y,p.width,p.height])];
        }""")
        width, posters = geometry
        if width != 288 or len(posters) != 3 or len({p[1] for p in posters}) != 1 or len({p[0] for p in posters}) != 3:
            raise RuntimeError(f"Masterpiece grid did not render three columns: {geometry}")
        if not all(abs(p[3] / p[2] - 1.5) < .02 for p in posters):
            raise RuntimeError(f"Masterpiece poster proportions differ: {geometry}")
        png = tab.screenshot(animations="disabled")
        if struct.unpack(">II", png[16:24]) != (320, 640):
            raise RuntimeError("Unexpected Masterpiece viewport")
        (args.directory / "web-masterpiece.png").write_bytes(png)
        print("Rendered synthetic Masterpiece at 320 x 640:", geometry)
        for scope, values in (("year", ["2", "₹300", "₹100", "₹150"]), ("all", ["3", "₹390", "₹110", "₹130"])):
            tab = context.new_page()
            tab.set_content(page + f"insightsScope='{scope}';" + INSIGHTS + "</script></body></html>")
            tab.evaluate("document.fonts.ready")
            card_layout = tab.evaluate("""() => Array.from(document.querySelectorAll('.ed-insight-stats>div'), node => {
                    const bounds = node.getBoundingClientRect();
                    return [Math.round(bounds.x), Math.round(bounds.y), Math.round(bounds.width), node.querySelector('b').textContent];
                })""")
            if ([card[-1] for card in card_layout] != values or
                [card[0] for card in card_layout] != [16, 165, 16, 165] or
                any(card[2] != 139 for card in card_layout) or not 160 <= card_layout[0][1] < card_layout[2][1] < 425):
                raise RuntimeError(f"Insights stats did not render as expected for {scope}: {card_layout}")
            png = tab.screenshot(animations="disabled")
            if scope == "year":
                capture_tab_transition(tab, args.directory / "web-navigation-insights.png", "home", "insights")
            tab.close()
            if struct.unpack(">II", png[16:24]) != (320, 640):
                raise RuntimeError("Unexpected Insights viewport")
            (args.directory / f"web-insights-{scope}.png").write_bytes(png)
            print(f"Rendered synthetic Insights ({scope}) at 320 x 640: {card_layout}")
        tab = context.new_page()
        tab.set_content(page + RENDER + """
            const sheet = document.createElement('div');
            sheet.className = 'mod ed-add-choice';
            sheet.innerHTML = addScreeningMarkup;
            document.body.appendChild(sheet);
            </script></body></html>""")
        tab.evaluate("document.fonts.ready")
        tab.emulate_media(reduced_motion="reduce")
        panel = tab.locator('.ed-add-choice .sheet')
        panel.wait_for(state='visible')
        size = panel.bounding_box()
        choices = panel.locator('.ed-choice-options button')
        labels = choices.locator('b').all_text_contents()
        if (not size or round(size['width']) != 320 or abs(size['y'] + size['height'] - 640) > 2 or
            labels != ['SCAN CINEMA TICKET', 'ADD MANUALLY'] or
            any(button.bounding_box()['height'] < 72 for button in choices.all())):
            raise RuntimeError(f"Add screening sheet did not render as expected: {size}, {labels}")
        png = tab.screenshot(animations="disabled")
        if struct.unpack(">II", png[16:24]) != (320, 640):
            raise RuntimeError("Unexpected Add screening viewport")
        (args.directory / "web-add-screening.png").write_bytes(png)
        print("Rendered synthetic Add screening at 320 x 640:", size)
        tab = context.new_page()
        tab.set_content(page + RENDER + """
            const editor = document.createElement('div');
            editor.className = 'mod movie-form-modal';
            editor.innerHTML = screeningEditorMarkup;
            editor.querySelector('#pv').innerHTML='<div style="display:grid;place-items:center;color:#fbbf54;background:#16131a">◉</div>';
            const icons={movie:'▣',theaters:'▣',close:'×',photo_camera:'▣',document_scanner:'▧',upload_file:'↑',travel_explore:'⌕'};
            editor.querySelectorAll('.material-symbols-outlined').forEach(e=>{e.textContent=icons[e.textContent.trim()]||''});
            document.body.appendChild(editor);
            </script></body></html>""")
        tab.evaluate("document.fonts.ready")
        tab.emulate_media(reduced_motion="reduce")
        form = tab.locator('.movie-form-modal .cinema-sheet')
        form.wait_for(state="visible")
        poster = form.locator(".cm-poster-card").bounding_box()
        scanner = form.locator(".cm-art-tools").bounding_box()
        submit = form.locator(".cm-submit")
        if (not poster or not scanner or abs(poster['y'] - scanner['y']) > 2 or
            poster['width'] < 95 or scanner['width'] < 115 or "Log & Add Movie" not in submit.text_content()):
            raise RuntimeError(f"Screening editor tools did not render as expected: {poster}, {scanner}")
        png = tab.screenshot(animations="disabled")
        if struct.unpack(">II", png[16:24]) != (320, 640):
            raise RuntimeError("Unexpected screening editor viewport")
        (args.directory / "web-screening-editor.png").write_bytes(png)
        print("Rendered synthetic screening editor at 320 x 640:", poster, scanner)
        ticket = "\n".join([
            "BookMyShow", "YOUR TICKET", "Movie: Synthetic Feature", "PVR Cedar House",
            "Show Date: 16 Dec 2026", "Show Time: 7:30 PM", "Format: IMAX", "Seats: C12, C13",
            "Booking ID: REF40925", "Original Ticket Price: INR 250.00", "Amount Paid: INR 175.00"
        ])
        original_editor = form.inner_html()
        form.evaluate("""(root, text) => {
            applySyntheticTicket(root, text);
            root.querySelector('#dct-ticket-status span').textContent = '✦';
            root.querySelector('#ti').scrollIntoView({block:'start'});
        }""", ticket)
        expected = {"ti": "Synthetic Feature", "ci": "PVR Cedar House", "dt": "2026-12-16",
                    "dct-show-time": "19:30", "dct-seats": "C12, C13", "dct-booking-id": "REF40925",
                    "dct-ticket-platform": "BookMyShow", "fm": "IMAX", "op": "250", "ds": "175"}
        if any(form.locator("#" + key).input_value() != value for key, value in expected.items()):
            raise RuntimeError("Website parser did not fill all ten synthetic screening fields")
        status = form.locator("#dct-ticket-status")
        if ("Detected 10 details from BookMyShow" not in status.inner_text()
                or "Original ₹250 · Paid ₹175" not in status.inner_text()
                or form.locator("#format-options .active").inner_text() != "IMAX"
                or form.locator("#ticket-saved").inner_text() != "₹75"):
            raise RuntimeError("Website scan review, projection or savings differs from the ticket")
        for name, selectors in (("review", ["#ti", "#dct-ticket-status"]),
                                ("receipt", ["#op", "#ds", "#ticket-saved"])):
            if name == "receipt":
                form.locator(".cm-ticket").evaluate("node => node.scrollIntoView({block: 'center'})")
            for selector in selectors:
                visible = form.locator(selector).evaluate("""node => {
                    const r = node.getBoundingClientRect();
                    const hit = document.elementFromPoint(r.x + r.width / 2, r.y + r.height / 2);
                    return r.width > 0 && r.height > 0 && r.top >= 0 && r.bottom <= innerHeight &&
                        r.left >= 0 && r.right <= innerWidth && node.contains(hit);
                }""")
                if not visible:
                    raise RuntimeError(f"Website ticket field hidden or clipped: {selector}")
            capture = tab.screenshot(animations="disabled")
            if struct.unpack(">II", capture[16:24]) != (320, 640) or capture == png:
                raise RuntimeError("Expected a distinct, full-size website scan capture")
            (args.directory / f"web-screening-scan-{name}.png").write_bytes(capture)
        form.evaluate("(root, original) => {root.innerHTML = original;}", original_editor)
        # Compare the same editor after selecting the synthetic test's projection format.
        format_options = form.locator(".cm-format-choice")
        if format_options.count() != 6:
            raise RuntimeError("Projection format grid is missing its six standard choices")
        form.locator("#format-options").evaluate("""grid => {
            grid.querySelector(".active").classList.remove("active");
            grid.querySelector('[data-format="Dolby"]').classList.add("active");
            grid.scrollIntoView({block: 'center'});
        }""")
        format_rows = format_options.evaluate_all("nodes => nodes.map(n => Math.round(n.getBoundingClientRect().y))")
        if len(set(format_rows)) != 2 or any(format_rows.count(row) != 3 for row in set(format_rows)):
            raise RuntimeError(f"Projection choices are not in two rows of three: {format_rows}")
        (args.directory / "web-screening-formats.png").write_bytes(tab.screenshot(animations="disabled"))
        form.locator("#op").fill("200.00")
        form.locator("#ds").fill("135.50")
        form.locator("#ticket-saved").evaluate("""node => {
            const form = node.closest('form');
            const original = Number(form.querySelector('#op').value);
            const paid = Number(form.querySelector('#ds').value);
            node.textContent = inr(Math.max(original - paid, 0));
        }""")
        form.locator(".cm-ticket").evaluate("node => node.scrollIntoView({block: 'center'})")
        if form.locator("#ticket-saved").text_content() != "₹64.5":
            raise RuntimeError("Unexpected savings in synthetic receipt")
        (args.directory / "web-screening-receipt.png").write_bytes(tab.screenshot(animations="disabled"))
        print("Rendered synthetic screening formats and receipt at 320 x 640")
        form.locator("#gn").select_option("Action")
        form.locator("#star-container").evaluate("""stars => {
            const form = stars.closest('form'), rating = 3.5;
            [...stars.querySelectorAll('[data-rating]')].forEach(star => {
                const value = Number(star.dataset.rating);
                star.classList.toggle('selected', rating >= value);
                star.classList.toggle('half-selected', rating === value - .5);
            });
            form.querySelector('#rt').value = String(rating);
            form.querySelector('#rating-val').textContent = rating.toFixed(1) + ' / 5.0';
            form.querySelector('#mp').value = '1';
            form.querySelector('#masterpiece-switch').classList.add('on');
            stars.scrollIntoView({block: 'center'});
        }""")
        if (form.locator('#star-container .selected').count() != 3 or
            form.locator('#star-container .half-selected').count() != 1 or
            form.locator('#rating-val').text_content() != '3.5 / 5.0'):
            raise RuntimeError("Synthetic editor half-star state is missing")
        (args.directory / "web-screening-rating.png").write_bytes(tab.screenshot(animations="disabled"))
        print("Rendered synthetic screening genre, rating, and Masterpiece controls")
        tab = context.new_page()
        tab.set_content(page + RENDER + """
            showMovieDetails({id:501,title:'Synthetic Matinee',date:'2025-11-14',rating:3.5,
                fmt:'IMAX',cin:'Synthetic Auditorium',price:135.5,disc:64.5,g:'Action',
                masterpiece:true,time:'15:30',seats:'A12',bookingId:'TEST-501',ticketPlatform:'Synthetic Desk'});
            const detail = document.querySelector('.movie-detail-panel');
            const icons = {close:'×',edit:'✎',hotel_class:'☆',rate_review:'▤',delete_outline:'×',star:'★',star_half:'◐',star_border:'☆'};
            detail.querySelectorAll('.material-symbols-outlined').forEach(e=>{e.textContent=icons[e.textContent.trim()]||''});
            </script></body></html>""")
        tab.evaluate("document.fonts.ready")
        tab.emulate_media(reduced_motion="reduce")
        detail = tab.locator('.movie-detail-panel')
        detail.wait_for(state="visible")
        size = detail.bounding_box()
        if (not size or round(size['width']) != 288 or
            detail.locator('.movie-detail-facts b').all_text_contents()[:3] != ['₹135.5', '₹200', '₹64.5'] or
            detail.locator('.movie-detail-actions button').count() != 4):
            raise RuntimeError(f"Screening details did not render as expected: {size}")
        (args.directory / "web-screening-details.png").write_bytes(tab.screenshot(animations="disabled"))
        print("Rendered synthetic screening details at 320 x 640:", size)
        tab = context.new_page()
        tab.set_content(page + RENDER + """
            movies.push({id:501,title:'Synthetic Matinee',date:'2025-11-14',review:{
               story:3.5,overall:4.5,text:'A synthetic review',highlight:'Synthetic highlight',spoilers:true,rewatch:'maybe'
            }});
            dctOpenReview(501);
            const review = document.querySelector('.dct-review-sheet');
            const icons={close:'×',rate_review:'✦',auto_stories:'▣',flare:'✦',graphic_eq:'▥',videocamera:'▣',movie_filter:'▣',
                         star:'★',bookmark:'▣'};
            review.querySelectorAll('.material-symbols-outlined').forEach(e=>{e.textContent=icons[e.textContent.trim()]||''});
            </script></body></html>""")
        tab.evaluate("document.fonts.ready")
        tab.emulate_media(reduced_motion="reduce")
        review = tab.locator('.dct-review-sheet')
        review.wait_for(state="visible")
        overall = review.locator('[data-review-group="overall"]')
        if (review.locator(".dct-review-rating-row").count() != 5 or
            overall.get_attribute("data-value") != "4.5" or overall.locator("button.selected").count() != 9 or
            review.locator("#dct-review-rewatch").input_value() != "maybe"):
            raise RuntimeError("Synthetic review did not render its rating and options")
        if not overall.evaluate("""row => {
            const bounds = row.getBoundingClientRect();
            return [...row.querySelectorAll('button')].every(button => {
                const cell = button.getBoundingClientRect(), mark = button.firstElementChild.getBoundingClientRect();
                return cell.width > 8 && cell.left >= bounds.left - 1 && cell.right <= bounds.right + 1 &&
                    mark.right > cell.left && mark.left < cell.right;
            });
        }"""):
            raise RuntimeError("Review star glyphs are outside their controls")
        (args.directory / "web-personal-review.png").write_bytes(tab.screenshot(animations="disabled"))
        review.locator("#dct-review-rewatch").evaluate("node => node.scrollIntoView({block: 'end'})")
        (args.directory / "web-personal-review-options.png").write_bytes(tab.screenshot(animations="disabled"))
        print("Rendered synthetic personal review ratings and options at 320 x 640")
        tab = context.new_page()
        tab.set_content(page + """
            const main = document.getElementById('main');
            let dctReviewFilter='all',dctReviewSort='recent',dctReviewQuery='';
            document.body.dataset.edView='reviews';
            document.body.classList.remove('dct-home-view');
            document.querySelector('[data-ed-tab="home"]').removeAttribute('aria-current');
            document.getElementById('ed-nav-pill').style.opacity='0';
            movies = [
                {id:501,title:'Synthetic Matinee',date:'2025-11-14',cin:'Synthetic Auditorium',g:'Action',fmt:'IMAX',
                 rating:3.5,review:{overall:4.5,text:'A synthetic review'}},
                {id:502,title:'Synthetic Evening',date:'2026-12-12',cin:'Synthetic Auditorium',g:'Action',fmt:'IMAX',rating:4.5},
                {id:503,title:'Synthetic Imported Film',date:'2025-11-14',releaseEntry:true,rating:3.5},
                {id:504,title:'Synthetic Unrated Film',date:'2026-12-12'}
            ];
            function renderJournal(){
                main.innerHTML=dctReviewsPage();
                const icons={movie_edit:'✦',auto_awesome:'✦',lock:'•',star:'★',star_half:'◐',star_border:'☆',
                             edit_note:'✎',account_balance_wallet:'▣',settings:'⚙',expand_more:'⌄'};
                document.getElementById('month-label').textContent='December 2026';
                document.querySelectorAll('#main .material-symbols-outlined, #ed-header .material-symbols-outlined')
                    .forEach(e=>e.textContent=icons[e.textContent.trim()]||e.textContent);
            }
            renderJournal();
            </script></body></html>""")
        tab.evaluate("document.fonts.ready")
        if (tab.locator(".dct-review-hero-stats strong").all_text_contents() != ['1', '4.0', '2'] or
            tab.locator(".dct-review-card").count() != 2):
            raise RuntimeError("Synthetic film journal totals did not render")
        (args.directory / "web-review-library.png").write_bytes(tab.screenshot(animations="disabled"))
        tab.evaluate("dctReviewFilter='reviewed'; dctReviewSort='highest'; renderJournal()")
        card = tab.locator(".dct-review-card")
        if card.count() != 1 or card.get_attribute("data-review-card") != "501":
            raise RuntimeError("Synthetic Reviewed filter did not render the expected film")
        card.evaluate("node => node.scrollIntoView({block: 'center'})")
        (args.directory / "web-review-library-reviewed.png").write_bytes(tab.screenshot(animations="disabled"))
        print("Rendered synthetic review library and reviewed filter at 320 x 640")
        tab = context.new_page()
        tab.set_content(page + """
            const main=document.getElementById('main');
            let dctBudgetScope='month',budgetYear='2026',uid='synthetic';
            const syntheticSpendingGoal=key=>key==='dct_spending_goal_v2_synthetic_m_2026-12' ? 200 : 0;
            document.body.dataset.edView='budget';
            document.body.classList.remove('dct-home-view');
            document.querySelector('[data-ed-tab="home"]').removeAttribute('aria-current');
            document.getElementById('ed-nav-pill').style.opacity='0';
            movies=[
                {id:501,title:'Synthetic December Ticket',date:'2026-12-14',cin:'Synthetic Auditorium',fmt:'IMAX',price:135.5,disc:64.5},
                {id:502,title:'Synthetic November Ticket',date:'2026-11-12',cin:'Synthetic Auditorium',fmt:'IMAX',price:90,disc:10},
                {id:503,title:'Synthetic Earlier Ticket',date:'2025-12-02',cin:'Synthetic Auditorium',fmt:'IMAX',price:50,disc:0},
                {id:504,title:'Imported release',date:'2026-12-14',price:5000,disc:0,releaseEntry:true}
            ];
            function renderSpending(){
                main.innerHTML=dctBudgetPage();
                const icons={account_balance_wallet:'▣',settings:'⚙',expand_more:'⌄',receipt_long:'▤',savings:'₹',
                    confirmation_number:'▣',percent:'%',track_changes:'◉',bar_chart:'▥',theaters:'▣',history:'◷',movie:'▣',auto_awesome:'✦'};
                document.getElementById('month-label').textContent='December 2026';
                document.querySelectorAll('#main .material-symbols-outlined, #ed-header .material-symbols-outlined')
                    .forEach(e=>e.textContent=icons[e.textContent.trim()]||e.textContent);
            }
            renderSpending();
            </script></body></html>""")
        tab.evaluate("document.fonts.ready")
        for mode, total, count in (("month", "₹135.5", 1), ("year", "₹225.5", 2)):
            tab.evaluate("(mode) => {dctBudgetScope=mode; renderSpending()}", mode)
            if (tab.locator(".dct-spend-hero > strong").text_content() != total or
                tab.locator("#dct-spend-history .dct-spend-ticket").count() != count):
                raise RuntimeError(f"Synthetic Spending Tracker totals did not render for {mode}")
            (args.directory / f"web-spending-{mode}.png").write_bytes(tab.screenshot(animations="disabled"))
        tab.evaluate("dctBudgetScope='month'; renderSpending()")
        goal = tab.locator(".dct-spend-goal")
        goal.evaluate("node => node.scrollIntoView({block: 'center'})")
        if (goal.locator(".dct-spend-progress span").text_content() != "68% used" or
            goal.locator(".dct-spend-progress b").text_content() != "₹64.5 left"):
            raise RuntimeError("Synthetic Spending Tracker limit did not render")
        (args.directory / "web-spending-limit.png").write_bytes(tab.screenshot(animations="disabled"))
        print("Rendered synthetic spending tracker and local limit at 320 x 640")
        tab = context.new_page()
        tab.set_content(page + """
            const main = document.getElementById('main');
            document.body.dataset.edView = 'memories';
            document.body.classList.remove('dct-home-view');
            document.querySelector('[data-ed-tab="home"]').removeAttribute('aria-current');
            document.getElementById('ed-nav-pill').style.opacity='0';
            // Use the compact comparison shell around the original scrapbook layout.
            document.querySelectorAll('#ed-header .month-control, #ed-header-wallet, #ed-header-title')
                .forEach(node => node.style.setProperty('display','none','important'));
            const first = {id:601,title:'Synthetic November Screening',date:'2026-11-10',cin:'Synthetic Cinema',
                memories:[{id:'memory-a',title:'The first applause',story:'The audience applauded together.',
                    highlight:'The last scene',mood:'Magical',createdAt:'2026-11-11T10:00:00Z'}]};
            movies = [first,
                {id:602,title:'Synthetic December Screening',date:'2026-12-15',cin:'Synthetic Cinema',
                    memories:[null,{}, {id:'memory-b',title:'A night with friends',story:'We stayed to watch the credits.',
                        highlight:'The lobby after the film',mood:'Fun',createdAt:'2026-12-16T10:00:00Z'}]},
                {...first,id:603,title:'Imported screening',releaseEntry:true}
            ];
            function renderMemories(){
                main.innerHTML = dctMemoriesPage();
                const glyphs={photo_library:'▣',auto_awesome:'✦',movie:'▣',more_horiz:'⋯',add:'+',settings:'⚙'};
                document.querySelectorAll('#main .material-symbols-outlined, #ed-header .material-symbols-outlined')
                    .forEach(e=>e.textContent=glyphs[e.textContent.trim()]||e.textContent);
            }
            renderMemories();
            </script></body></html>""")
        tab.evaluate("document.fonts.ready")
        styled = tab.evaluate("""() => {
            const hero = document.querySelector('.dct-memory-hero');
            const stats = document.querySelector('.dct-memory-stats');
            const tiles = Array.from(stats.children, tile => tile.getBoundingClientRect());
            const row = document.querySelector('.dct-memory-featured-row');
            return hero.clientWidth > 250 && getComputedStyle(hero).borderRadius === '27px' &&
                getComputedStyle(stats).display === 'grid' && tiles.length === 3 &&
                tiles.every(tile => tile.y === tiles[0].y) && getComputedStyle(row).display === 'flex';
        }""")
        if not styled:
            raise RuntimeError("Website Memories styles did not produce the expected mobile layout")
        if (tab.locator(".dct-memory-stat b").all_text_contents() != ["2", "2", "2"] or
            tab.locator(".dct-memory-featured h3").text_content() != "A night with friends" or
            tab.locator(".dct-memory-card").count() != 2):
            raise RuntimeError("Synthetic memories journal did not render")
        (args.directory / "web-memories-journal.png").write_bytes(tab.screenshot(animations="disabled"))
        tab.evaluate("dctMemoryMood='Magical'; renderMemories()")
        entries = tab.locator(".dct-memory-card")
        if entries.count() != 1 or entries.locator("h3").text_content() != "The first applause":
            raise RuntimeError("Synthetic memory mood filter did not render")
        entries.evaluate("node => node.scrollIntoView({block: 'center'})")
        (args.directory / "web-memories-filtered.png").write_bytes(tab.screenshot(animations="disabled"))
        tab.evaluate("dctMemoryEditor('601', 'memory-a')")
        editor = tab.locator('.dct-memory-sheet')
        if (editor.get_attribute('aria-label') != "Edit cinema memory" or
            editor.locator('#dct-memory-title').input_value() != "The first applause" or
            editor.locator('#dct-memory-story').input_value() != "The audience applauded together."):
            raise RuntimeError("Synthetic memory editor did not render the existing entry")
        (args.directory / "web-memories-editor.png").write_bytes(tab.screenshot(animations="disabled"))
        print("Rendered synthetic cinema memories, Magical filter and memory editor")
        auth_tab = context.new_page()
        capture_auth(auth_tab, page, args.directory, raw, read_pinned_source("liquid-accounts.css"))
        auth_tab.close()
        browser.close()


if __name__ == "__main__":
    main()
