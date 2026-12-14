// Fills in the latest release details for each download box (Android and Windows). Without this script each button
// still links to GitHub's stable "latest release" download address for its file.
(function () {
  "use strict";
  var boxes = Array.prototype.slice.call(document.querySelectorAll("[data-release]"));
  if (!boxes.length || !window.fetch) return;
  var downloads = [];
  boxes.forEach(function (box) {
    var config;
    try { config = JSON.parse(box.getAttribute("data-release")); } catch (error) { return; }
    downloads.push({
      config: config,
      button: box.querySelector('[data-role="button"]'),
      meta: box.querySelector('[data-role="meta"]'),
      checksum: box.querySelector('[data-role="checksum"]')
    });
  });
  if (!downloads.length) return;
  var repo = downloads[0].config.repo;

  function unavailable(download, text) {
    download.button.setAttribute("aria-disabled", "true");
    download.button.removeAttribute("href");
    download.meta.textContent = text;
  }

  function show(download, release) {
    var config = download.config;
    if (!release) { unavailable(download, config.none); return; }
    var asset = (release.assets || []).filter(function (item) { return item.name === config.asset; })[0];
    if (!asset) {
      // The newest release does not carry this file: say so when the box has words for it, and send people to the
      // full release list instead.
      if (config.missing) unavailable(download, config.missing);
      else if (/^https:\/\/github\.com\//.test(config.releases)) download.button.href = config.releases;
      return;
    }
    if (/^https:\/\/github\.com\//.test(asset.browser_download_url)) download.button.href = asset.browser_download_url;
    var version = String(release.tag_name || "").replace(/^v/, "");
    var size = new Intl.NumberFormat(config.lang, { maximumFractionDigits: 1 }).format(asset.size / 1048576);
    var date = new Intl.DateTimeFormat(config.lang, { dateStyle: "medium" }).format(new Date(release.published_at));
    download.meta.textContent = config.template.replace("{version}", version).replace("{size}", size).replace("{date}", date);
    var digest = typeof asset.digest === "string" ? asset.digest.replace(/^sha256:/, "") : "";
    if (/^[0-9a-f]{64}$/.test(digest)) {
      download.checksum.querySelector("code").textContent = digest;
      download.checksum.hidden = false;
    }
  }

  fetch("https://api.github.com/repos/" + repo + "/releases/latest", {
    headers: { Accept: "application/vnd.github+json" },
    credentials: "omit",
    referrerPolicy: "no-referrer"
  }).then(function (response) {
    if (response.status === 404) return null;
    if (!response.ok) throw new Error("GitHub " + response.status);
    return response.json();
  }).then(function (release) {
    downloads.forEach(function (download) { show(download, release); });
  }).catch(function () {
    // Offline or rate limited: keep the static links and text.
  });
})();
