(() => {
  "use strict";

  const WORKER = "https://donutitems-api.zevro.workers.dev/v1";
  const $ = (id) => document.getElementById(id);
  const S = {
    items: [],
    page: "overview",
    item: "",
    hours: 24,
    series: "api",
    lbPeriod: "week",
    priceChart: null,
    busy: false,
    last: 0,
    listingsRequest: 0,
    historyRequest: 0
  };
  const pages = {
    overview: ["Overview", "Market overview", "PLAYER REPORTS", "Player-reported market data."],
    market: ["Market", "Player-reported market", "ACTIVE REPORTS", "Browse active reports."],
    history: ["Price history", "Player-reported history", "MARKET HISTORY", "Reported prices over time."],
    contributors: ["Leaders", "Top contributors", "COMMUNITY", "Players sharing market reports."]
  };
  const number = (value) => Number.isFinite(Number(value)) ? Number(value) : 0;
  const fmt = (value) => new Intl.NumberFormat("en-US", { maximumFractionDigits: 2 }).format(number(value));
  const cash = (value) => value == null ? "—" : "$" + fmt(value);
  const esc = (value) => String(value ?? "").replace(/[&<>"']/g, (char) => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"
  })[char]);
  const nice = (id) => String(id || "Unknown").split(/[_:]/).filter(Boolean)
    .map((word) => word[0].toUpperCase() + word.slice(1)).join(" ");
  const itemName = (item) => item.name || nice(item.item);
  const date = (value) => {
    const parsed = new Date(Number(value));
    return value && Number.isFinite(parsed.getTime())
      ? parsed.toLocaleString([], { month: "short", day: "numeric", hour: "2-digit", minute: "2-digit" })
      : "—";
  };
  const ago = (value) => {
    const timestamp = Number(value);
    if (!value || !Number.isFinite(timestamp)) return "—";
    const minutes = Math.max(0, Math.floor((Date.now() - timestamp) / 60000));
    if (minutes < 1) return "just now";
    if (minutes < 60) return minutes + "m ago";
    if (Math.floor(minutes / 60) < 24) return Math.floor(minutes / 60) + "h ago";
    return Math.floor(minutes / 1440) + "d ago";
  };

  function alertBox(title, message) {
    $("notice-title").textContent = title;
    $("notice-text").textContent = message;
    $("notice").classList.remove("hidden");
  }

  function toast(message) {
    $("toast").textContent = message;
    $("toast").classList.add("show");
    setTimeout(() => $("toast").classList.remove("show"), 2400);
  }

  function connection(ok, label) {
    ["side-dot", "connection-dot"].forEach((id) => {
      $(id).className = ok ? "ok" : ok === false ? "bad" : "";
    });
    $("side-state").textContent = label;
  }

  async function api(path) {
    const response = await fetch(WORKER + path, { cache: "no-store", signal: AbortSignal.timeout(15000) });
    let data = {};
    try { data = await response.json(); } catch {}
    if (!response.ok) {
      const error = new Error(data.error || "HTTP " + response.status);
      error.status = response.status;
      throw error;
    }
    return data;
  }

  function swapList(element, html) {
    if (element.innerHTML === html) return;
    element.innerHTML = html;
    if (element.animate && !window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      element.animate([{ opacity: 0.65 }, { opacity: 1 }], { duration: 180, easing: "ease-out" });
    }
  }

  // How many items (and listings) are on sale at the lowest price.
  function atLowest(item) {
    const items = number(item.lowest_count);
    if (!items) return "—";
    const lots = number(item.lowest_listings);
    return fmt(items) + (items === 1 ? " item" : " items") + (lots ? " · " + fmt(lots) + (lots === 1 ? " listing" : " listings") : "");
  }

  function itemRow(item, full = false) {
    const id = esc(item.item);
    const name = esc(itemName(item));
    const price = cash(item.lowest_unit_price);
    if (!full) {
      return `<tr class="selectable"><td><b class="item-name">${name}</b><small class="item-id">${id}</small></td><td>${fmt(item.listings)}</td><td class="price">${price}</td><td><span class="source">REPORTED</span></td></tr>`;
    }
    return `<tr class="selectable" data-item="${id}"><td><b class="item-name">${name}</b><small class="item-id">${id}</small></td><td class="price">${price}</td><td>${atLowest(item)}</td><td>${fmt(item.listings)}</td><td>${fmt(item.total_count)}</td><td><span class="source">PLAYER REPORTS</span></td><td><button class="link" data-item="${id}">History ↗</button></td></tr>`;
  }

  function render() {
    const items = S.items;
    $("s-items").textContent = fmt(items.length);
    $("s-listings").textContent = fmt(items.reduce((sum, item) => sum + number(item.listings), 0));
    $("s-count").textContent = fmt(items.reduce((sum, item) => sum + number(item.total_count), 0));

    swapList($("popular"), items.slice().sort((a, b) => number(b.listings) - number(a.listings))
      .slice(0, 8).map((item) => itemRow(item)).join("") ||
      '<tr><td colspan="4" class="empty">No active player reports.</td></tr>');
    marketRows();
    picker();
    swapList($("recent"), items.filter((item) => item.priced_at)
      .sort((a, b) => number(b.priced_at) - number(a.priced_at)).slice(0, 6)
      .map((item) => `<div class="compact-item" data-item="${esc(item.item)}"><span><b class="item-name">${esc(itemName(item))}</b><small class="item-id">${esc(item.item)}</small></span><span class="price">${cash(item.lowest_unit_price)}</span></div>`).join("") ||
      '<div class="empty">No recent reports yet.</div>');
  }

  function marketRows() {
    const query = $("market-search").value.toLowerCase();
    const sort = $("market-sort").dataset.value;
    const items = S.items.filter((item) => (item.item + " " + itemName(item)).toLowerCase().includes(query));
    items.sort((a, b) => sort === "price-asc" ? number(a.lowest_unit_price) - number(b.lowest_unit_price)
      : sort === "price-desc" ? number(b.lowest_unit_price) - number(a.lowest_unit_price)
        : sort === "listings" ? number(b.listings) - number(a.listings)
          : sort === "quantity" ? number(b.total_count) - number(a.total_count)
            : itemName(a).localeCompare(itemName(b)));
    $("market-count").textContent = fmt(items.length) + " items";
    swapList($("market-rows"), items.slice(0, 500).map((item) => itemRow(item, true)).join("") ||
      '<tr><td colspan="7" class="empty">No matching player reports.</td></tr>');
    $("market-foot").textContent = items.length > 500
      ? "Showing 500 results. Refine your search."
      : S.snapshotAt ? "Player snapshot: " + date(S.snapshotAt) + " · " + ago(S.snapshotAt)
        : "Active listings reported by DonutItems players.";
  }

  function picker() {
    const query = $("history-search").value.toLowerCase();
    const items = S.items.filter((item) => (item.item + " " + itemName(item)).toLowerCase().includes(query)).slice(0, 100);
    $("history-items").innerHTML = items.map((item) =>
      `<div class="picker-item ${S.item === item.item ? "selected" : ""}" data-item="${esc(item.item)}"><span><strong>${esc(itemName(item))}</strong><small>${esc(item.item)}</small></span><em>${cash(item.lowest_unit_price)}</em></div>`
    ).join("") || '<div class="empty">No matching reports.</div>';
  }

  async function market() {
    const data = await api("/ah/items");
    S.items = data.items || [];
    S.snapshotAt = data.snapshot?.at;
    S.last = Date.now();
    render();
    $("updated").textContent = S.snapshotAt ? "Player reports · " + ago(S.snapshotAt) : "Waiting for player reports";
    const stale = !!S.snapshotAt && Date.now() - S.snapshotAt > 5400000;
    connection(stale ? null : true, stale ? "Reports are old" : "Player reports");
    if (stale) alertBox("Waiting for player reports", "No active listings have been reported recently. The displayed prices are from the last player snapshot.");
    else $("notice").classList.add("hidden");
  }

  function leaderboardRows(leaders) {
    return leaders.map((leader) =>
      `<div class="lb-row"><b class="lb-rank">${leader.rank}</b><span class="lb-name">${esc(leader.name)}</span><span class="lb-score">${fmt(leader.reports)}</span></div>`
    ).join("") || '<div class="empty">No public contributors yet.</div>';
  }

  async function contributors() {
    try {
      const data = await api("/contributors?period=" + S.lbPeriod + "&limit=25");
      const totals = data.totals || {};
      const leaders = data.leaders || [];
      const summary = `${fmt(totals.contributors)} contributors · ${fmt(totals.active_24h)} active in 24h · ${fmt(totals.reports)} listings reported`;
      if ($("lb-totals")) $("lb-totals").textContent = summary;
      if ($("lb-rows")) $("lb-rows").innerHTML = leaderboardRows(leaders);
      if ($("overview-lb-totals")) $("overview-lb-totals").textContent = summary;
      if ($("overview-leaders")) $("overview-leaders").innerHTML = leaderboardRows(leaders.slice(0, 5));
    } catch (error) {
      const message = `<div class="empty">Could not load contributors: ${esc(error.message)}</div>`;
      if ($("lb-rows")) $("lb-rows").innerHTML = message;
      if ($("overview-leaders")) $("overview-leaders").innerHTML = message;
      throw error;
    }
  }

  async function history() {
    if (!S.item) return;
    const request = ++S.historyRequest;
    const item = S.item;
    $("chart-empty").textContent = "Loading reported price history…";
    $("chart-empty").style.display = "grid";
    const series = S.series === "api" ? "" : "&series=" + S.series;
    try {
      const data = await api(`/history?item=${encodeURIComponent(item)}&type=ah&hours=${S.hours}${series}`);
      if (request !== S.historyRequest || item !== S.item) return;
      const points = data.points || [];
      const first = points[0]?.price;
      const last = points.at(-1)?.price;
      const change = first && last != null ? (last - first) / first * 100 : null;
      $("history-price").textContent = cash(last);
      $("history-points").textContent = fmt(points.length);
      $("history-change").textContent = change == null ? "—" : (change > 0 ? "+" : "") + change.toFixed(2) + "%";
      $("chart-empty").style.display = points.length ? "none" : "grid";
      if (!points.length) $("chart-empty").textContent = "No player-reported history for this item and range.";
      if (S.priceChart) S.priceChart.destroy();
      if (points.length && window.Chart) {
        S.priceChart = new Chart($("price-chart"), {
          type: "line",
          data: {
            labels: points.map((point) => new Date(point.at).toLocaleString([], {
              month: "short", day: "numeric", hour: "2-digit", minute: "2-digit"
            })),
            datasets: [{
              data: points.map((point) => point.price),
              borderColor: "#b7ef72",
              backgroundColor: "rgba(183,239,114,.1)",
              fill: true,
              tension: 0.28,
              pointRadius: 2,
              borderWidth: 2
            }]
          },
          plugins: [{
            id: "priceCrosshair",
            afterDraw(chart) {
              const active = chart.tooltip?._active || [];
              if (!active.length) return;
              const x = active[0].element.x;
              const { ctx, chartArea } = chart;
              ctx.save();
              ctx.beginPath();
              ctx.setLineDash([4, 4]);
              ctx.moveTo(x, chartArea.top);
              ctx.lineTo(x, chartArea.bottom);
              ctx.lineWidth = 1.5;
              ctx.strokeStyle = "#d6ff9b";
              ctx.stroke();
              ctx.restore();
            }
          }],
          options: {
            responsive: true,
            maintainAspectRatio: false,
            interaction: { mode: "nearest", intersect: false, axis: "x" },
            plugins: { legend: { display: false } },
            scales: {
              x: { grid: { color: "#293329" }, ticks: { color: "#84917e", maxTicksLimit: 7 } },
              y: { grid: { color: "#293329" }, ticks: { color: "#84917e", callback: (value) => "$" + fmt(value) } }
            }
          }
        });
      } else if (points.length) {
        $("chart-empty").textContent = "Chart library unavailable. Reload the page to try again.";
        $("chart-empty").style.display = "grid";
      }
    } catch (error) {
      if (request !== S.historyRequest || item !== S.item) return;
      $("chart-empty").textContent = error.message;
      $("chart-empty").style.display = "grid";
    }
  }

  async function listings() {
    if (!S.item) return;
    const request = ++S.listingsRequest;
    const item = S.item;
    $("listing-meta").textContent = "Loading player reports…";
    $("listing-rows").classList.add("is-refreshing");
    try {
      const data = await api("/seen?item=" + encodeURIComponent(item) + "&limit=45");
      if (request !== S.listingsRequest || item !== S.item) return;
      $("listing-meta").textContent = "Seen in the last 3 hours · " + date(data.snapshot?.at);
      const entry = S.items.find((x) => x.item === item);
      $("history-depth").textContent = S.series === "api" && entry ? atLowest(entry).replace(" · ", ", ") : "—";
      swapList($("depth-rows"), (data.depth || []).map((d) =>
        `<tr><td class="price">${cash(d.unit_price)}</td><td>${fmt(d.items)}</td><td>${fmt(d.listings)}</td></tr>`
      ).join("") || '<tr><td colspan="3" class="empty">No recent reports for this item.</td></tr>');
      swapList($("listing-rows"), (data.listings || []).map((listing) =>
        `<tr><td><b class="item-name">${esc(listing.name || nice(item))}</b><small class="item-id">${listing.reporters > 1 ? fmt(listing.reporters) + " players · " : ""}${ago(listing.seen_at)}${listing.suspect ? " · unconfirmed price" : ""}</small></td><td>${fmt(listing.count)}</td><td class="price">${cash(listing.price)}</td><td class="price">${cash(listing.unit_price)}</td></tr>`
      ).join("") || '<tr><td colspan="4" class="empty">No recent reports for this item.</td></tr>');
    } catch (error) {
      if (request !== S.listingsRequest || item !== S.item) return;
      $("listing-meta").textContent = "Could not load reports";
      swapList($("listing-rows"), `<tr><td colspan="4" class="empty">${esc(error.message)}</td></tr>`);
      swapList($("depth-rows"), `<tr><td colspan="3" class="empty">${esc(error.message)}</td></tr>`);
    } finally {
      if (request === S.listingsRequest) $("listing-rows").classList.remove("is-refreshing");
    }
  }

  async function choose(item) {
    S.item = item;
    window.history.replaceState(null, "", "#item/" + encodeURIComponent(item));
    $("history-title").textContent = itemName(S.items.find((entry) => entry.item === item) || { item });
    $("history-sub").textContent = item + " · Prices reported by DonutItems players";
    picker();
    nav("history");
    await Promise.all([history(), listings()]);
  }

  function nav(page) {
    if (!pages[page]) return;
    S.page = page;
    document.title = pages[page][1] + " · DonutItems";
    document.querySelectorAll(".page").forEach((section) => section.classList.toggle("active", section.id === "page-" + page));
    document.querySelectorAll(".nav").forEach((button) => button.classList.toggle("active", button.dataset.page === page));
    $("crumb").textContent = pages[page][0];
    $("title").textContent = pages[page][1];
    $("eyebrow").textContent = pages[page][2];
    $("subtitle").textContent = pages[page][3];
    if (page !== "history" && location.hash.startsWith("#item/")) window.history.replaceState(null, "", location.pathname + location.search);
    if (page === "history") picker();
    if (page === "contributors") contributors().catch((error) => alertBox("Could not load contributors", error.message));
    scrollTo({ top: 0, behavior: "smooth" });
  }

  async function refresh() {
    if (S.busy) return;
    S.busy = true;
    $("refresh").classList.add("spinning");
    $("refresh").setAttribute("aria-label", "Refreshing player reports");
    $("notice").classList.add("hidden");
    try {
      if (S.page !== "contributors") await market();
      if (S.page === "overview" || S.page === "contributors") await contributors();
      if (S.page === "history" && S.item) await Promise.all([history(), listings()]);
      toast("Player reports refreshed");
    } catch (error) {
      alertBox("Refresh failed", error.message);
    } finally {
      S.busy = false;
      $("refresh").classList.remove("spinning");
      $("refresh").setAttribute("aria-label", "Refresh player reports");
    }
  }

  function settings(open) {
    const modal = $("settings");
    modal.classList.toggle("open", open);
    modal.setAttribute("aria-hidden", String(!open));
    if (open) $("close-settings").focus();
    else if (modal.contains(document.activeElement)) $("open-settings").focus();
  }

  document.querySelectorAll(".nav").forEach((button) => button.addEventListener("click", () => nav(button.dataset.page)));
  document.querySelectorAll("[data-go]").forEach((button) => button.addEventListener("click", () => nav(button.dataset.go)));
  document.querySelectorAll(".brand, .footer-brand").forEach((link) => link.addEventListener("click", (event) => {
    event.preventDefault();
    nav("overview");
  }));
  $("open-settings").onclick = () => settings(true);
  $("close-settings").onclick = () => settings(false);
  $("settings").onclick = (event) => { if (event.target === $("settings")) settings(false); };
  $("notice-close").onclick = () => $("notice").classList.add("hidden");
  $("refresh").onclick = refresh;
  $("market-refresh").onclick = refresh;
  $("market-search").oninput = marketRows;
  $("history-search").oninput = picker;
  $("history-items").onclick = (event) => {
    const target = event.target.closest("[data-item]");
    if (target) choose(target.dataset.item);
  };
  $("market-rows").onclick = (event) => {
    const target = event.target.closest("[data-item]");
    if (target) choose(target.dataset.item);
  };
  $("popular").onclick = (event) => {
    const item = event.target.closest("tr")?.querySelector(".item-id")?.textContent;
    if (item) choose(item);
  };
  $("recent").onclick = (event) => {
    const target = event.target.closest("[data-item]");
    if (target) choose(target.dataset.item);
  };
  document.querySelectorAll(".custom-select").forEach((root) => {
    const trigger = root.querySelector(".sort-trigger");
    const menu = root.querySelector(".sort-menu");
    trigger.onclick = () => {
      document.querySelectorAll(".custom-select.open").forEach((other) => {
        if (other !== root) {
          other.classList.remove("open");
          other.querySelector(".sort-trigger").setAttribute("aria-expanded", "false");
        }
      });
      root.classList.toggle("open");
      trigger.setAttribute("aria-expanded", String(root.classList.contains("open")));
      if (root.classList.contains("open")) menu.querySelector("[aria-selected=true]")?.focus();
    };
    menu.onkeydown = (event) => {
      const options = [...menu.querySelectorAll("[role=option]")];
      const index = options.indexOf(document.activeElement);
      let next = null;
      if (event.key === "ArrowDown") next = options[Math.min(options.length - 1, index + 1)];
      else if (event.key === "ArrowUp") next = options[Math.max(0, index - 1)];
      else if (event.key === "Home") next = options[0];
      else if (event.key === "End") next = options.at(-1);
      else if (event.key === "Escape") {
        root.classList.remove("open");
        trigger.setAttribute("aria-expanded", "false");
        trigger.focus();
      }
      if (next) {
        event.preventDefault();
        next.focus();
      }
    };
    menu.onclick = (event) => {
      const option = event.target.closest("[data-value]");
      if (!option) return;
      root.dataset.value = option.dataset.value;
      trigger.firstChild.textContent = option.textContent;
      menu.querySelectorAll("[role=option]").forEach((entry) => entry.setAttribute("aria-selected", String(entry === option)));
      root.classList.remove("open");
      trigger.setAttribute("aria-expanded", "false");
      marketRows();
    };
  });
  document.addEventListener("click", (event) => {
    if (event.target.closest(".custom-select")) return;
    document.querySelectorAll(".custom-select.open").forEach((root) => {
      root.classList.remove("open");
      root.querySelector(".sort-trigger").setAttribute("aria-expanded", "false");
    });
  });
  document.querySelectorAll("[data-hours]").forEach((button) => button.onclick = () => {
    document.querySelectorAll("[data-hours]").forEach((entry) => entry.classList.toggle("selected", entry === button));
    S.hours = Math.min(720, Number(button.dataset.hours));
    history();
  });
  document.querySelectorAll("[data-series]").forEach((button) => button.onclick = () => {
    S.series = button.dataset.series;
    document.querySelectorAll("[data-series]").forEach((entry) => entry.classList.toggle("selected", entry === button));
    $("series-note").textContent = S.series === "api" ? "Lowest reported unit price across active player listings."
      : S.series === "full" ? "Lowest unit price from full stacks reported by players."
        : "Lowest unit price from single-item listings reported by players.";
    history();
  });
  document.querySelectorAll("[data-lb]").forEach((button) => button.onclick = () => {
    S.lbPeriod = button.dataset.lb;
    document.querySelectorAll("[data-lb]").forEach((entry) => entry.classList.toggle("selected", entry === button));
    contributors().catch((error) => alertBox("Could not load contributors", error.message));
  });
  document.addEventListener("keydown", (event) => {
    if (!$("settings").classList.contains("open")) return;
    if (event.key === "Escape") settings(false);
    if (event.key === "Tab") {
      const controls = [...$("settings").querySelectorAll("button:not([disabled]), a[href]")];
      if (!controls.length) return;
      const first = controls[0];
      const last = controls[controls.length - 1];
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault();
        first.focus();
      }
    }
  });

  // A link like ...#item/minecraft%3Aemerald opens that item's price history.
  function routeFromHash() {
    const match = /^#item\/(.+)$/.exec(location.hash);
    if (!match) return;
    let item = "";
    try { item = decodeURIComponent(match[1]); } catch { return; }
    if (item && item !== S.item) choose(item).catch((error) => alertBox("Could not open this item", error.message));
  }
  window.addEventListener("hashchange", routeFromHash);
  $("copy-link").onclick = async () => {
    if (!S.item) return toast("Choose an item first");
    try {
      await navigator.clipboard.writeText(location.origin + location.pathname + "#item/" + encodeURIComponent(S.item));
      toast("Link copied");
    } catch {
      toast("Could not copy, use the address bar");
    }
  };

  connection(null, "Loading player reports…");
  market().then(routeFromHash).catch((error) => {
    connection(false, "Reports unavailable");
    $("updated").textContent = "Reports unavailable";
    alertBox("Could not load player reports", error.message);
  });
  contributors().catch((error) => alertBox("Could not load contributors", error.message));
  setInterval(() => {
    if (document.hidden || S.busy || Date.now() - S.last < 120000) return;
    market().catch((error) => alertBox("Could not refresh player reports", error.message));
    if (S.page === "overview" || S.page === "contributors") {
      contributors().catch((error) => alertBox("Could not refresh contributors", error.message));
    }
  }, 60000);
  document.addEventListener("visibilitychange", () => {
    if (!document.hidden && Date.now() - S.last >= 120000) refresh();
  });
})();
