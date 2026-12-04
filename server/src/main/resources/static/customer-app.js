// Customers' app of a Flos business (/app/<slug>/): menu with photos and "Vyprodáno", half & half pizza,
// delivery and pick-up orders with live status, table reservations, Czech and English, installable.
// It talks only to this server's public API (the same one the restaurant's website uses).
// All text is set with textContent, never as HTML.
(function () {
  "use strict";
  var slug = document.body.getAttribute("data-slug") || "";
  var API = "/menu/" + slug;
  var LS = "flos-app-" + slug + "-";

  function load(k, d) { try { var v = localStorage.getItem(LS + k); return v == null ? d : JSON.parse(v); } catch (e) { return d; } }
  function save(k, v) { try { localStorage.setItem(LS + k, JSON.stringify(v)); } catch (e) {} }

  var lang = load("lang", /^(cs|sk)/i.test(navigator.language || "cs") ? "cs" : "en");
  var TX = {
    cs: {
      menu: "Menu", cart: "Košík", book: "Rezervace", mine: "Moje", search: "Hledat v menu…", all: "Vše", soldOut: "Vyprodáno",
      add: "Přidat do košíku", added: "Přidáno do košíku", qty: "Množství", note: "Poznámka (nepovinné)", halfHalf: "Půl na půl",
      half1: "1. polovina", half2: "2. polovina", pickHalf: "Vyberte druhou pizzu", whole: "na celou", onHalf1: "na 1. půlku", onHalf2: "na 2. půlku",
      emptyCart: "Košík je zatím prázdný. Vyberte si něco dobrého z menu.", items: "položek", toCart: "Do košíku", total: "Celkem",
      delivery: "Rozvoz", pickup: "Vyzvednu si", name: "Jméno", phone: "Telefon", street: "Ulice a číslo, město", bell: "Zvonek / patro (nepovinné)",
      when: "Kdy", asap: "Co nejdříve", day: "Den", today: "dnes", time: "Čas", payment: "Platba při převzetí", cash: "Hotově", card: "Kartou",
      qr: "QR platba (bankovní aplikace)", orderNote: "Poznámka k objednávce (nepovinné)", terms: "Souhlasím se zpracováním údajů pro vyřízení objednávky",
      privacy: "zásady ochrany osobních údajů", marketing: "Chci dostávat nabídky a akce (nepovinné, lze kdykoli zrušit)",
      remember: "Zapamatovat mé údaje v tomto telefonu", send: "Odeslat objednávku", sending: "Odesílám…",
      sent: "Objednávka odeslána", fail: "Nepodařilo se odeslat: ", offline: "Jste offline. Zkuste to prosím znovu, až budete připojeni.",
      waiting: "Čeká na potvrzení", accepted: "Přijato", rejected: "Nepřijato", ready: "Hotovo kolem %s", readyDay: "Hotovo %s",
      noOrders: "Zatím tu nic není. Vaše objednávky a rezervace uvidíte tady.", myOrders: "Moje objednávky", myRes: "Moje rezervace",
      order: "Objednávka", reservation: "Rezervace", guests: "Počet osob", email: "E-mail (nepovinné)", bookBtn: "Odeslat rezervaci",
      resOff: "Rezervace online teď nepřijímáme. Zavolejte nám prosím.", resSent: "Rezervace odeslána", persons: "osob",
      orderOff: "Objednávky online jsou teď vypnuté. Menu si ale můžete prohlédnout.", closed: "Zavřeno", open: "Objednávky přijímáme",
      preorder: "Teď nepřijímáme objednávky na dnešek, ale můžete si objednat na jiný den.", call: "Zavolat",
      install: "Nainstalovat aplikaci", installTxt: "Mějte menu a objednávky po ruce jako aplikaci.", installIos: "Na iPhonu: klepněte na Sdílet a pak „Přidat na plochu“.",
      later: "Později", min: "Minimum", choose: "Vyberte", from: "od", deliveryNote: "Cena dopravy se může připočítat podle adresy.", fee: "Doprava", onlyArea: "Rozvážíme jen do: ", minOrder: "Nejmenší objednávka na rozvoz je ", needArea: "Rozvážíme jen do: %s. Napište prosím město do adresy.", subtotal: "Mezisoučet",
      newStatus: "Vaše objednávka: %s", resStatus: "Vaše rezervace: %s", remove: "Odebrat", close: "Zavřít", fixHalf: "Vyberte druhou polovinu pizzy.",
      fillName: "Vyplňte jméno a telefon.", fillStreet: "Vyplňte adresu.", agree: "Potvrďte prosím souhlas se zpracováním údajů.",
      soldOutNow: "Tohle je teď vyprodané: %s. Odeberte to prosím z košíku.", repeat: "Objednat znovu", hours: "Otevírací doba"
    },
    en: {
      menu: "Menu", cart: "Cart", book: "Book", mine: "Mine", search: "Search the menu…", all: "All", soldOut: "Sold out",
      add: "Add to cart", added: "Added to cart", qty: "Quantity", note: "Note (optional)", halfHalf: "Half & half",
      half1: "1st half", half2: "2nd half", pickHalf: "Choose the second pizza", whole: "whole", onHalf1: "on 1st half", onHalf2: "on 2nd half",
      emptyCart: "Your cart is empty. Pick something tasty from the menu.", items: "items", toCart: "Cart", total: "Total",
      delivery: "Delivery", pickup: "Pick-up", name: "Name", phone: "Phone", street: "Street and number, town", bell: "Doorbell / floor (optional)",
      when: "When", asap: "As soon as possible", day: "Day", today: "today", time: "Time", payment: "Payment on receipt", cash: "Cash", card: "Card",
      qr: "QR payment (bank app)", orderNote: "Note for the order (optional)", terms: "I agree to the processing of my details to handle the order",
      privacy: "privacy policy", marketing: "Send me offers and news (optional, can be cancelled any time)",
      remember: "Remember my details on this phone", send: "Send order", sending: "Sending…",
      sent: "Order sent", fail: "Could not send: ", offline: "You are offline. Please try again when connected.",
      waiting: "Waiting for confirmation", accepted: "Accepted", rejected: "Not accepted", ready: "Ready around %s", readyDay: "Ready %s",
      noOrders: "Nothing here yet. Your orders and bookings will show up here.", myOrders: "My orders", myRes: "My bookings",
      order: "Order", reservation: "Booking", guests: "Guests", email: "E-mail (optional)", bookBtn: "Send booking",
      resOff: "We are not taking online bookings right now. Please call us.", resSent: "Booking sent", persons: "guests",
      orderOff: "Online orders are switched off right now. You can still browse the menu.", closed: "Closed", open: "Taking orders",
      preorder: "We are not taking orders for today right now, but you can order for another day.", call: "Call",
      install: "Install the app", installTxt: "Keep the menu and your orders at hand as an app.", installIos: "On iPhone: tap Share, then “Add to Home Screen”.",
      later: "Later", min: "Minimum", choose: "Choose", from: "from", deliveryNote: "A delivery fee may be added depending on the address.", fee: "Delivery", onlyArea: "We deliver only to: ", minOrder: "The smallest delivery order is ", needArea: "We deliver only to: %s. Please write the town in the address.", subtotal: "Subtotal",
      newStatus: "Your order: %s", resStatus: "Your booking: %s", remove: "Remove", close: "Close", fixHalf: "Please choose the second half of the pizza.",
      fillName: "Please fill in your name and phone.", fillStreet: "Please fill in the address.", agree: "Please agree to the processing of your details.",
      soldOutNow: "This is sold out now: %s. Please remove it from the cart.", repeat: "Order again", hours: "Opening hours"
    }
  };
  function persons(n) { return n + " " + (lang === "en" ? (n === 1 ? "guest" : "guests") : n === 1 ? "osoba" : n < 5 ? "osoby" : "osob"); }
  function t(k, a) { var s = (TX[lang] || TX.cs)[k] || TX.cs[k] || k; return a != null ? s.replace("%s", a) : s; }

  var data = null, status = null, resInfo = null, tab = "menu", cat = null, query = "";
  var cart = load("cart", []);
  var me = load("me", { name: "", phone: "", street: "", bell: "", remember: true });
  var orders = load("orders", []);
  var bookings = load("bookings", []);
  var form = { type: me.street ? "DELIVERY" : "PICKUP", date: "", time: "", payment: "cash", note: "", terms: false, marketing: false };
  var installEvt = null, installHidden = load("installHidden", false);

  function el(tag, cls, text) { var e = document.createElement(tag); if (cls) e.className = cls; if (text != null) e.textContent = text; return e; }
  function money(h) { return (Math.round(h) / 100).toLocaleString("cs-CZ", { minimumFractionDigits: 0, maximumFractionDigits: 2 }) + " Kč"; }
  function btn(cls, text, fn) { var b = el("button", cls, text); b.type = "button"; b.onclick = fn; return b; }
  function toast(msg) {
    var old = document.querySelector(".toast"); if (old) old.remove();
    var d = el("div", "toast", msg); document.body.appendChild(d); setTimeout(function () { d.remove(); }, 2600);
  }
  function pad(n) { return (n < 10 ? "0" : "") + n; }
  function iso(d) { return d.getFullYear() + "-" + pad(d.getMonth() + 1) + "-" + pad(d.getDate()); }
  function hm(d) { return pad(d.getHours()) + ":" + pad(d.getMinutes()); }
  function dayName(d) {
    return d.toLocaleDateString(lang === "cs" ? "cs-CZ" : "en-GB", { weekday: "short", day: "numeric", month: "numeric" });
  }
  function getJSON(url) {
    return fetch(url, { headers: { Accept: "application/json" }, cache: "no-store" }).then(function (r) {
      return r.json().catch(function () { return {}; }).then(function (b) { if (!r.ok) throw new Error(b.error || r.statusText); return b; });
    });
  }
  function postJSON(url, body) {
    return fetch(url, { method: "POST", headers: { "Content-Type": "application/json", Accept: "application/json" }, body: JSON.stringify(body) })
      .then(function (r) {
        return r.json().catch(function () { return {}; }).then(function (b) {
          if (!r.ok) { var e = new Error(b.error || r.statusText); e.body = b; throw e; }
          return b;
        });
      });
  }

  // ---- Menu data ----
  function allItems() { var l = []; (data ? data.categories : []).forEach(function (c) { c.items.forEach(function (i) { l.push(i); }); }); return l; }
  function byMenuName(n) { return allItems().filter(function (i) { return i.menuName === n; })[0]; }

  // Price of one piece in haléře: half & half = half of each pizza; an extra on one half costs half.
  function unit(l) {
    var p = l.half ? Math.floor((l.price + l.half.price) / 2) : l.price;
    l.extras.forEach(function (e) { p += e.half ? Math.round(e.price / 2) : e.price; });
    return Math.max(0, p);
  }
  function lineText(l) {
    var parts = [];
    if (l.half) {
      parts.push("½ " + l.name + " + ½ " + l.half.name);
    }
    l.extras.forEach(function (e) { parts.push("+ " + e.name + (e.half ? " (" + (e.half === 1 ? t("half1") : t("half2")) + ")" : "")); });
    if (l.note) parts.push(l.note);
    return parts.join("\n");
  }
  function cartCount() { return cart.reduce(function (n, l) { return n + l.qty; }, 0); }
  function cartTotal() { return cart.reduce(function (n, l) { return n + l.qty * unit(l); }, 0); }
  // Delivery rules from the till (Kč): the fee is added to a delivery, smaller orders are not sent.
  function isDelivery() { return form.type === "DELIVERY"; }
  function feeH() { return isDelivery() && data && data.deliveryFee > 0 ? data.deliveryFee * 100 : 0; }
  function minH() { return isDelivery() && data && data.minOrder > 0 ? data.minOrder * 100 : 0; }
  function orderTotal() { return cartTotal() + feeH(); }
  function plain(x) { return String(x || "").toLowerCase().normalize("NFD").replace(/[\u0300-\u036f]/g, ""); }
  /** The address mentions the delivery town ("Opava", "Opavě", "Opava-Kateřinky"…), or no town is set. */
  function inArea(street) {
    var a = plain(data && data.deliveryArea).trim(); if (!a) return true;
    var stem = a.length > 4 ? a.slice(0, -1) : a;
    return plain(street).indexOf(stem) >= 0;
  }
  function saveCart() { save("cart", cart); }

  // ---- Rendering ----
  var root = document.getElementById("app");
  function render() {
    root.textContent = "";
    root.appendChild(header());
    var main = el("main");
    if (tab === "menu") menuView(main);
    else if (tab === "cart") cartView(main);
    else if (tab === "book") bookView(main);
    else mineView(main);
    root.appendChild(main);
    if (tab === "menu" && cartCount() > 0) {
      var bar = el("div", "cartbar");
      bar.appendChild(el("span", "sum", cartCount() + " " + t("items") + " · " + money(cartTotal())));
      bar.appendChild(btn("pill", t("toCart") + " →", function () { go("cart"); }));
      bar.lastChild.style.background = "var(--red)";
      root.appendChild(bar);
    }
    root.appendChild(tabs());
  }
  function go(x) { tab = x; render(); window.scrollTo(0, 0); }

  function header() {
    var h = el("header", "top");
    var b = el("div", "brand"); b.appendChild(el("div", "logo"));
    var tx = el("div"); tx.appendChild(el("h1", null, data ? data.name : ""));
    if (data && data.address) tx.appendChild(el("div", "sub", data.address));
    b.appendChild(tx); h.appendChild(b);
    var a = el("div", "actions");
    if (data && data.ordering && status) {
      var w = status.web;
      a.appendChild(el("span", "pill " + (w.open ? "open" : "closed"), w.open ? t("open") : t("closed")));
    }
    var phone = data && data.contacts.map(function (c) { return c.replace(/[^\d+]/g, ""); }).filter(function (c) { return c.length >= 9; })[0];
    if (phone) { var c = el("a", "pill", "☎ " + t("call")); c.href = "tel:" + phone; a.appendChild(c); }
    h.appendChild(a);
    var l = btn("pill lang", lang === "cs" ? "EN" : "CZ", function () { lang = lang === "cs" ? "en" : "cs"; save("lang", lang); render(); });
    h.appendChild(l);
    return h;
  }

  function tabs() {
    var n = el("nav", "tabs");
    var list = [["menu", "🍕", t("menu")], ["cart", "🛒", t("cart")]];
    if (data && data.reservations) list.push(["book", "📅", t("book")]);
    list.push(["mine", "🧾", t("mine")]);
    list.forEach(function (x) {
      var b = btn(tab === x[0] ? "on" : "", "", function () { go(x[0]); });
      b.appendChild(el("span", "ico", x[1])); b.appendChild(el("span", null, x[2]));
      if (x[0] === "cart" && cartCount()) b.appendChild(el("span", "badge", String(cartCount())));
      if (x[0] === "mine") { var w = orders.filter(function (o) { return o.status === "NEW"; }).length; if (w) b.appendChild(el("span", "badge", String(w))); }
      n.appendChild(b);
    });
    return n;
  }

  function installCard(main) {
    var standalone = window.matchMedia && window.matchMedia("(display-mode: standalone)").matches || navigator.standalone;
    if (standalone || installHidden) return;
    var ios = /iphone|ipad|ipod/i.test(navigator.userAgent);
    if (!installEvt && !ios) return;
    var c = el("div", "card install");
    var tx = el("div", "t"); tx.appendChild(el("b", null, t("install"))); tx.appendChild(el("div", "small", ios && !installEvt ? t("installIos") : t("installTxt")));
    c.appendChild(tx);
    if (installEvt) c.appendChild(btn("pill", "⬇", function () { installEvt.prompt(); installEvt.userChoice.then(function () { installEvt = null; render(); }); }));
    c.lastChild.style.background = "var(--red)";
    c.appendChild(btn("pill", "✕", function () { installHidden = true; save("installHidden", true); render(); }));
    c.lastChild.style.background = "#d9cbb7";
    main.appendChild(c);
  }

  function menuView(main) {
    if (!data) { main.appendChild(el("div", "empty", "…")); return; }
    installCard(main);
    if (data.ordering && status && !status.web.open) main.appendChild(el("div", "notice", (lang === "en" ? status.web.messageEn : status.web.message) || t("closed")));
    if (!data.ordering) main.appendChild(el("div", "notice", t("orderOff")));
    var s = el("input", "search"); s.type = "search"; s.placeholder = t("search"); s.value = query;
    s.oninput = function () { query = s.value; drawList(); };
    main.appendChild(s);
    var chips = el("div", "chips");
    var cats = data.categories;
    function chip(name, val) {
      var c = btn("chip" + (cat === val ? " on" : ""), name, function () {
        cat = val; chips.querySelectorAll(".chip").forEach(function (x) { x.classList.remove("on"); }); c.classList.add("on"); drawList();
      });
      chips.appendChild(c);
    }
    chip(t("all"), null);
    cats.forEach(function (c, i) { chip(c.name, i); });
    main.appendChild(chips);
    var list = el("div"); main.appendChild(list);
    function drawList() {
      list.textContent = "";
      var q = query.trim().toLowerCase();
      cats.forEach(function (c, i) {
        if (cat !== null && cat !== i) return;
        var items = c.items.filter(function (it) { return !q || (it.name + " " + it.note + " " + (it.number || "")).toLowerCase().indexOf(q) >= 0; });
        if (!items.length) return;
        list.appendChild(el("h2", "cat", c.name));
        var box = el("div", "items");
        items.forEach(function (it) { box.appendChild(itemCard(it)); });
        list.appendChild(box);
      });
      if (!list.childNodes.length) list.appendChild(el("div", "empty", "—"));
    }
    drawList();
    if (data.note) main.appendChild(el("p", "small", data.note));
    if (data.hours) { var hc = el("div", "card"); hc.appendChild(el("h3", null, t("hours"))); hc.appendChild(el("div", "small", data.hours)); hc.lastChild.style.whiteSpace = "pre-line"; main.appendChild(hc); }
  }

  function itemCard(it) {
    var b = el("button", "item" + (it.soldOut ? " out" : "")); b.type = "button";
    if (it.image) { var img = el("img", "ph"); img.src = it.image; img.alt = ""; img.loading = "lazy"; b.appendChild(img); }
    else b.appendChild(el("div", "ph empty", "🍽"));
    var tx = el("div", "txt");
    var n = el("div", "name");
    if (it.number) n.appendChild(el("span", "no", String(it.number)));
    n.appendChild(document.createTextNode(it.name));
    tx.appendChild(n);
    if (it.note) tx.appendChild(el("div", "note", it.note));
    var row = el("div", "row");
    row.appendChild(el("span", "price", money(it.price)));
    if (it.soldOut) row.appendChild(el("span", "sold", t("soldOut")));
    else if (data.ordering) row.appendChild(el("span", "add", "+"));
    tx.appendChild(row); b.appendChild(tx);
    b.onclick = function () { if (!it.soldOut) itemSheet(it); };
    return b;
  }

  function openSheet(build) {
    var bg = el("div", "sheet-bg"), s = el("div", "sheet");
    s.appendChild(el("div", "grab"));
    function close() { bg.remove(); }
    build(s, close);
    bg.appendChild(s);
    bg.onclick = function (e) { if (e.target === bg) close(); };
    document.body.appendChild(bg);
  }

  function itemSheet(it) {
    openSheet(function (s, close) {
      if (it.image) { var img = el("img", "hero"); img.src = it.image; img.alt = ""; s.appendChild(img); }
      s.appendChild(el("h3", null, (it.number ? it.number + ". " : "") + it.name));
      if (it.note) s.appendChild(el("div", "small", it.note));
      var halfMode = false, second = null, qty = 1;
      // picked[g] = list of { i: choice index, half: 0|1|2 }
      var picked = it.groups.map(function (g) { return g.multiple ? [] : [{ i: g.choices.findIndex(function (c) { return !c.soldOut; }), half: 0 }]; });
      var body = el("div"); s.appendChild(body);
      var foot = el("div"); s.appendChild(foot);
      var noteIn = el("input", "i"); noteIn.placeholder = t("note"); noteIn.maxLength = 150;

      function draw() {
        body.textContent = "";
        if (it.halfable && data.ordering) {
          var seg = el("div", "seg");
          seg.appendChild(btn(!halfMode ? "on" : "", it.name, function () { halfMode = false; draw(); }));
          seg.appendChild(btn(halfMode ? "on" : "", "½ " + t("halfHalf"), function () { halfMode = true; draw(); }));
          body.appendChild(seg);
          if (halfMode) {
            var h = el("div", "halves");
            var a = el("div", "card"); a.appendChild(el("div", "small", t("half1"))); a.appendChild(el("b", null, it.name)); h.appendChild(a);
            var sel = el("select", "i");
            var o0 = el("option", null, t("pickHalf")); o0.value = ""; sel.appendChild(o0);
            allItems().filter(function (x) { return x.halfable && x.menuName !== it.menuName; }).forEach(function (x) {
              var o = el("option", null, (x.number ? x.number + ". " : "") + x.name + " · " + money(x.price)); o.value = x.menuName;
              if (second && second.menuName === x.menuName) o.selected = true; sel.appendChild(o);
            });
            sel.onchange = function () { second = byMenuName(sel.value) || null; drawFoot(); };
            var b2 = el("div", "card"); b2.appendChild(el("div", "small", t("half2"))); b2.appendChild(sel); h.appendChild(b2);
            body.appendChild(h);
          }
        }
        it.groups.forEach(function (g, gi) {
          body.appendChild(el("h4", null, g.name));
          g.choices.forEach(function (c, ci) {
            var row = el("label", "opt" + (c.soldOut ? " off" : ""));
            var inp = el("input"); inp.type = g.multiple ? "checkbox" : "radio"; inp.name = "g" + gi; inp.disabled = c.soldOut;
            var mine = picked[gi].filter(function (p) { return p.i === ci; })[0];
            inp.checked = !!mine;
            row.appendChild(inp);
            row.appendChild(el("span", null, c.name + (c.soldOut ? " · " + t("soldOut") : "")));
            if (c.price) row.appendChild(el("span", "p", (c.price > 0 ? "+" : "") + money(c.price)));
            if (g.multiple && halfMode && mine) {
              var where = el("select");
              [[0, t("whole")], [1, t("onHalf1")], [2, t("onHalf2")]].forEach(function (w) { var o = el("option", null, w[1]); o.value = w[0]; if (mine.half === w[0]) o.selected = true; where.appendChild(o); });
              where.onclick = function (e) { e.stopPropagation(); };
              where.onchange = function () { mine.half = +where.value; drawFoot(); };
              row.appendChild(where);
            }
            inp.onchange = function () {
              if (g.multiple) { if (inp.checked) picked[gi].push({ i: ci, half: 0 }); else picked[gi] = picked[gi].filter(function (p) { return p.i !== ci; }); }
              else picked[gi] = [{ i: ci, half: 0 }];
              draw();
            };
            body.appendChild(row);
          });
        });
        body.appendChild(noteIn);
        drawFoot();
      }
      function line() {
        var extras = [];
        it.groups.forEach(function (g, gi) {
          picked[gi].forEach(function (p) { var c = g.choices[p.i]; if (c) extras.push({ name: c.name, price: c.price, half: halfMode ? p.half : 0 }); });
        });
        return {
          menuName: it.menuName, number: it.number, name: it.name, price: it.price,
          half: halfMode && second ? { menuName: second.menuName, number: second.number, name: second.name, price: second.price } : null,
          extras: extras, qty: qty, note: noteIn.value.trim().slice(0, 150)
        };
      }
      function drawFoot() {
        foot.textContent = "";
        if (!data.ordering) { foot.appendChild(btn("btn ghost", t("close"), close)); return; }
        var q = el("div", "qty"); q.style.margin = "14px 0"; q.style.justifyContent = "center";
        q.appendChild(btn("", "−", function () { qty = Math.max(1, qty - 1); drawFoot(); }));
        q.appendChild(el("b", null, String(qty)));
        q.appendChild(btn("", "+", function () { qty = Math.min(20, qty + 1); drawFoot(); }));
        foot.appendChild(q);
        var l = line();
        foot.appendChild(btn("btn", t("add") + " · " + money(unit(l) * qty), function () {
          if (halfMode && !second) { toast(t("fixHalf")); return; }
          cart.push(l); saveCart(); close(); toast(t("added")); render();
        }));
      }
      draw();
    });
  }

  // ---- Cart and checkout ----
  function hoursFor(d) {
    var w = status && status.web.hours && status.web.hours[(d.getDay() + 6) % 7];
    var m = /(\d{1,2}):(\d{2})\s*-\s*(\d{1,2}):(\d{2})/.exec(w || "");
    return m ? [+m[1] * 60 + +m[2], +m[3] * 60 + +m[4]] : [10 * 60, 22 * 60];
  }
  function timesFor(dateIso) {
    var now = new Date(), d = dateIso ? new Date(dateIso + "T12:00:00") : now;
    var h = hoursFor(d), out = [];
    var start = h[0] + 30;
    if (!dateIso || dateIso === iso(now)) start = Math.max(start, now.getHours() * 60 + now.getMinutes() + 30);
    start = Math.ceil(start / 15) * 15;
    for (var m = start; m <= h[1]; m += 15) out.push(pad(Math.floor(m / 60)) + ":" + pad(m % 60));
    return out;
  }

  function cartView(main) {
    if (!cart.length) { main.appendChild(el("div", "empty", t("emptyCart"))); return; }
    var c = el("div", "card");
    cart.forEach(function (l, i) {
      var row = el("div", "line");
      var tx = el("div", "t"); tx.appendChild(el("b", null, (l.half ? t("halfHalf") : (l.number ? l.number + ". " : "") + l.name)));
      var sub = lineText(l); if (sub) tx.appendChild(el("small", null, sub));
      tx.appendChild(el("small", null, money(unit(l) * l.qty)));
      row.appendChild(tx);
      var q = el("div", "qty");
      q.appendChild(btn("", "−", function () { l.qty -= 1; if (l.qty <= 0) cart.splice(i, 1); saveCart(); render(); }));
      q.appendChild(el("b", null, String(l.qty)));
      q.appendChild(btn("", "+", function () { l.qty = Math.min(20, l.qty + 1); saveCart(); render(); }));
      row.appendChild(q);
      c.appendChild(row);
    });
    if (feeH()) {
      var sb = el("div", "subline"); sb.appendChild(el("span", null, t("subtotal"))); sb.appendChild(el("span", null, money(cartTotal()))); c.appendChild(sb);
      var fe = el("div", "subline"); fe.appendChild(el("span", null, "🛵 " + t("fee"))); fe.appendChild(el("span", null, money(feeH()))); c.appendChild(fe);
    }
    var tot = el("div", "total"); tot.appendChild(el("span", null, t("total"))); tot.appendChild(el("span", null, money(orderTotal()))); c.appendChild(tot);
    if (minH() && cartTotal() < minH()) c.appendChild(el("div", "notice", t("minOrder") + money(minH()) + "."));
    main.appendChild(c);
    if (!data || !data.ordering) { main.appendChild(el("div", "notice", t("orderOff"))); return; }

    var f = el("div", "card");
    var seg = el("div", "seg");
    seg.appendChild(btn(form.type === "DELIVERY" ? "on" : "", "🛵 " + t("delivery"), function () { form.type = "DELIVERY"; render(); }));
    seg.appendChild(btn(form.type === "PICKUP" ? "on" : "", "🏃 " + t("pickup"), function () { form.type = "PICKUP"; render(); }));
    f.appendChild(seg);
    function field(label, key, type, ph) {
      f.appendChild(el("label", "f", label));
      var i = el("input", "i"); i.type = type || "text"; i.value = me[key] || ""; if (ph) i.placeholder = ph; i.maxLength = key === "street" ? 80 : 60;
      if (key === "phone") i.autocomplete = "tel"; if (key === "name") i.autocomplete = "name"; if (key === "street") i.autocomplete = "street-address";
      i.oninput = function () { me[key] = i.value; };
      f.appendChild(i);
    }
    field(t("name"), "name");
    field(t("phone"), "phone", "tel", "+420 …");
    if (form.type === "DELIVERY") {
      if (data.deliveryArea) f.appendChild(el("div", "notice", t("onlyArea") + data.deliveryArea + (data.minOrder > 0 ? " · " + t("min") + " " + money(data.minOrder * 100) : "")));
      field(t("street"), "street"); field(t("bell"), "bell");
      if (!(data.deliveryFee > 0)) f.appendChild(el("div", "small", t("deliveryNote")));
    }

    // When: today as soon as possible, or a time; another day while today is closed (pre-order).
    var closedToday = status && !status.web.open && status.web.reason === "hours";
    if (closedToday) f.appendChild(el("div", "notice", t("preorder")));
    f.appendChild(el("label", "f", t("day")));
    var daySel = el("select", "i"), now = new Date();
    for (var k = closedToday ? 1 : 0; k <= 14; k++) {
      var d = new Date(now.getFullYear(), now.getMonth(), now.getDate() + k);
      var o = el("option", null, k === 0 ? t("today") : dayName(d)); o.value = k === 0 ? "" : iso(d);
      if (form.date === o.value) o.selected = true; daySel.appendChild(o);
    }
    if (closedToday && !form.date) form.date = daySel.value;
    daySel.onchange = function () { form.date = daySel.value; form.time = ""; render(); };
    f.appendChild(daySel);
    f.appendChild(el("label", "f", t("time")));
    var tSel = el("select", "i");
    if (!form.date) { var a = el("option", null, t("asap")); a.value = ""; tSel.appendChild(a); }
    timesFor(form.date).forEach(function (x) { var o = el("option", null, x); o.value = x; if (form.time === x) o.selected = true; tSel.appendChild(o); });
    if (form.date && !form.time && tSel.options.length) form.time = tSel.options[0].value;
    tSel.onchange = function () { form.time = tSel.value; };
    f.appendChild(tSel);

    f.appendChild(el("label", "f", t("payment")));
    var pay = el("select", "i");
    [["cash", t("cash")], ["card", t("card")], ["qr", t("qr")]].forEach(function (p) { var o = el("option", null, p[1]); o.value = p[0]; if (form.payment === p[0]) o.selected = true; pay.appendChild(o); });
    pay.onchange = function () { form.payment = pay.value; };
    f.appendChild(pay);
    f.appendChild(el("label", "f", t("orderNote")));
    var note = el("textarea", "i"); note.maxLength = 200; note.value = form.note; note.oninput = function () { form.note = note.value; }; f.appendChild(note);

    function check(text, key, obj, link) {
      var l = el("label", "check"); var i = el("input"); i.type = "checkbox"; i.checked = !!obj[key];
      i.onchange = function () { obj[key] = i.checked; };
      l.appendChild(i); var s = el("span", null, text);
      if (link) { s.appendChild(document.createTextNode(" (")); var a = el("a", null, t("privacy")); a.href = "/privacy.html"; a.target = "_blank"; s.appendChild(a); s.appendChild(document.createTextNode(")")); }
      l.appendChild(s); f.appendChild(l);
    }
    check(t("terms"), "terms", form, true);
    check(t("marketing"), "marketing", form);
    check(t("remember"), "remember", me);
    var err = el("div", "err"); f.appendChild(err);
    var send = btn("btn", t("send") + " · " + money(orderTotal()), function () { sendOrder(send, err); });
    f.appendChild(send);
    main.appendChild(f);
  }

  function sendOrder(button, err) {
    err.textContent = "";
    if (!me.name.trim() || me.phone.replace(/\D/g, "").length < 9) { err.textContent = t("fillName"); return; }
    if (form.type === "DELIVERY" && me.street.trim().length < 4) { err.textContent = t("fillStreet"); return; }
    if (form.type === "DELIVERY" && !inArea(me.street)) { err.textContent = t("needArea").replace("%s", data.deliveryArea); return; }
    if (minH() && cartTotal() < minH()) { err.textContent = t("minOrder") + money(minH()) + "."; return; }
    if (!form.terms) { err.textContent = t("agree"); return; }
    var lines = cart.map(function (l) {
      return {
        number: l.number || 9999, name: l.menuName,
        half: l.half ? (l.half.number || 9999) : null, halfName: l.half ? l.half.menuName : "",
        extras: l.extras.map(function (e) { return { name: e.name, price: Math.round(e.price / 100), half: e.half }; }),
        note: l.note, qty: l.qty, unitPrice: Math.round(unit(l) / 100)
      };
    });
    var body = {
      type: form.type, lines: lines,
      customer: { name: me.name.trim(), phone: me.phone.trim(), street: form.type === "DELIVERY" ? me.street.trim() : "", bell: form.type === "DELIVERY" ? me.bell.trim() : "" },
      time: form.time, date: form.date, payment: form.payment, note: form.note.trim(), lang: lang, deliveryFee: Math.round(feeH() / 100),
      total: Math.round(orderTotal() / 100), agreedTerms: true, marketing: !!form.marketing
    };
    if (!navigator.onLine) { err.textContent = t("offline"); return; }
    button.disabled = true; button.textContent = t("sending");
    postJSON(API + "/web-order", body).then(function (r) {
      save("me", me.remember ? me : { name: "", phone: "", street: "", bell: "", remember: false });
      orders.unshift({ id: r.id, token: r.token, at: Date.now(), total: orderTotal(), type: form.type, status: "NEW", lines: cart.slice(), readyAt: null, message: null });
      orders = orders.slice(0, 20); save("orders", orders);
      cart = []; saveCart(); form.note = ""; form.terms = false;
      toast(t("sent")); go("mine"); poll();
    }).catch(function (e) {
      button.disabled = false; button.textContent = t("send");
      var off = e.body && e.body.soldOut;
      err.textContent = off && off.length ? t("soldOutNow", off.join(", ")) : t("fail") + e.message;
    });
  }

  // ---- Reservations ----
  var res = { guests: 2, date: "", time: "", note: "", email: "", terms: false };
  function bookView(main) {
    if (!resInfo) { main.appendChild(el("div", "empty", "…")); return; }
    if (!resInfo.open || !resInfo.rules) { main.appendChild(el("div", "notice", t("resOff"))); return; }
    var r = resInfo.rules, f = el("div", "card");
    f.appendChild(el("h3", null, t("reservation")));
    f.appendChild(el("label", "f", t("guests")));
    var g = el("select", "i");
    for (var n = 1; n <= r.maxGuests; n++) { var o = el("option", null, persons(n)); o.value = n; if (res.guests === n) o.selected = true; g.appendChild(o); }
    g.onchange = function () { res.guests = +g.value; };
    f.appendChild(g);
    f.appendChild(el("label", "f", t("day")));
    var ds = el("select", "i"), now = new Date();
    for (var k = 0; k <= r.daysAhead; k++) {
      var d = new Date(now.getFullYear(), now.getMonth(), now.getDate() + k);
      var wd = d.getDay() === 0 ? 7 : d.getDay();
      if (r.closedDays.indexOf(wd) >= 0) continue;
      var o2 = el("option", null, k === 0 ? t("today") : dayName(d)); o2.value = iso(d); if (res.date === o2.value) o2.selected = true; ds.appendChild(o2);
    }
    if (!res.date && ds.options.length) res.date = ds.options[0].value;
    ds.onchange = function () { res.date = ds.value; res.time = ""; render(); };
    f.appendChild(ds);
    f.appendChild(el("label", "f", t("time")));
    var ts = el("select", "i");
    var fp = r.from.split(":"), tp = r.to.split(":"), from = +fp[0] * 60 + +fp[1], to = +tp[0] * 60 + +tp[1];
    var earliest = res.date === iso(now) ? now.getHours() * 60 + now.getMinutes() + r.noticeMinutes : 0;
    for (var m = from; m <= to; m += 15) {
      if (m < earliest) continue;
      var x = pad(Math.floor(m / 60)) + ":" + pad(m % 60), o3 = el("option", null, x); o3.value = x; if (res.time === x) o3.selected = true; ts.appendChild(o3);
    }
    if (!res.time && ts.options.length) res.time = ts.options[0].value;
    ts.onchange = function () { res.time = ts.value; };
    f.appendChild(ts);
    function field(label, obj, key, type, max) {
      f.appendChild(el("label", "f", label));
      var i = el("input", "i"); i.type = type || "text"; i.value = obj[key] || ""; i.maxLength = max || 60;
      i.oninput = function () { obj[key] = i.value; }; f.appendChild(i);
    }
    field(t("name"), me, "name");
    field(t("phone"), me, "phone", "tel");
    field(t("email"), res, "email", "email", 80);
    field(t("note"), res, "note", "text", 200);
    var l = el("label", "check"), ci = el("input"); ci.type = "checkbox"; ci.checked = res.terms; ci.onchange = function () { res.terms = ci.checked; };
    l.appendChild(ci); var sp = el("span", null, t("terms") + " ("); var a = el("a", null, t("privacy")); a.href = "/privacy.html"; a.target = "_blank"; sp.appendChild(a); sp.appendChild(document.createTextNode(")"));
    l.appendChild(sp); f.appendChild(l);
    var err = el("div", "err"); f.appendChild(err);
    var b = btn("btn", t("bookBtn"), function () {
      err.textContent = "";
      if (!me.name.trim() || me.phone.replace(/\D/g, "").length < 9) { err.textContent = t("fillName"); return; }
      if (!res.terms) { err.textContent = t("agree"); return; }
      if (!res.time) return;
      b.disabled = true; b.textContent = t("sending");
      postJSON(API + "/reservation", { name: me.name.trim(), phone: me.phone.trim(), email: res.email.trim(), guests: res.guests, date: res.date, time: res.time,
        note: res.note.trim(), lang: lang, agreedTerms: true }).then(function (x) {
        if (me.remember) save("me", me);
        bookings.unshift({ id: x.id, token: x.token, date: res.date, time: res.time, guests: res.guests, status: "NEW", message: null });
        bookings = bookings.slice(0, 10); save("bookings", bookings);
        res.note = ""; res.terms = false; toast(t("resSent")); go("mine"); poll();
      }).catch(function (e) { b.disabled = false; b.textContent = t("bookBtn"); err.textContent = t("fail") + e.message; });
    });
    f.appendChild(b);
    main.appendChild(f);
  }

  // ---- My orders and bookings, with the restaurant's answers ----
  function stateText(s) { return s === "ACCEPTED" ? t("accepted") : s === "REJECTED" ? t("rejected") : t("waiting"); }
  function mineView(main) {
    if (!orders.length && !bookings.length) { main.appendChild(el("div", "empty", t("noOrders"))); return; }
    if (orders.length) main.appendChild(el("h2", "cat", t("myOrders")));
    orders.forEach(function (o) {
      var c = el("div", "card");
      var st = el("div", "status " + (o.status === "ACCEPTED" ? "ok" : o.status === "REJECTED" ? "no" : ""));
      st.appendChild(el("div", "dot", o.status === "ACCEPTED" ? "✅" : o.status === "REJECTED" ? "✖" : "⏳"));
      var tx = el("div", "t");
      tx.appendChild(el("b", null, t("order") + " · " + (o.type === "DELIVERY" ? t("delivery") : t("pickup")) + " · " + money(o.total)));
      var when = new Date(o.at);
      var info = stateText(o.status);
      if (o.status === "ACCEPTED" && o.readyAt) {
        var r = new Date(o.readyAt);
        info += " · " + (iso(r) === iso(new Date()) ? t("ready", hm(r)) : t("readyDay", dayName(r) + " " + hm(r)));
      }
      tx.appendChild(el("div", null, info));
      if (o.message) tx.appendChild(el("div", "small", "„" + o.message + "“"));
      tx.appendChild(el("div", "small", dayName(when) + " " + hm(when)));
      st.appendChild(tx); c.appendChild(st);
      if (o.status !== "NEW" && o.lines && o.lines.length) {
        var again = btn("btn ghost", t("repeat"), function () {
          o.lines.forEach(function (l) { var it = byMenuName(l.menuName); if (it && !it.soldOut) cart.push(JSON.parse(JSON.stringify(l))); });
          saveCart(); go("cart");
        });
        again.style.marginTop = "12px"; c.appendChild(again);
      }
      main.appendChild(c);
    });
    if (bookings.length) main.appendChild(el("h2", "cat", t("myRes")));
    bookings.forEach(function (b) {
      var c = el("div", "card");
      var st = el("div", "status " + (b.status === "ACCEPTED" ? "ok" : b.status === "REJECTED" ? "no" : ""));
      st.appendChild(el("div", "dot", b.status === "ACCEPTED" ? "✅" : b.status === "REJECTED" ? "✖" : "⏳"));
      var tx = el("div", "t");
      tx.appendChild(el("b", null, t("reservation") + " · " + dayName(new Date(b.date + "T12:00:00")) + " " + b.time + " · " + persons(b.guests)));
      tx.appendChild(el("div", null, stateText(b.status)));
      if (b.message) tx.appendChild(el("div", "small", "„" + b.message + "“"));
      st.appendChild(tx); c.appendChild(st); main.appendChild(c);
    });
  }

  // Asks for the answer to waiting orders and bookings: every 8 s while the app is open, for up to 3 hours.
  var pollTimer = null;
  function poll() {
    clearTimeout(pollTimer);
    var cutoff = Date.now() - 3 * 3600 * 1000;
    var wo = orders.filter(function (o) { return o.status === "NEW" && o.at > cutoff; });
    var wb = bookings.filter(function (b) { return b.status === "NEW"; }).slice(0, 5);
    if (!wo.length && !wb.length) return;
    if (document.hidden) { pollTimer = setTimeout(poll, 8000); return; }
    var jobs = wo.map(function (o) {
      return getJSON(API + "/web-order/" + o.id + "?k=" + encodeURIComponent(o.token)).then(function (s) {
        if (s.status !== o.status) { o.status = s.status; o.readyAt = s.readyAt; o.message = s.message; ding(t("newStatus", stateText(s.status))); }
      }).catch(function () {});
    }).concat(wb.map(function (b) {
      return getJSON(API + "/reservation/" + b.id + "?k=" + encodeURIComponent(b.token)).then(function (s) {
        if (s.status !== b.status) { b.status = s.status; b.message = s.message; ding(t("resStatus", stateText(s.status))); }
      }).catch(function () {});
    }));
    Promise.all(jobs).then(function () { save("orders", orders); save("bookings", bookings); if (tab === "mine") render(); pollTimer = setTimeout(poll, 8000); });
  }
  function ding(msg) {
    toast(msg);
    try { if (navigator.vibrate) navigator.vibrate([120, 80, 120]); } catch (e) {}
    try {
      var A = window.AudioContext || window.webkitAudioContext; if (!A) return;
      var ctx = new A(), now = ctx.currentTime;
      [880, 1175].forEach(function (f, i) {
        var o = ctx.createOscillator(), g = ctx.createGain();
        o.frequency.value = f; o.connect(g); g.connect(ctx.destination);
        g.gain.setValueAtTime(0.0001, now + i * 0.18); g.gain.exponentialRampToValueAtTime(0.25, now + i * 0.18 + 0.02);
        g.gain.exponentialRampToValueAtTime(0.0001, now + i * 0.18 + 0.4);
        o.start(now + i * 0.18); o.stop(now + i * 0.18 + 0.45);
      });
    } catch (e) {}
  }

  // ---- Start ----
  window.addEventListener("beforeinstallprompt", function (e) { e.preventDefault(); installEvt = e; if (tab === "menu") render(); });
  document.addEventListener("visibilitychange", function () { if (!document.hidden) { refresh(); poll(); } });
  function refresh() {
    getJSON("/app/" + slug + "/data").then(function (d) {
      data = d;
      // Lines whose dish is gone from the menu leave the cart.
      cart = cart.filter(function (l) { return byMenuName(l.menuName); }); saveCart();
      if (data.ordering) return getJSON(API + "/order-status").then(function (s) { status = s; }).catch(function () {});
    }).then(function () {
      if (data && data.reservations) return getJSON(API + "/reservation-info").then(function (r) { resInfo = r; }).catch(function () {});
    }).then(render).catch(function () { if (!data) { root.textContent = ""; root.appendChild(el("div", "empty", t("offline"))); } });
  }
  if ("serviceWorker" in navigator) navigator.serviceWorker.register("/app/" + slug + "/sw.js").catch(function () {});
  refresh();
  poll();
  setInterval(function () { if (!document.hidden) refresh(); }, 60000);
})();
