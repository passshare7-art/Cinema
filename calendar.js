/* DCT Cinema — India theatrical release calendar */
var dctCalendarItems = [];
var dctCalendarMonth = new Date(new Date().getFullYear(), new Date().getMonth(), 1);
var dctCalendarSelected = typeof today === "function" ? today() : new Date().toISOString().slice(0, 10);
var dctCalendarLoading = false;
var dctCalendarLoaded = false;
var dctCalendarError = "";
var dctCalendarLastSync = "";
var dctCalendarFilter = "all";
var dctCalendarHasMore = false;
var dctCalendarNextPage = null;
var dctCalendarCachePrefix = "dct_india_bollywood_all_south_buzz_v4";

function dctCalendarISO(date) {
  return date.getFullYear() + "-" + String(date.getMonth() + 1).padStart(2, "0") + "-" + String(date.getDate()).padStart(2, "0");
}
function dctCalendarLanguage(code) {
  var map = {
    hi: "Hindi", te: "Telugu", ta: "Tamil", ml: "Malayalam", kn: "Kannada",
    bn: "Bengali", mr: "Marathi", pa: "Punjabi", gu: "Gujarati", en: "English",
    ur: "Urdu", or: "Odia", as: "Assamese", ks: "Kashmiri", kok: "Konkani",
    san: "Sanskrit", ja: "Japanese", ko: "Korean", zh: "Chinese", es: "Spanish",
    fr: "French", de: "German", it: "Italian", ru: "Russian", th: "Thai"
  };
  return map[code] || (code ? code.toUpperCase() : "Language not listed");
}
function dctCalendarIndustry(code) {
  var map = {
    hi: "Bollywood", te: "Tollywood", ta: "Tamil cinema", ml: "Malayalam cinema",
    kn: "Kannada cinema", bn: "Bengali cinema", mr: "Marathi cinema",
    pa: "Punjabi cinema", gu: "Gujarati cinema", en: "English-language"
  };
  return map[code] || "Indian theatrical release";
}
function dctCalendarIsHighAnticipation(movie) {
  // Release records are sourced only from the India theatrical TMDB endpoint.
  // Keep past dates in the current month so a release on (for example) Dec 4
  // remains visible even when the user watches it on Dec 7.
  if (!movie || movie.adult || !/^\d{4}-\d{2}-\d{2}$/.test(movie.release_date || "")) return false;
  var date = new Date(movie.release_date + "T00:00:00");
  if (isNaN(date.getTime())) return false;

  var title = String((movie.title || "") + " " + (movie.original_title || "")).toLowerCase();
  var eventFranchises = [
    "avengers", "spider-man", "spiderman", "batman", "superman", "wonder woman",
    "justice league", "dune", "avatar", "star wars", "mission impossible",
    "jurassic", "fast & furious", "fast and furious", "john wick", "deadpool",
    "fantastic four", "supergirl", "toy story", "frozen", "incredibles",
    "moana", "shrek", "puss in boots", "minions", "despicable me",
    "jumanji", "sonic", "godzilla", "king kong", "planet of the apes",
    "conjuring", "insidious", "now you see me", "knives out",
    "pushpa", "bahubali", "baahubali", "kgf", "lokah", "lokesh",
    "salaar", "kalki", "war", "pathaan", "tiger", "dhoom", "drishyam",
    "stree", "dhurandhar", "ramayana", "mahabharat"
  ];
  if (eventFranchises.some(function (term) { return title.indexOf(term) !== -1; })) return true;

  var popularity = Number(movie.popularity || 0);
  var votes = Number(movie.vote_count || 0);
  var lang = String(movie.original_language || "").toLowerCase();
  if (lang === "hi") return true;
  var southLanguages = ["te", "ta", "ml", "kn"];
  if (southLanguages.indexOf(lang) !== -1) return popularity >= 8 || votes >= 50;
  var otherIndianLanguages = ["bn", "mr", "pa", "gu"];
  if (otherIndianLanguages.indexOf(lang) !== -1) return popularity >= 10 || votes >= 65;
  if (lang === "en") return popularity >= 20 || votes >= 120;
  return popularity >= 14 || votes >= 80;
}
function dctCalendarCacheKey() {
  return dctCalendarCachePrefix + "_" + (typeof uid !== "undefined" && uid ? uid : "account");
}
function dctCalendarFilteredItems() {
  if (dctCalendarFilter === "all") return dctCalendarItems;
  return dctCalendarItems.filter(function (m) { return m.original_language === dctCalendarFilter; });
}
function dctCalendarWatched(date) {
  // Upcoming release placeholders are stored with releaseEntry=true; they are not watched diary entries.
  return (typeof movies !== "undefined" ? movies : []).filter(function (m) {
    return !m.releaseEntry && m.date === date;
  });
}
function dctCalendarPoster(path) {
  if (!path) return "";
  if (/^https?:\/\//i.test(path)) return path;
  return "https://image.tmdb.org/t/p/w185" + path;
}
function dctCalendarFormatDate(date) {
  var d = new Date(date + "T12:00:00");
  return d.toLocaleDateString("en-IN", { weekday: "long", day: "numeric", month: "long", year: "numeric" });
}
function dctCalendarPage() {
  var year = dctCalendarMonth.getFullYear();
  var month = dctCalendarMonth.getMonth();
  var monthName = dctCalendarMonth.toLocaleDateString("en-IN", { month: "long", year: "numeric" });
  var firstOffset = (new Date(year, month, 1).getDay() + 6) % 7;
  var daysInMonth = new Date(year, month + 1, 0).getDate();
  var items = dctCalendarFilteredItems();
  var byDate = {};
  items.forEach(function (m) {
    if (!byDate[m.release_date]) byDate[m.release_date] = [];
    byDate[m.release_date].push(m);
  });
  var cells = "";
  for (var i = 0; i < firstOffset; i++) cells += '<div class="cal-day-empty"></div>';
  for (var day = 1; day <= daysInMonth; day++) {
    var date = year + "-" + String(month + 1).padStart(2, "0") + "-" + String(day).padStart(2, "0");
    var releaseCount = (byDate[date] || []).length;
    var watchedCount = dctCalendarWatched(date).length;
    var classes = "cal-day";
    if (date === dctCalendarSelected) classes += " is-selected";
    if (releaseCount) classes += " has-release";
    if (watchedCount) classes += " has-watched";
    var marker = (releaseCount ? '<span class="cal-day-count">' + releaseCount + '</span>' : '') +
      (watchedCount ? '<span class="cal-day-watched" aria-label="' + watchedCount + ' watched">●</span>' : '');
    cells += '<button type="button" class="' + classes + '" data-cal-date="' + date + '" aria-label="' + date + ', ' + releaseCount + ' releases, ' + watchedCount + ' watched">' +
      '<span class="cal-day-number">' + day + '</span><span class="cal-day-markers">' + marker + '</span></button>';
  }
  while ((firstOffset + daysInMonth) % 7 !== 0) {
    cells += '<div class="cal-day-empty"></div>';
    firstOffset++;
  }

  var selectedReleases = (byDate[dctCalendarSelected] || []).slice().sort(function (a, b) {
    return a.title.localeCompare(b.title);
  });
  var watched = dctCalendarWatched(dctCalendarSelected);
  var languageOptions = [
    ["all", "All languages"], ["hi", "Hindi · Bollywood"], ["te", "Telugu · Tollywood"],
    ["ta", "Tamil"], ["ml", "Malayalam"], ["kn", "Kannada"], ["en", "English"],
    ["bn", "Bengali"], ["mr", "Marathi"], ["pa", "Punjabi"], ["gu", "Gujarati"]
  ];
  var options = languageOptions.map(function (o) {
    return '<option value="' + o[0] + '"' + (dctCalendarFilter === o[0] ? " selected" : "") + '>' + o[1] + '</option>';
  }).join("");
  var releaseRows = selectedReleases.map(function (m) {
    var idx = dctCalendarItems.indexOf(m);
    var poster = dctCalendarPoster(m.poster_path);
    return '<button type="button" class="cal-release" data-cal-movie="' + idx + '">' +
      (poster ? '<span class="cal-poster-wrap" style="--poster-art:url(&quot;' + esc(poster) + '&quot;)"><img class="cal-poster" src="' + poster + '" alt="" loading="lazy"></span>' : '<span class="cal-poster cal-poster-empty">🎬</span>') +
      '<span class="cal-release-copy"><strong>' + esc(m.title) + '</strong><span>' + esc(dctCalendarLanguage(m.original_language)) +
      ' · ' + esc(dctCalendarIndustry(m.original_language)) + '</span><small>India theatrical release · ' + esc(m.release_date) + '</small></span>' +
      '<span class="cal-release-arrow" aria-hidden="true">›</span></button>';
  }).join("");
  var watchedRows = watched.map(function (m, index) {
    var poster = dctCalendarPoster(m.img || m.poster || "");
    return '<button type="button" class="cal-release cal-watched" data-cal-watched="' + index + '">' +
      (poster ? '<span class="cal-poster-wrap" style="--poster-art:url(&quot;' + esc(poster) + '&quot;)"><img class="cal-poster" src="' + poster + '" alt="" loading="lazy"></span>' : '<span class="cal-poster cal-poster-empty">🎟️</span>') +
      '<span class="cal-release-copy"><strong>' + esc(m.title || "Watched movie") + '</strong><span>' +
      esc([m.cin, m.fmt].filter(Boolean).join(" · ") || "Your movie diary") +
      '</span><small>Watched · ' + esc(m.date || dctCalendarSelected) + '</small></span><span class="cal-release-arrow" aria-hidden="true">›</span></button>';
  }).join("");

  var todayDate = today();
  var upcoming = items.filter(function (m) { return m.release_date && m.release_date >= todayDate; })
    .sort(function (a, b) { return a.release_date.localeCompare(b.release_date); });
  var nextDate = upcoming.length ? upcoming[0].release_date : "";
  var nextGroup = nextDate ? upcoming.filter(function (m) { return m.release_date === nextDate; }) : [];
  var daysLeft = nextDate ? Math.max(0, Math.round((new Date(nextDate + "T00:00:00") - new Date(todayDate + "T00:00:00")) / 86400000)) : null;
  var nextDateLabel = nextDate ? new Date(nextDate + "T00:00:00").toLocaleDateString("en-IN", { weekday:"short", day:"numeric", month:"long", year:"numeric" }) : "No upcoming releases found";
  var syncText = dctCalendarLastSync
    ? "Updated " + new Date(dctCalendarLastSync).toLocaleString("en-IN", { day: "numeric", month: "short", hour: "numeric", minute: "2-digit" })
    : "Not synced yet";
  var error = dctCalendarError ? '<div class="cal-error">' + esc(dctCalendarError) + '</div>' : "";
  var loading = dctCalendarLoading ? '<div class="cal-loading"><span class="cal-spinner"></span>Finding Bollywood releases and high-buzz South/global films…</div>' : "";
  var empty = !dctCalendarLoading && !selectedReleases.length && !watched.length
    ? '<div class="cal-empty-state"><span>🎬</span><strong>No entries on this date</strong><small>Bollywood releases and qualifying high-buzz South/global films will appear here.</small></div>' : "";
  var more = dctCalendarHasMore
    ? '<button type="button" class="cal-load-more" data-cal-more ' + (dctCalendarLoading ? "disabled" : "") + '>Load more releases</button>' : "";
  var rangeNote = dctCalendarHasMore
    ? '<small class="cal-coverage">All Hindi-language theatrical releases are included; South Indian and international titles are filtered for anticipation.</small>'
    : '<small class="cal-coverage">Release dates are India theatrical dates, not confirmed local showtimes. Check your cinema for screenings.</small>';

  return '<section class="cinema-calendar">' +
    '<header class="cal-heading"><div class="cal-heading-title"><h1>Calendar</h1><span class="cal-sync">' + esc(syncText) + '</span></div>' +
    '<div class="cal-heading-actions"><select class="cal-language" data-cal-language aria-label="Filter releases by language">' + options + '</select>' +
    '<button type="button" class="cal-refresh" data-cal-refresh aria-label="Refresh releases" title="Refresh releases">↻</button></div></header>' +
    '<section class="cal-next-card" aria-label="Next release day"><div class="cal-next-copy"><span class="cal-eyebrow">NEXT RELEASE DAY</span><strong>' + esc(nextDateLabel) + '</strong>' +
    '<span>' + (nextDate ? nextGroup.length + (nextGroup.length === 1 ? " film" : " films") + " releasing" : "Try refreshing to check for updates") + '</span></div>' +
    '<div class="cal-days-left"><strong>' + (daysLeft === null ? "—" : daysLeft) + '</strong><span>' + (daysLeft === null ? "days" : daysLeft === 0 ? "TODAY" : daysLeft === 1 ? "DAY LEFT" : "DAYS LEFT") + '</span></div></section>' +
    '<div class="cal-panel"><div class="cal-monthbar"><button type="button" data-cal-prev aria-label="Previous month">‹</button><strong>' + esc(monthName) + '</strong>' +
    '<button type="button" data-cal-next aria-label="Next month">›</button><button type="button" class="cal-today" data-cal-today>Today</button></div>' +
    '<div class="cal-weekdays"><span>Mon</span><span>Tue</span><span>Wed</span><span>Thu</span><span>Fri</span><span>Sat</span><span>Sun</span></div>' +
    '<div class="cal-grid">' + cells + '</div>' +
    '<div class="cal-legend"><span><i class="cal-legend-release"></i> Release count</span><span><i class="cal-legend-watched"></i> Watched</span></div></div>' +
    '<div class="cal-list-head"><div><span class="cal-eyebrow">SELECTED DATE</span><h2>' + esc(dctCalendarFormatDate(dctCalendarSelected)) + '</h2></div>' +
    '<button type="button" class="cal-info-button" data-cal-info aria-expanded="false" aria-label="Calendar rules and information">i</button></div>' +
    '<div class="cal-info-panel" data-cal-info-panel hidden><strong>Calendar rules</strong><p>Every Hindi/Bollywood theatrical release is included. South Indian and international films must meet anticipation thresholds or qualify as major franchises. This intentionally hides routine low-buzz releases.</p><p>Calendar checks for new TMDB release records when opened and caches results for up to 24 hours. Background push notifications require a separate notification setup.</p></div>' +
    error + loading +
    (selectedReleases.length ? '<div class="cal-section-title">India theatrical releases <span>' + selectedReleases.length + '</span></div><div class="cal-release-list">' + releaseRows + '</div>' : "") +
    (watched.length ? '<div class="cal-section-title">Your cinema diary <span>' + watched.length + '</span></div><div class="cal-release-list">' + watchedRows + '</div>' : "") +
    empty + more + rangeNote +
    '</section>';
}
function bindCinemaCalendar() {
  var root = document.getElementById("main");
  if (!root || view !== "calendar") return;
  var prev = root.querySelector("[data-cal-prev]");
  var next = root.querySelector("[data-cal-next]");
  var todayButton = root.querySelector("[data-cal-today]");
  var refresh = root.querySelector("[data-cal-refresh]");
  var language = root.querySelector("[data-cal-language]");
  var more = root.querySelector("[data-cal-more]");
  var infoButton = root.querySelector("[data-cal-info]");
  var infoPanel = root.querySelector("[data-cal-info-panel]");
  if (infoButton && infoPanel) infoButton.onclick = function () {
    var opening = infoPanel.hidden;
    infoPanel.hidden = !opening;
    infoButton.setAttribute("aria-expanded", opening ? "true" : "false");
  };
  if (prev) prev.onclick = function () {
    dctCalendarMonth = new Date(dctCalendarMonth.getFullYear(), dctCalendarMonth.getMonth() - 1, 1);
    dctCalendarSelected = dctCalendarISO(dctCalendarMonth);
    render();
  };
  if (next) next.onclick = function () {
    dctCalendarMonth = new Date(dctCalendarMonth.getFullYear(), dctCalendarMonth.getMonth() + 1, 1);
    dctCalendarSelected = dctCalendarISO(dctCalendarMonth);
    render();
  };
  if (todayButton) todayButton.onclick = function () {
    dctCalendarMonth = new Date(new Date().getFullYear(), new Date().getMonth(), 1);
    dctCalendarSelected = today();
    render();
  };
  if (refresh) refresh.onclick = function () { loadDctCalendar(true); };
  if (language) language.onchange = function () { dctCalendarFilter = language.value; render(); };
  if (more) more.onclick = function () {
    if (dctCalendarNextPage) loadDctCalendar(true, dctCalendarNextPage);
  };
  root.querySelectorAll("[data-cal-date]").forEach(function (button) {
    button.onclick = function () { dctCalendarSelected = button.dataset.calDate; render(); };
  });
  root.querySelectorAll("[data-cal-movie]").forEach(function (button) {
    button.onclick = function () {
      var movie = dctCalendarItems[Number(button.dataset.calMovie)];
      if (movie) showDctCalendarMovie(movie);
    };
  });
  root.querySelectorAll("[data-cal-watched]").forEach(function (button) {
    button.onclick = function () {
      var watchedMovies = dctCalendarWatched(dctCalendarSelected);
      var movie = watchedMovies[Number(button.dataset.calWatched)];
      if (movie && typeof showMovieDetails === "function") showMovieDetails(movie);
    };
  });
}

function showDctCalendarMovie(movie) {
  var old = document.getElementById("dct-calendar-detail");
  if (old) old.remove();
  var overlay = document.createElement("div");
  overlay.id = "dct-calendar-detail";
  overlay.className = "cal-detail-overlay";
  var panel = document.createElement("div");
  panel.className = "cal-detail-panel";
  var close = document.createElement("button");
  close.type = "button";
  close.className = "cal-detail-close";
  close.textContent = "×";
  close.setAttribute("aria-label", "Close movie details");
  var poster = document.createElement("img");
  poster.className = "cal-detail-poster";
  poster.alt = "";
  if (movie.poster_path) poster.src = dctCalendarPoster(movie.poster_path);
  var title = document.createElement("h2");
  title.textContent = movie.title || movie.original_title || "Untitled";
  var meta = document.createElement("p");
  meta.textContent = dctCalendarFormatDate(movie.release_date) + " · India theatrical release";
  var language = document.createElement("p");
  language.textContent = dctCalendarLanguage(movie.original_language) + " · " + dctCalendarIndustry(movie.original_language);
  var overview = document.createElement("p");
  overview.textContent = movie.overview || "No synopsis is available yet.";
  var source = document.createElement("small");
  source.textContent = "Release information provided by TMDB.";
  function closeDetail() { overlay.remove(); document.removeEventListener("keydown", onKey); }
  function onKey(e) { if (e.key === "Escape") closeDetail(); }
  close.onclick = closeDetail;
  overlay.onclick = function (e) { if (e.target === overlay) closeDetail(); };
  document.addEventListener("keydown", onKey);
  panel.append(close, poster, title, meta, language, overview, source);
  overlay.append(panel);
  document.body.append(overlay);
}

function loadDctCalendar(force, startPage) {
  if (dctCalendarLoading) return;
  var cacheKey = dctCalendarCacheKey();
  if (!startPage && !force) {
    try {
      var cached = JSON.parse(localStorage.getItem(cacheKey) || "null");
      if (cached && cached.saved_at && Date.now() - cached.saved_at < 24 * 60 * 60 * 1000 && Array.isArray(cached.results)) {
        dctCalendarItems = cached.results;
        dctCalendarLastSync = cached.fetched_at || new Date(cached.saved_at).toISOString();
        dctCalendarHasMore = !!cached.has_more;
        dctCalendarNextPage = cached.next_page || null;
        dctCalendarLoaded = true;
        if (view === "calendar") render();
        return;
      }
    } catch (_) {}
  }

  dctCalendarLoading = true;
  dctCalendarError = "";
  if (view === "calendar") render();

  // Include the whole current month, not just today onward, so earlier theatrical releases in this month remain visible.
  var now = new Date();
  var fromDate = new Date(now.getFullYear(), now.getMonth(), 1);
  var from = dctCalendarISO(fromDate);
  // Keep the requested span within the Edge Function's 370-day limit.
  var end = new Date(fromDate);
  end.setDate(end.getDate() + 365);
  var to = dctCalendarISO(end);
  sbInit().then(function (client) {
    return client.auth.getSession().then(function (sessionResult) {
      var session = sessionResult && sessionResult.data ? sessionResult.data.session : null;
      if (!session) throw new Error("Sign in to your DCT Cinema account to load India theatrical releases.");
      return client.functions.invoke("tmdb-calendar", {
        body: { from: from, to: to, pages: 5, start_page: startPage || 1 }
      });
    });
  }).then(function (response) {
    if (response.error) throw response.error;
    var data = response.data || {};
    if (data.error) throw new Error(data.error);
    var incoming = (Array.isArray(data.results) ? data.results : []).filter(dctCalendarIsHighAnticipation);
    if (startPage) {
      var merged = new Map();
      dctCalendarItems.forEach(function (m) { merged.set(m.id, m); });
      incoming.forEach(function (m) { merged.set(m.id, m); });
      dctCalendarItems = Array.from(merged.values()).sort(function (a, b) {
        return a.release_date.localeCompare(b.release_date) || a.title.localeCompare(b.title);
      });
    } else {
      dctCalendarItems = incoming;
    }
    dctCalendarLastSync = data.fetched_at || new Date().toISOString();
    dctCalendarHasMore = !!data.has_more;
    dctCalendarNextPage = data.next_page || null;
    dctCalendarLoaded = true;
    dctCalendarError = "";
    try {
      localStorage.setItem(cacheKey, JSON.stringify({
        saved_at: Date.now(),
        fetched_at: dctCalendarLastSync,
        results: dctCalendarItems,
        has_more: dctCalendarHasMore,
        next_page: dctCalendarNextPage
      }));
    } catch (_) {}
  }).catch(function (error) {
    dctCalendarError = error && error.message ? error.message : "Could not load India theatrical releases.";
    dctCalendarLoaded = true;
  }).finally(function () {
    dctCalendarLoading = false;
    if (view === "calendar") render();
  });
}
