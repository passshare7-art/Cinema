/* DCT Cinema — individual India theatrical release alerts */
(function () {
  "use strict";
  var ALERTS_PREFIX = "dct_movie_release_alerts_v1_";
  var SETTINGS_PREFIX = "dct_movie_release_alert_settings_v1_";
  var originalCalendarPage = window.dctCalendarPage;
  var originalBindCalendar = window.bindCinemaCalendar;

  function accountKey() {
    return (typeof uid !== "undefined" && uid) ? String(uid) : "local";
  }
  function alertsKey() { return ALERTS_PREFIX + accountKey(); }
  function settingsKey() { return SETTINGS_PREFIX + accountKey(); }
  function readAlerts() {
    try { return JSON.parse(localStorage.getItem(alertsKey()) || "{}") || {}; }
    catch (_) { return {}; }
  }
  function writeAlerts(value) {
    try { localStorage.setItem(alertsKey(), JSON.stringify(value)); } catch (_) {}
  }
  function readSettings() {
    var value = {};
    try { value = JSON.parse(localStorage.getItem(settingsKey()) || "{}") || {}; } catch (_) {}
    return { hour: Number.isInteger(value.hour) ? Math.max(0, Math.min(23, value.hour)) : 9,
      minute: Number.isInteger(value.minute) ? Math.max(0, Math.min(59, value.minute)) : 0 };
  }
  function writeSettings(value) {
    try { localStorage.setItem(settingsKey(), JSON.stringify(value)); } catch (_) {}
  }
  function movieKey(movie) { return accountKey() + ":" + String(movie.id); }
  function html(value) {
    return String(value == null ? "" : value).replace(/[&<>"']/g, function (c) {
      return ({ "&":"&amp;", "<":"&lt;", ">":"&gt;", '"':"&quot;", "'":"&#39;" })[c];
    });
  }
  function dateLabel(date) {
    if (!date) return "Release date unavailable";
    var d = new Date(date + "T12:00:00");
    return isNaN(d.getTime()) ? date : d.toLocaleDateString("en-IN", { day:"numeric", month:"long", year:"numeric" });
  }
  function enabledCount() {
    return Object.keys(readAlerts()).filter(function (key) { return readAlerts()[key] && readAlerts()[key].enabled; }).length;
  }
  function nativeAvailable() {
    return !!(window.DCTAlerts && typeof window.DCTAlerts.scheduleAlert === "function");
  }
  function notify(message, bad) {
    if (typeof toast === "function") toast(message, bad ? 1 : 0);
  }
  function nativeSchedule(key, item) {
    if (!nativeAvailable()) return "unsupported";
    var settings = readSettings();
    var payload = {
      key: key, movieId: String(item.id), title: item.title || item.original_title || "Movie",
      releaseDate: item.release_date, poster: item.poster_path || "",
      hour: settings.hour, minute: settings.minute
    };
    try { return String(window.DCTAlerts.scheduleAlert(JSON.stringify(payload)) || "unknown"); }
    catch (_) { return "error"; }
  }
  function nativeCancel(key) {
    if (!nativeAvailable()) return;
    try { window.DCTAlerts.cancelAlert(String(key)); } catch (_) {}
  }
  function toggleMovieAlert(movie) {
    if (!nativeAvailable()) {
      notify("Background reminders require the latest DCT Cinema Android app.", true);
      return;
    }
    if (!movie || !movie.id || !movie.release_date || movie.release_date < today()) {
      notify("A verified future theatrical release date is required.", true);
      return;
    }
    var key = movieKey(movie);
    var alerts = readAlerts();
    if (alerts[key] && alerts[key].enabled) {
      delete alerts[key];
      writeAlerts(alerts);
      nativeCancel(key);
      notify("Movie alert turned off.");
      render();
      return;
    }
    alerts[key] = {
      enabled: true, id: String(movie.id), title: movie.title || movie.original_title || "Movie",
      release_date: movie.release_date, poster_path: movie.poster_path || ""
    };
    writeAlerts(alerts);
    var result = nativeSchedule(key, movie);
    if (result === "scheduled" || result === "permission_requested") {
      notify(result === "permission_requested" ? "Allow notifications to finish setting up this alert." : "Reminder enabled · one day before release.");
    } else {
      delete alerts[key];
      writeAlerts(alerts);
      notify(result === "past" ? "The reminder time has already passed." : "Could not schedule this alert on this device.", true);
    }
    render();
  }
  function settingsPanel() {
    var alerts = readAlerts();
    var active = Object.keys(alerts).filter(function (key) { return alerts[key] && alerts[key].enabled; })
      .map(function (key) { return { key:key, item:alerts[key] }; })
      .sort(function (a,b) { return String(a.item.release_date).localeCompare(String(b.item.release_date)); });
    var time = readSettings();
    var value = String(time.hour).padStart(2,"0") + ":" + String(time.minute).padStart(2,"0");
    var rows = active.length ? active.map(function (entry) {
      return '<div class="cal-alert-manage-row"><div class="cal-alert-manage-copy"><strong>' + html(entry.item.title) +
        '</strong><small>' + html(dateLabel(entry.item.release_date)) + '</small></div><button type="button" class="cal-alert-off" data-cal-alert-remove="' +
        html(entry.key) + '" aria-label="Turn off alert for ' + html(entry.item.title) + '">On · Turn off</button></div>';
    }).join("") : '<p class="cal-alert-empty">No movie alerts enabled yet. Tap the small bell on a release card to add one.</p>';
    return '<section class="cal-alert-settings" data-cal-alert-panel hidden>' +
      '<div class="cal-alert-settings-head"><div><strong>My movie alerts</strong><small>One day before each selected theatrical release</small></div>' +
      '<button type="button" class="cal-alert-close" data-cal-alert-close aria-label="Close alerts">×</button></div>' +
      '<label class="cal-alert-time-label" for="cal-alert-time">Notification time</label>' +
      '<input id="cal-alert-time" class="cal-alert-time" type="time" value="' + value + '">' +
      '<div class="cal-alert-manage-list">' + rows + '</div>' +
      '<p class="cal-alert-footnote">IST · Background delivery requires the latest Android app. Only selected movies are scheduled.</p></section>';
  }

  if (typeof originalCalendarPage === "function") {
    window.dctCalendarPage = function () {
      var markup = originalCalendarPage();
      var alerts = readAlerts();
      markup = markup.replace(/<button type="button" class="cal-release" data-cal-movie="(\d+)">([\s\S]*?)<span class="cal-release-arrow" aria-hidden="true">›<\/span><\/button>/g,
        function (_match, index, body) {
          var movie = window.dctCalendarItems[Number(index)];
          if (!movie) return _match;
          var key = movieKey(movie);
          var on = !!(alerts[key] && alerts[key].enabled);
          return '<div class="cal-release" role="button" tabindex="0" data-cal-movie="' + index + '">' + body +
            '<button type="button" class="cal-alert-toggle' + (on ? ' is-on' : '') + '" data-cal-alert="' + html(key) +
            '" aria-pressed="' + (on ? 'true' : 'false') + '" aria-label="' + (on ? 'Turn off' : 'Set') +
            ' reminder for ' + html(movie.title) + '" title="' + (on ? 'Reminder on' : 'Remind me one day before') +
            '"><span class="material-symbols-outlined">' + (on ? 'notifications_active' : 'notifications_none') +
            '</span></button><span class="cal-release-arrow" aria-hidden="true">›</span></div>';
        });
      markup = markup.replace('<button type="button" class="cal-refresh" data-cal-refresh aria-label="Refresh releases" title="Refresh releases">↻</button>',
        '<button type="button" class="cal-refresh" data-cal-refresh aria-label="Refresh releases" title="Refresh releases">↻</button>' +
        '<button type="button" class="cal-my-alerts" data-cal-alert-open aria-expanded="false"><span class="material-symbols-outlined">notifications</span><span>My alerts</span><b>' + enabledCount() + '</b></button>');
      markup = markup.replace('</header><section class="cal-next-card"',
        '</header>' + settingsPanel() + '<section class="cal-next-card"');
      if (typeof window.dctSyncMovieAlerts === "function") window.dctSyncMovieAlerts();
      return markup;
    };
  }

  if (typeof originalBindCalendar === "function") {
    window.bindCinemaCalendar = function () {
      originalBindCalendar();
      var root = document.getElementById("main");
      if (!root || typeof view === "undefined" || view !== "calendar") return;
      root.querySelectorAll("[data-cal-movie]").forEach(function (card) {
        if (card.dataset.alertKeyboardBound) return;
        card.dataset.alertKeyboardBound = "1";
        card.addEventListener("keydown", function (event) {
          if ((event.key === "Enter" || event.key === " ") && event.target === card) {
            event.preventDefault(); card.click();
          }
        });
      });
      root.querySelectorAll("[data-cal-alert]").forEach(function (button) {
        button.onclick = function (event) {
          event.preventDefault(); event.stopPropagation();
          var movie = (window.dctCalendarItems || []).find(function (item) { return movieKey(item) === button.dataset.calAlert; });
          if (movie) toggleMovieAlert(movie);
        };
      });
      var open = root.querySelector("[data-cal-alert-open]");
      var panel = root.querySelector("[data-cal-alert-panel]");
      var close = root.querySelector("[data-cal-alert-close]");
      if (open && panel) open.onclick = function () {
        panel.hidden = !panel.hidden;
        open.setAttribute("aria-expanded", panel.hidden ? "false" : "true");
      };
      if (close && panel) close.onclick = function () {
        panel.hidden = true;
        if (open) open.setAttribute("aria-expanded", "false");
      };
      var timeInput = root.querySelector("#cal-alert-time");
      if (timeInput) timeInput.onchange = function () {
        var parts = String(timeInput.value || "09:00").split(":");
        var settings = { hour:Math.max(0,Math.min(23,Number(parts[0]) || 0)), minute:Math.max(0,Math.min(59,Number(parts[1]) || 0)) };
        writeSettings(settings);
        rescheduleAll();
        notify("Reminder time updated.");
      };
      root.querySelectorAll("[data-cal-alert-remove]").forEach(function (button) {
        button.onclick = function () {
          var key = button.dataset.calAlertRemove;
          var alerts = readAlerts(); delete alerts[key]; writeAlerts(alerts); nativeCancel(key);
          notify("Movie alert turned off."); render();
        };
      });
    };
  }

  function rescheduleAll() {
    if (!nativeAvailable()) return;
    var alerts = readAlerts();
    Object.keys(alerts).forEach(function (key) {
      var item = alerts[key];
      if (!item || !item.enabled) return;
      var result = nativeSchedule(key, item);
      if (result !== "scheduled" && result !== "permission_requested") {
        delete alerts[key]; nativeCancel(key);
      }
    });
    writeAlerts(alerts);
  }
  window.dctSyncMovieAlerts = function () {
    if (!window.dctCalendarLoaded || !Array.isArray(window.dctCalendarItems)) return;
    var alerts = readAlerts(), changed = false;
    Object.keys(alerts).forEach(function (key) {
      var saved = alerts[key];
      if (!saved || !saved.enabled) return;
      var current = window.dctCalendarItems.find(function (movie) { return String(movie.id) === String(saved.id); });
      if (!current) return; // This page may not have fetched every page yet; don't cancel unseen titles.
      if (current.release_date < today()) {
        delete alerts[key]; nativeCancel(key); changed = true; return;
      }
      if (saved.release_date !== current.release_date || saved.title !== current.title) {
        saved.release_date = current.release_date;
        saved.title = current.title || current.original_title || saved.title;
        saved.poster_path = current.poster_path || saved.poster_path;
        alerts[key] = saved; changed = true;
        nativeSchedule(key, current);
      }
    });
    if (changed) writeAlerts(alerts);
  };
  window.dctNativeAlertResult = function (success, message, key) {
    if (!success && key) {
      var alerts = readAlerts(); delete alerts[key]; writeAlerts(alerts);
      if (typeof render === "function" && view === "calendar") render();
    }
    notify(message || (success ? "Movie reminder enabled." : "Notification permission was not granted."), !success);
  };
  window.dctOpenCalendarMovie = function (movieId) {
    if (typeof view !== "undefined") view = "calendar";
    if (typeof render === "function") render();
    var attempts = 0;
    function openWhenReady() {
      attempts++;
      var list = window.dctCalendarItems || [];
      var movie = list.find(function (item) { return String(item.id) === String(movieId); });
      if (movie) {
        var parts = String(movie.release_date).split("-");
        window.dctCalendarMonth = new Date(Number(parts[0]), Number(parts[1]) - 1, 1);
        window.dctCalendarSelected = movie.release_date;
        if (typeof render === "function") render();
        if (typeof showDctCalendarMovie === "function") showDctCalendarMovie(movie);
        return;
      }
      if (attempts < 30) {
        if (typeof loadDctCalendar === "function" && !window.dctCalendarLoading && !window.dctCalendarLoaded) loadDctCalendar(false);
        setTimeout(openWhenReady, 500);
      }
    }
    setTimeout(openWhenReady, 150);
  };

  document.addEventListener("tabchange", function (event) {
    if (event.detail === "calendar") setTimeout(function () {
      if (typeof dctSyncMovieAlerts === "function") dctSyncMovieAlerts();
    }, 0);
  });
  if (window.__dctPendingAlertMovie) {
    var pendingMovieId = window.__dctPendingAlertMovie;
    delete window.__dctPendingAlertMovie;
    setTimeout(function () { window.dctOpenCalendarMovie(pendingMovieId); }, 250);
  }
})();