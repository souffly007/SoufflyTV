package fr.bonobo.soufflytv.pairing

/*
 * Page web servie au téléphone pendant l'appairage : un seul fichier, sans rien charger d'Internet.
 * Couleurs CyanogenMod de l'appli ; aucun « $ » dans le HTML (chaîne Kotlin brute).
 */

private fun escapeHtml(text: String): String = text
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")

/** La page, avec le nom de l'appareil affiché en titre. */
internal fun pairingPage(deviceName: String): String = PAGE.replace("{{DEVICE}}", escapeHtml(deviceName))

private const val PAGE = """<!doctype html>
<html lang="fr">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="color-scheme" content="dark">
<title>SoufflyTV · Ajouter une source</title>
<style>
  :root {
    --bg: #05080A; --surface: #0B1115; --surface-high: #111A1F; --surface-higher: #18242B;
    --outline: #1E323A; --text: #E2F3F6; --muted: #7D959D;
    --cyan: #00D4EC; --cyan-deep: #00838F; --on-cyan: #00252A; --glow: rgba(0, 212, 236, .15);
    --error: #FF5C7A; --success: #3DDC97;
  }
  * { box-sizing: border-box; }
  html, body { margin: 0; background: var(--bg); color: var(--text); }
  body {
    font: 16px/1.45 system-ui, -apple-system, "Segoe UI", Roboto, sans-serif;
    padding: 0 16px 40px; -webkit-text-size-adjust: 100%;
  }
  main { max-width: 520px; margin: 0 auto; }
  header { padding: 22px 0 18px; border-bottom: 1px solid var(--outline); margin-bottom: 20px; }
  .brand { font-size: 26px; font-weight: 700; letter-spacing: -.01em; }
  .brand span { color: var(--cyan); }
  .device { color: var(--muted); font-size: 14px; margin-top: 2px; }
  .label {
    font: 600 11px/1 ui-monospace, "SF Mono", Menlo, monospace; letter-spacing: .12em;
    text-transform: uppercase; color: var(--muted); margin: 0 0 10px;
  }
  .card { background: var(--surface); border: 1px solid var(--outline); border-radius: 14px; padding: 18px; }
  .hidden { display: none !important; }
  label { display: block; font-size: 14px; color: var(--muted); margin: 14px 0 6px; }
  label:first-child { margin-top: 0; }
  input[type=text], input[type=url], input[type=password], input[type=tel] {
    width: 100%; font: inherit; color: var(--text); background: var(--surface-high);
    border: 1px solid var(--outline); border-radius: 10px; padding: 12px 13px; outline: none;
  }
  input:focus { border-color: var(--cyan); box-shadow: 0 0 0 3px var(--glow); }
  input::placeholder { color: #4d636b; }
  .pin {
    font: 600 30px/1 ui-monospace, "SF Mono", Menlo, monospace !important;
    letter-spacing: .4em; text-align: center; padding: 16px 0 16px .4em !important;
  }
  .hint { font-size: 13px; color: var(--muted); margin: 6px 0 0; }
  button {
    font-family: inherit; font-size: 16px; font-weight: 600; line-height: 1.1; border: 0; border-radius: 12px; cursor: pointer;
    padding: 15px 18px; width: 100%; margin-top: 18px; background: var(--cyan); color: var(--on-cyan);
  }
  button:disabled { opacity: .5; cursor: default; }
  button.link {
    background: none; color: var(--cyan); width: auto; padding: 8px 0; margin-top: 10px; font-weight: 500;
  }
  .tabs { display: grid; grid-template-columns: repeat(4, 1fr); gap: 6px; margin-bottom: 14px; }
  .tab {
    margin: 0; padding: 11px 4px; font-size: 13px; font-weight: 600; border-radius: 10px;
    background: var(--surface); color: var(--muted); border: 1px solid var(--outline);
  }
  .tab[aria-selected=true] { background: var(--glow); color: var(--cyan); border-color: var(--cyan-deep); }
  .pills { display: flex; gap: 8px; margin-bottom: 4px; }
  .pill {
    width: auto; margin: 0; padding: 9px 16px; font-size: 14px; border-radius: 999px;
    background: var(--surface-high); color: var(--muted); border: 1px solid var(--outline);
  }
  .pill[aria-pressed=true] { background: var(--cyan); color: var(--on-cyan); border-color: var(--cyan); }
  .file {
    display: flex; align-items: center; gap: 12px; background: var(--surface-high);
    border: 1px dashed var(--outline); border-radius: 10px; padding: 14px; cursor: pointer;
  }
  .file input { display: none; }
  .file .name { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .file .pick { color: var(--cyan); font-weight: 600; font-size: 14px; }
  .status { margin-top: 14px; font-size: 15px; min-height: 1.4em; }
  .status.ok { color: var(--success); }
  .status.error { color: var(--error); }
  footer { color: var(--muted); font-size: 12px; margin-top: 22px; }
</style>
</head>
<body>
<main>
  <header>
    <div class="brand">Souffly<span>TV</span></div>
    <div class="device">Ajouter une source sur {{DEVICE}}</div>
  </header>

  <!-- Étape 1 : le code affiché sur la TV -->
  <section id="step-pin">
    <p class="label">Code affiché sur {{DEVICE}}</p>
    <form class="card" id="pin-form" autocomplete="off">
      <label for="pin">Code à 6 chiffres</label>
      <input id="pin" class="pin" type="tel" inputmode="numeric" maxlength="6" placeholder="······" required>
      <button type="submit">Continuer</button>
      <div class="status" id="pin-status" role="status"></div>
    </form>
  </section>

  <!-- Étape 2 : la source -->
  <section id="step-source" class="hidden">
    <div class="tabs" role="tablist">
      <button class="tab" role="tab" data-tab="m3u" aria-selected="true">Playlist</button>
      <button class="tab" role="tab" data-tab="xtream" aria-selected="false">Xtream</button>
      <button class="tab" role="tab" data-tab="stalker" aria-selected="false">Portail MAC</button>
      <button class="tab" role="tab" data-tab="backup" aria-selected="false">Sauvegarde</button>
    </div>

    <form class="card panel" data-panel="m3u" autocomplete="off">
      <div class="pills">
        <button type="button" class="pill" data-mode="url" aria-pressed="true">Lien</button>
        <button type="button" class="pill" data-mode="file" aria-pressed="false">Fichier</button>
      </div>
      <label for="m3u-name">Nom (facultatif)</label>
      <input id="m3u-name" name="name" type="text" placeholder="Ma playlist">
      <div data-when="url">
        <label for="m3u-url">Lien de la playlist</label>
        <input id="m3u-url" name="url" type="url" inputmode="url" placeholder="http://exemple.com/playlist.m3u">
      </div>
      <div data-when="file" class="hidden">
        <label>Fichier M3U</label>
        <label class="file">
          <input type="file" name="file" accept=".m3u,.m3u8,audio/x-mpegurl,application/x-mpegurl,text/plain">
          <span class="name">Aucun fichier choisi</span><span class="pick">Choisir</span>
        </label>
      </div>
      <label for="m3u-epg">Guide TV XMLTV (facultatif)</label>
      <input id="m3u-epg" name="epgUrl" type="url" inputmode="url" placeholder="http://exemple.com/guide.xml.gz">
      <label for="m3u-ua">User-Agent (facultatif)</label>
      <input id="m3u-ua" name="userAgent" type="text" placeholder="Valeur par défaut si vide">
      <button type="submit">Envoyer à {{DEVICE}}</button>
      <div class="status" role="status"></div>
    </form>

    <form class="card panel hidden" data-panel="xtream" autocomplete="off">
      <label for="x-name">Nom (facultatif)</label>
      <input id="x-name" name="name" type="text" placeholder="Mon fournisseur">
      <label for="x-server">Serveur</label>
      <input id="x-server" name="server" type="url" inputmode="url" placeholder="http://exemple.com:8080">
      <p class="hint">Un lien get.php complet (avec username et password) suffit.</p>
      <label for="x-user">Identifiant</label>
      <input id="x-user" name="username" type="text" autocapitalize="off" spellcheck="false">
      <label for="x-pass">Mot de passe</label>
      <input id="x-pass" name="password" type="password" autocomplete="off">
      <button type="submit">Envoyer à {{DEVICE}}</button>
      <div class="status" role="status"></div>
    </form>

    <form class="card panel hidden" data-panel="stalker" autocomplete="off">
      <label for="s-name">Nom (facultatif)</label>
      <input id="s-name" name="name" type="text" placeholder="Mon portail">
      <label for="s-portal">Adresse du portail</label>
      <input id="s-portal" name="portal" type="url" inputmode="url" placeholder="http://exemple.com:8080/c/">
      <label for="s-mac">Adresse MAC</label>
      <input id="s-mac" name="mac" type="text" autocapitalize="characters" spellcheck="false" placeholder="00:1A:79:00:00:00">
      <button type="button" class="link" data-toggle="advanced">Options avancées (numéro de série, device ID)</button>
      <div data-advanced class="hidden">
        <label for="s-sn">Numéro de série (SN)</label>
        <input id="s-sn" name="serial" type="text" spellcheck="false">
        <label for="s-id1">Device ID</label>
        <input id="s-id1" name="deviceId" type="text" spellcheck="false">
        <label for="s-id2">Device ID 2</label>
        <input id="s-id2" name="deviceId2" type="text" spellcheck="false">
        <label for="s-sig">Signature</label>
        <input id="s-sig" name="signature" type="text" spellcheck="false">
      </div>
      <button type="submit">Envoyer à {{DEVICE}}</button>
      <div class="status" role="status"></div>
    </form>

    <form class="card panel hidden" data-panel="backup" autocomplete="off">
      <label>Fichier de sauvegarde SoufflyTV</label>
      <label class="file">
        <input type="file" name="file" accept=".json,application/json,text/plain">
        <span class="name">Aucun fichier choisi</span><span class="pick">Choisir</span>
      </label>
      <label for="b-pass">Mot de passe de la sauvegarde</label>
      <input id="b-pass" name="password" type="password" autocomplete="off">
      <p class="hint">Les comptes déjà présents sur {{DEVICE}} sont mis à jour, les autres ajoutés.</p>
      <button type="submit">Restaurer sur {{DEVICE}}</button>
      <div class="status" role="status"></div>
    </form>

    <footer>
      Les informations vont directement de ce téléphone à {{DEVICE}}, sur ton réseau local :
      elles ne passent par aucun serveur extérieur. SoufflyTV ne fournit aucune chaîne ;
      n'utilise que des sources auxquelles tu as légalement accès.
    </footer>
  </section>
</main>

<script>
(function () {
  "use strict";
  var MAX_FILE = 30 * 1024 * 1024;
  var pin = "";

  function el(id) { return document.getElementById(id); }

  function show(status, text, kind) {
    status.textContent = text;
    status.className = "status" + (kind ? " " + kind : "");
  }

  function post(path, data) {
    data.pin = pin;
    return fetch(path, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(data),
      cache: "no-store"
    }).then(function (response) {
      return response.json().catch(function () {
        return { ok: false, error: "Réponse inattendue (" + response.status + ")" };
      }).then(function (body) {
        if (!response.ok || !body.ok) {
          var err = new Error(body.error || ("Erreur " + response.status));
          err.status = response.status;
          throw err;
        }
        return body;
      });
    }, function () {
      throw new Error("Pas de réponse de {{DEVICE}}. L'écran d'appairage est-il toujours ouvert ?");
    });
  }

  function readFile(file) {
    return new Promise(function (resolve, reject) {
      if (file.size > MAX_FILE) { reject(new Error("Fichier trop gros (30 Mo au plus)")); return; }
      var reader = new FileReader();
      reader.onload = function () { resolve(String(reader.result)); };
      reader.onerror = function () { reject(new Error("Impossible de lire ce fichier")); };
      reader.readAsText(file);
    });
  }

  function fields(form) {
    var data = {};
    Array.prototype.forEach.call(form.elements, function (input) {
      if (!input.name || input.type === "file" || input.type === "button" || input.type === "submit") return;
      if (input.closest(".hidden")) return;
      data[input.name] = input.value;
    });
    return data;
  }

  // ---------- Étape 1 : code ----------

  function unlock() {
    el("step-pin").classList.add("hidden");
    el("step-source").classList.remove("hidden");
  }

  function checkPin(statusBox) {
    show(statusBox, "Connexion à {{DEVICE}}…", "");
    return post("/api/check", {}).then(function () {
      unlock();
    }, function (e) {
      pin = "";
      el("pin").value = "";
      show(statusBox, e.message, "error");
      el("pin").focus();
    });
  }

  el("pin").addEventListener("input", function () {
    this.value = this.value.replace(/\D/g, "").slice(0, 6);
  });

  el("pin-form").addEventListener("submit", function (event) {
    event.preventDefault();
    var value = el("pin").value.replace(/\D/g, "");
    if (value.length !== 6) { show(el("pin-status"), "Le code fait 6 chiffres", "error"); return; }
    pin = value;
    checkPin(el("pin-status"));
  });

  // Code présent dans l'adresse (QR code) : on le lit puis on l'efface de la barre d'adresse
  var fromHash = (location.hash || "").replace(/\D/g, "");
  if (fromHash.length === 6) {
    pin = fromHash;
    history.replaceState(null, "", location.pathname);
    checkPin(el("pin-status"));
  } else {
    el("pin").focus();
  }

  // ---------- Onglets ----------

  var tabs = document.querySelectorAll(".tab");
  Array.prototype.forEach.call(tabs, function (tab) {
    tab.addEventListener("click", function () {
      Array.prototype.forEach.call(tabs, function (t) { t.setAttribute("aria-selected", String(t === tab)); });
      Array.prototype.forEach.call(document.querySelectorAll(".panel"), function (panel) {
        panel.classList.toggle("hidden", panel.getAttribute("data-panel") !== tab.getAttribute("data-tab"));
      });
    });
  });

  // Playlist : lien ou fichier
  var m3uForm = document.querySelector('[data-panel="m3u"]');
  var m3uMode = "url";
  Array.prototype.forEach.call(m3uForm.querySelectorAll(".pill"), function (pill) {
    pill.addEventListener("click", function () {
      m3uMode = pill.getAttribute("data-mode");
      Array.prototype.forEach.call(m3uForm.querySelectorAll(".pill"), function (p) {
        p.setAttribute("aria-pressed", String(p === pill));
      });
      Array.prototype.forEach.call(m3uForm.querySelectorAll("[data-when]"), function (block) {
        block.classList.toggle("hidden", block.getAttribute("data-when") !== m3uMode);
      });
    });
  });

  // Nom du fichier choisi
  Array.prototype.forEach.call(document.querySelectorAll(".file input"), function (input) {
    input.addEventListener("change", function () {
      var name = input.files && input.files[0] ? input.files[0].name : "Aucun fichier choisi";
      input.parentNode.querySelector(".name").textContent = name;
      input.parentNode.querySelector(".pick").textContent = input.files && input.files[0] ? "Changer" : "Choisir";
    });
  });

  // Portail : options avancées
  document.querySelector('[data-toggle="advanced"]').addEventListener("click", function () {
    var block = document.querySelector("[data-advanced]");
    var hidden = block.classList.toggle("hidden");
    this.textContent = hidden ? "Options avancées (numéro de série, device ID)" : "Masquer les options avancées";
  });

  // ---------- Envoi ----------

  function locked(e) { return e.status === 410 || e.status === 423; }

  function submitWith(form, build, path) {
    form.addEventListener("submit", function (event) {
      event.preventDefault();
      var button = form.querySelector('button[type="submit"]');
      var status = form.querySelector(".status");
      button.disabled = true;
      show(status, "Envoi à {{DEVICE}}…", "");
      Promise.resolve().then(function () { return build(form); }).then(function (data) {
        return post(path, data);
      }).then(function (body) {
        show(status, "✓ " + body.message, "ok");
        form.reset();
        Array.prototype.forEach.call(form.querySelectorAll(".file .name"), function (n) { n.textContent = "Aucun fichier choisi"; });
        Array.prototype.forEach.call(form.querySelectorAll(".file .pick"), function (n) { n.textContent = "Choisir"; });
      }, function (e) {
        show(status, e.message, "error");
        if (e.status === 403 || locked(e)) {
          // code refusé ou séance fermée : retour à la saisie du code
          pin = "";
          el("step-source").classList.add("hidden");
          el("step-pin").classList.remove("hidden");
          show(el("pin-status"), e.message, "error");
        }
      }).then(function () { button.disabled = false; });
    });
  }

  submitWith(m3uForm, function (form) {
    var data = fields(form);
    data.type = "m3u";
    if (m3uMode === "file") {
      var file = form.querySelector('input[type="file"]').files[0];
      if (!file) throw new Error("Choisis un fichier M3U");
      return readFile(file).then(function (text) {
        data.fileName = file.name;
        data.fileContent = text;
        return data;
      });
    }
    if (!data.url || !data.url.trim()) throw new Error("Indique le lien de la playlist");
    return data;
  }, "/api/source");

  submitWith(document.querySelector('[data-panel="xtream"]'), function (form) {
    var data = fields(form);
    data.type = "xtream";
    return data;
  }, "/api/source");

  submitWith(document.querySelector('[data-panel="stalker"]'), function (form) {
    var data = fields(form);
    data.type = "stalker";
    return data;
  }, "/api/source");

  submitWith(document.querySelector('[data-panel="backup"]'), function (form) {
    var file = form.querySelector('input[type="file"]').files[0];
    if (!file) throw new Error("Choisis le fichier de sauvegarde");
    var password = form.querySelector('input[name="password"]').value;
    if (!password) throw new Error("Indique le mot de passe de la sauvegarde");
    return readFile(file).then(function (text) { return { content: text, password: password }; });
  }, "/api/backup");
})();
</script>
</body>
</html>
"""
