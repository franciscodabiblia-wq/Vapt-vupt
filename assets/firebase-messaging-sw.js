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

function iconUrl() {
  /* logo nova (V/asa); funciona com o SW na raiz ou em assets/ */
  var scope = self.registration.scope.replace(/assets\/$/, "");
  return new URL("icon.svg", scope).href;
}

messaging.onBackgroundMessage(function (payload) {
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
