/* =====================================================================
   VAPT-VUPT — service worker das notificações push (Firebase Cloud
   Messaging).

   ONDE PUBLICAR: na RAIZ do site, ao lado do index.html:
     https://franciscodabiblia-wq.github.io/Vapt-vupt/firebase-messaging-sw.js
   (Neste projeto o arquivo fica em assets/ só para acompanhar o
   artefato; na publicação ele vai para a raiz, sem mudar o conteúdo.)

   O que ele faz:
   - Recebe os avisos push com o app fechado ou em segundo plano e
     mostra a notificação do sistema (pedido novo para a loja, corrida
     nova para o entregador, entregador aceitou para a loja).
   - Ao tocar no aviso, foca a aba aberta do app (ou abre uma nova) já
     na tela certa (#/loja ou #/entregador, conforme data.url).
   - Também é ele quem exibe os avisos locais gerados pelo próprio app
     em segundo plano (registration.showNotification).

   A configuração abaixo é a mesma configuração PÚBLICA do app web que
   já está no index.html — não é senha nem chave de servidor. A chave
   de envio do servidor nunca entra neste arquivo nem no app.
   ===================================================================== */
/* push e um extra: se o CDN falhar, o cache de abertura (abaixo)
   continua funcionando e o push volta na proxima atualizacao do SW */
try {
importScripts("https://www.gstatic.com/firebasejs/10.12.2/firebase-app-compat.js");
importScripts("https://www.gstatic.com/firebasejs/10.12.2/firebase-messaging-compat.js");
firebase.initializeApp({
  apiKey: "AIzaSyDzaJM-6mmLQcrURU_jgEeLKC4Y1D6Hp2g",
  authDomain: "vapt-c1dc5.firebaseapp.com",
  databaseURL: "https://vapt-c1dc5-default-rtdb.firebaseio.com",
  projectId: "vapt-c1dc5",
  storageBucket: "vapt-c1dc5.firebasestorage.app",
  messagingSenderId: "67024108148",
  appId: "1:67024108148:web:58c8c473023a4e8c0eaf21",
  measurementId: "G-BGL1QYVJYZ"
});

var messaging = firebase.messaging();
} catch (e) { /* sem push desta vez; cache segue vivo */ }

function iconUrl() {
  /* logo nova (V/asa); funciona com o SW na raiz ou em assets/ */
  var scope = self.registration.scope.replace(/assets\/$/, "");
  return new URL("icon.svg", scope).href;
}

if (typeof messaging !== "undefined") messaging.onBackgroundMessage(function (payload) {
  var n = (payload && payload.notification) || {};
  var d = (payload && payload.data) || {};
  var title = n.title || d.title || "Vapt-vupt";
  var body = n.body || d.body || "Você tem um aviso novo no Vapt-vupt.";
  self.registration.showNotification(title, {
    body: body,
    icon: iconUrl(),
    badge: iconUrl(),
    tag: d.tag || "vapt-vupt",
    renotify: true,
    vibrate: [300, 150, 300],
    data: { url: d.url || "#/" }
  });
});

self.addEventListener("notificationclick", function (event) {
  event.notification.close();
  var route = (event.notification.data && event.notification.data.url) || "#/";
  var target = new URL(route, self.registration.scope).href;
  event.waitUntil(
    clients.matchAll({ type: "window", includeUncontrolled: true }).then(function (list) {
      for (var i = 0; i < list.length; i++) {
        var c = list[i];
        if (c.url.indexOf(self.registration.scope) === 0 && "focus" in c) {
          if ("navigate" in c) {
            try { c.navigate(target); } catch (e) { /* segue só com o foco */ }
          }
          return c.focus();
        }
      }
      if (clients.openWindow) return clients.openWindow(target);
    })
  );
});

/* =====================================================================
   COMPARTILHAR COMPROVANTE DO BANCO (Web Share Target)
   Com o app instalado na tela inicial, no app do banco o cliente toca
   Compartilhar comprovante -> Vapt-vupt. O Android faz POST multipart
   para ../compartilhar-comprovante (manifest share_target); este
   service worker guarda o arquivo no cache e redireciona para o app
   cliente, que anexa o comprovante ao pedido em andamento
   (checkSharedProof no index.html). Sem servidor: o arquivo nunca
   sai do aparelho por aqui.
   ===================================================================== */
var SHARED_PROOF_CACHE = "vapt-vupt-comprovante-compartilhado";

self.addEventListener("install", function (event) {
  /* 1.8.25: a PRIMEIRA abertura ja deixa o app guardado no aparelho.
     Sem isto, ficar offline antes da segunda abertura caia numa
     pagina seca de erro em vez de abrir o app. */
  event.waitUntil((async function () {
    try {
      var root = self.registration.scope.replace(/assets\/$/, "");
      var cache = await caches.open(VV_CACHE);
      await vvRefreshAppShell(cache, root);
      try {
        var iconResp = await fetch(root + "icon.svg", {
          cache: "no-store", credentials: "same-origin"
        });
        if (iconResp && iconResp.ok)
          await cache.put(root + "icon.svg", iconResp.clone());
      } catch (e) {}
    } catch (e) { /* offline na instalacao: proxima abertura guarda */ }
    await self.skipWaiting();
  })());
});
self.addEventListener("activate", function (event) {
  event.waitUntil(self.clients.claim());
});

self.addEventListener("fetch", function (event) {
  var url;
  try { url = new URL(event.request.url); } catch (e) { return; }
  if (event.request.method !== "POST" ||
      !/\/compartilhar-comprovante\/?$/.test(url.pathname)) return;
  event.respondWith((async function () {
    var root = self.registration.scope.replace(/assets\/$/, "");
    try {
      var form = await event.request.formData();
      var file = form.get("comprovante");
      if (!file || typeof file === "string" || !file.size) {
        file = null;
        var entries = form.entries();
        var step;
        while (!(step = entries.next()).done) {
          var v = step.value[1];
          if (v && typeof v !== "string" && v.size) { file = v; break; }
        }
      }
      if (file && file.size) {
        var cache = await caches.open(SHARED_PROOF_CACHE);
        await cache.put(root + "comprovante-compartilhado-pendente",
          new Response(file, {
            headers: {
              "Content-Type": file.type || "application/octet-stream",
              "X-Vapt-Name": encodeURIComponent(file.name || "comprovante-compartilhado"),
              "X-Vapt-At": String(Date.now())
            }
          }));
      }
    } catch (e) { /* sem arquivo: o app avisa e pede anexo manual */ }
    return Response.redirect(
      root + "?comprovante=compartilhado#/cliente", 303);
  })());
});

/* ===== abertura instantanea + atualizacao garantida (v1.8.8) =====
   Abertura: serve a copia guardada no aparelho na hora (nunca espera
   a rede). Em segundo plano baixa o HTML SEM o cache HTTP
   (cache:"no-store") — era ele, com max-age=600 do GitHub Pages,
   que prendia o app na versao antiga por varias aberturas.
   Versao nova baixada: entra no cache (vale no maximo na proxima
   abertura) e as telas abertas recebem aviso para mostrar
   "Nova versao disponivel — tocar para atualizar".
   Midia/CDN/fontes: cache primeiro, revalidando. Banco/login: nunca. */
var VV_CACHE = "vapt-vupt-v1825";
/* 1.8.69: blocos do mapa guardados no aparelho, cache primeiro
   SEM revalidar em segundo plano (revalidar todo bloco martelava
   o servidor de mapas e ajudou no bloqueio 418). So guarda
   resposta boa de verdade (tiles vem com CORS, resp.ok real). */
/* 1.8.71: cache de blocos v2 — a v1 guardou blocos CARTO com a
   marca "API KEY REQUIRED" (HTTP 200, parecia bloco bom); trocar
   o nome + apagar caches antigos de blocos no activate limpa o
   aparelho do dono sem ele fazer nada. */
var VV_TILES = "vapt-vupt-tiles-v2";
var vvTilePuts = 0;
var VV_TILE_HOSTS = /tile\.openstreetmap\.(org|de)|server\.arcgisonline\.com/;
self.addEventListener("message", function (event) {
  if (event.data && event.data.type === "VV_SKIP_WAITING") self.skipWaiting();
});
self.addEventListener("activate", function (event) {
  event.waitUntil((async function () {
    var keys = await caches.keys();
    await Promise.all(keys.map(function (k) {
      return (((k.indexOf("vapt-vupt-v") === 0 ||
                k.indexOf("vapt-vupt-tiles") === 0) &&
               k !== VV_CACHE && k !== VV_TILES))
        ? caches.delete(k) : null;
    }));
    await self.clients.claim();
  })());
});
function vvOfflinePage(root) {
  var html = "<!doctype html><html lang=\"pt-BR\"><head><meta charset=\"utf-8\">" +
    "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
    "<title>Vapt-vupt — sem internet</title></head>" +
    "<body style=\"font-family:system-ui,sans-serif;background:#FFF7E8;color:#241A12;" +
    "text-align:center;padding:48px 24px\">" +
    "<img src=\"" + root + "icon.svg\" alt=\"\" width=\"96\" height=\"96\">" +
    "<h1>Sem internet agora</h1>" +
    "<p>Abra de novo quando a internet voltar — seus pedidos, sacola e " +
    "rascunhos estão guardados neste aparelho.</p>" +
    "<p><a href=\"" + root + "\" style=\"display:inline-block;background:#FC0D1A;" +
    "color:#fff;font-weight:800;padding:14px 26px;border-radius:999px;" +
    "text-decoration:none\">Tentar de novo</a></p></body></html>";
  return new Response(html, {
    status: 503,
    headers: { "Content-Type": "text/html; charset=utf-8" }
  });
}
function vvVersionOf(text) {
  var m = /APP_VERSION\s*=\s*"([^"]+)"/.exec(text || "");
  return m ? m[1] : null;
}
/* 1.8.163: delivery e Piloto separado tem versoes proprias.
   APP_VERSION e a do delivery; PILOT_VERSION, a do Piloto. */
function vvVersionsOf(text) {
  var d = /APP_VERSION\s*=\s*"([^"]+)"/.exec(text || "");
  var p = /PILOT_VERSION\s*=\s*"([^"]+)"/.exec(text || "");
  return {
    delivery: d ? d[1] : null,
    pilot: p ? p[1] : (d ? d[1] : null)
  };
}
async function vvNotifyUpdated(versions) {
  var list = await self.clients.matchAll({
    type: "window", includeUncontrolled: true
  });
  list.forEach(function (c) {
    try {
      c.postMessage({
        type: "VV_APP_UPDATED",
        version: versions && versions.delivery,
        deliveryVersion: versions && versions.delivery,
        pilotVersion: versions && versions.pilot
      });
    } catch (e) {}
  });
}
/* baixa o app (raiz) sem cache HTTP, guarda no cache e avisa as
   telas se a versao mudou em relacao a copia que estava guardada */
async function vvRefreshAppShell(cache, root) {
  var shellUrl = root + "index.html";
  var before = await cache.match(root, { ignoreSearch: true }) ||
               await cache.match(shellUrl, { ignoreSearch: true });
  var beforeVersions = null;
  if (before) {
    try { beforeVersions = vvVersionsOf(await before.clone().text()); }
    catch (e) {}
  }
  var resp = await fetch(shellUrl, {
    cache: "no-store", credentials: "same-origin"
  });
  if (!resp || !resp.ok) return null;
  var text = await resp.clone().text();
  var versions = vvVersionsOf(text);
  var version = versions.delivery;
  await cache.put(root, resp.clone());
  await cache.put(shellUrl, resp.clone());
  var changedDelivery = !!(before && versions.delivery &&
    beforeVersions && beforeVersions.delivery &&
    versions.delivery !== beforeVersions.delivery);
  var changedPilot = !!(before && versions.pilot &&
    beforeVersions && beforeVersions.pilot &&
    versions.pilot !== beforeVersions.pilot);
  var changed = changedDelivery || changedPilot;
  if (changed) await vvNotifyUpdated(versions);
  return {
    resp: resp, version: version, versions: versions,
    changed: changed, changedDelivery: changedDelivery,
    changedPilot: changedPilot
  };
}
self.addEventListener("fetch", function (event) {
  var req = event.request;
  if (req.method !== "GET") return;
  var url;
  try { url = new URL(req.url); } catch (e) { return; }
  if (/firestore|identitytoolkit|securetoken|firebaseio|googleapis\.com\/.*(auth|firestore)/.test(url.hostname + url.pathname)) return;
  if (VV_TILE_HOSTS.test(url.hostname)) {
    event.respondWith((async function () {
      var tc = await caches.open(VV_TILES);
      var hit = await tc.match(req, { ignoreSearch: true });
      if (hit) return hit;
      var resp = await fetch(req);
      if (resp && resp.ok) {
        tc.put(req, resp.clone()).catch(function () {});
        /* 1.8.70: teto de 3000 blocos (bairro + rotas guardados de
           verdade; 700 apagava o bairro) e limpeza so de vez em
           quando — keys() a cada bloco pesava e atrasava o mapa */
        vvTilePuts++;
        if (vvTilePuts % 80 === 0) {
          tc.keys().then(function (ks) {
            if (ks.length > 3000)
              ks.slice(0, ks.length - 3000).forEach(function (k) { tc.delete(k); });
          }).catch(function () {});
        }
      }
      return resp;
    })());
    return;
  }
  var isNav = req.mode === "navigate";
  var isStatic = /\.(?:js|css|webp|png|svg|mp3|woff2?)$/.test(url.pathname) ||
    /gstatic\.com|unpkg\.com|fonts\.googleapis\.com/.test(url.hostname);
  if (!isNav && !isStatic) return;
  event.respondWith((async function () {
    var cache = await caches.open(VV_CACHE);
    var root = self.registration.scope.replace(/assets\/$/, "");
    if (isNav) {
      var cached = await cache.match(req, { ignoreSearch: true });
      /* a pagina de entrada (/cliente/ etc.) tambem se atualiza sem
         cache HTTP, e o app da raiz e conferido em toda abertura */
      var rootPath = new URL(root).pathname;
      var isShell = url.pathname === rootPath ||
                    url.pathname === rootPath + "index.html";
      var refresh = (async function () {
        if (!isShell) {
          try {
            var navResp = await fetch(req, {
              cache: "no-store", credentials: "same-origin"
            });
            if (navResp && navResp.ok) await cache.put(req, navResp.clone());
          } catch (e) {}
        }
        try { return await vvRefreshAppShell(cache, root); }
        catch (e) { return null; }
      })();
      if (cached) {
        var isPilotNav = url.searchParams.get("app") === "piloto";
        /* 1.8.211 (fantasma): tocar "Nova versao" no atalho do
           Piloto recarregava, servia a copia velha e o aviso
           voltava em loop. Com vvupd, a rede manda: serve a
           versao nova baixada (cache ja atualizado pelo refresh).
           Na abertura do Piloto, espera a conferencia por ate 6s
           (splash cobre) para a versao nova valer nesta abertura;
           principal continua nos 600ms de sempre. */
        var forceFresh = isPilotNav && url.searchParams.has("vvupd");
        var waitMs = isPilotNav ? 6000 : 600;
        var raced = await Promise.race([
          refresh,
          new Promise(function (r) {
            setTimeout(function () { r(null); }, waitMs);
          })
        ]);
        event.waitUntil(refresh);
        var channelChanged = raced && (isPilotNav
          ? raced.changedPilot : raced.changedDelivery);
        if (raced && isShell && raced.resp &&
            (channelChanged || forceFresh))
          return raced.resp.clone();
        if (forceFresh) {
          /* rede demorou mais que a espera: pega o cache que o
             refresh ja atualizou, em vez da copia velha */
          var updated = await cache.match(root, { ignoreSearch: true }) ||
                        await cache.match(root + "index.html",
                                          { ignoreSearch: true });
          if (updated) return updated;
        }
        return cached;
      }
      await refresh;
      var fresh = await cache.match(req, { ignoreSearch: true }) ||
                  await cache.match(root, { ignoreSearch: true }) ||
                  await cache.match(root + "index.html",
                                    { ignoreSearch: true });
      if (fresh) return fresh;
      return vvOfflinePage(root);
    }
    var cachedStatic = await cache.match(req);
    var network = fetch(req, url.origin === self.location.origin
        ? { cache: "no-cache", credentials: "same-origin" } : undefined)
      .then(function (resp) {
        if (resp && (resp.ok || resp.type === "opaque"))
          cache.put(req, resp.clone()).catch(function () {});
        return resp;
      }).catch(function () { return null; });
    if (cachedStatic) {
      event.waitUntil(network);
      return cachedStatic;
    }
    var resp = await network;
    if (resp) return resp;
    return new Response("Sem internet agora. Tente de novo em instantes.",
      { status: 503, headers: { "Content-Type": "text/plain; charset=utf-8" } });
  })());
});
