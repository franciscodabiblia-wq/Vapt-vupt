/* VAPT-VUPT — service worker das notificações push (FCM).
   Publicado na raiz do site, ao lado do index.html.
   Recebe os avisos com o app fechado e abre a tela certa ao tocar.
   A configuração abaixo é o endereço público do projeto Firebase
   (a mesma do index.html), não é senha. */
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
function iconUrl() { return new URL("icon-192.png", self.registration.scope).href; }
messaging.onBackgroundMessage(function (payload) {
  var n = (payload && payload.notification) || {};
  var d = (payload && payload.data) || {};
  var title = n.title || d.title || "Vapt-vupt";
  var body = n.body || d.body || "Você tem um aviso novo no Vapt-vupt.";
  self.registration.showNotification(title, {
    body: body, icon: iconUrl(), badge: iconUrl(),
    tag: d.tag || "vapt-vupt", renotify: true, vibrate: [300, 150, 300],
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
          if ("navigate" in c) { try { c.navigate(target); } catch (e) {} }
          return c.focus();
        }
      }
      if (clients.openWindow) return clients.openWindow(target);
    })
  );
});
